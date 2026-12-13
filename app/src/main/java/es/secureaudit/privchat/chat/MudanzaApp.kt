package es.secureaudit.privchat.chat

import android.content.Context
import android.net.Uri
import android.util.Log
import es.secureaudit.p2pmsg.storage.ContentVault
import es.secureaudit.p2pmsg.storage.KeystoreVault
import es.secureaudit.p2pmsg.storage.Mudanza
import es.secureaudit.p2pmsg.storage.SecureDelete
import es.secureaudit.privchat.BuildConfig
import java.io.File
import java.io.OutputStream

/**
 * Mudarse de teléfono (docs/diseno-mudanza-identidad.md).
 *
 * Aquí vive lo que el núcleo no puede saber: qué ficheros hacen que seas tú
 * en un Android, y cómo quitarles y ponerles la capa del **Keystore**, que
 * por definición no sale del dispositivo. El sobre, el cifrado y el
 * manifiesto son de [Mudanza].
 *
 * Las tres formas de guardar que hay en la app, y qué hay que hacer con cada
 * una para mudarla:
 *
 * | fichero | capas | qué hay que hacer |
 * |---|---|---|
 * | `identity.bin`, `prekeys.bin` | contenido + Keystore | quitar el Keystore y dejar la de contenido |
 * | `db_key.bin` | Keystore | quitar el Keystore; dentro va el secreto de dispositivo |
 * | `tor_hsid.bin`, `canales/…bin` | contenido | copiar tal cual |
 * | `privchat.db` | SQLCipher con la clave que sale del secreto | copiar tal cual |
 *
 * Como el secreto de dispositivo viaja, la base y los canales **no se
 * descifran nunca** durante la mudanza: pasan de un teléfono a otro tal como
 * están, y siguen necesitando el PIN al llegar.
 */
object MudanzaApp {

    private const val TAG = "Mudanza"

    /** Los dos que van con doble capa: hay que quitarles la del Keystore. */
    private val CON_KEYSTORE = listOf(
        "identity.bin" to "privchat_identity_master_v1",
        "prekeys.bin" to "privchat_prekeys_master_v1",
    )

    /** El material de la clave de base, ya sin la capa del Keystore. */
    private const val MATERIAL = "db_key.material"

    private const val HSID = PrivChatServices.TOR_HSID_FILE
    private const val BASE = "privchat.db"
    private const val CANALES = "canales/"
    /** El monedero entero (docs/diseno-monedero-monero.md §3.4): quien se muda no nota ningún cambio. */
    private const val MONEDERO = es.secureaudit.privchat.copia.Restaurador.MONEDERO

    class MudanzaImposible(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa)

    fun hayIdentidad(context: Context): Boolean =
        File(context.filesDir, "identity.bin").exists()

    // ---------------- Exportar ----------------

    /**
     * Escribe la mudanza en [destino]. Bloquea: Argon2id con 128 MiB y una
     * base entera, así que **solo desde IO**.
     *
     * @param pin el mismo que abre la app. Es obligatorio, y no por
     *   comodidad: es lo que impide que esto sea una puerta nueva para quien
     *   tenga el teléfono desbloqueado en la mano (§2 del diseño).
     */
    fun exportar(
        context: Context,
        pin: String,
        frase: CharArray,
        conMensajes: Boolean,
        destino: Uri,
        peerId: String,
        antesDeCopiar: () -> Unit = {},
    ): Long = es.secureaudit.p2pmsg.storage.OperacionDeClaves.ejecutar(es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.MUDANZA) { _ ->
        exportarDentro(context, pin, frase, conMensajes, destino, peerId, antesDeCopiar)
    }

    private fun exportarDentro(
        context: Context,
        pin: String,
        frase: CharArray,
        conMensajes: Boolean,
        destino: Uri,
        /** Abreviado, solo para que el usuario reconozca el fichero al importarlo. */
        peerId: String,
        /**
         * Lo que hay que quitar de la base viva antes de copiarla, ya con el
         * PIN comprobado: los borradores (2.22.1, §4.125), que no viajan.
         */
        antesDeCopiar: () -> Unit = {},
    ): Long {
        require(frase.size >= Mudanza.MIN_FRASE) {
            context.getString(es.secureaudit.privchat.R.string.mudanza_err_frase_corta, Mudanza.MIN_FRASE)
        }
        val app = context.applicationContext
        val claves = clavesDe(app)
        if (!claves.pinEnabled()) {
            throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_sin_pin))
        }
        // derive() con el PIN es lo que lo verifica: si no es el bueno, la
        // clave de contenido no abre la identidad y se lanza aqui, antes de
        // haber escrito un solo byte.
        val contentKey = claves.derive(pin).contentKey

        val piezas = LinkedHashMap<String, ByteArray>()
        for ((nombre, alias) in CON_KEYSTORE) {
            val f = File(app.filesDir, nombre)
            if (!f.exists()) continue
            val interior = try {
                KeystoreVault.open(alias, ContentVault.unwrap(contentKey, f.readBytes()))
            } catch (e: Exception) {
                throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_abrir_pieza, nombre), e)
            }
            // Se vuelve a envolver con la clave de contenido: dentro del sobre
            // sigue haciendo falta el PIN.
            piezas[nombre] = ContentVault.wrap(contentKey, interior)
        }
        piezas[MATERIAL] = try {
            claves.exportarMaterial()
        } catch (e: Exception) {
            throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_material), e)
        }

        val hsid = File(app.filesDir, HSID)
        if (!hsid.exists()) {
            throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_sin_onion))
        }

        // Lo no enviado se queda: fuera de la base antes de copiarla. Este
        // telefono se para al exportar, asi que no pierde nada que vaya a usar.
        antesDeCopiar()
        // La base y los canales viajan tal cual, sin descifrar.
        val ficheros = LinkedHashMap<String, File>()
        ficheros[HSID] = hsid
        val base = app.getDatabasePath(BASE)
        if (!base.exists()) throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_sin_base))
        ficheros[BASE] = base
        val wal = File(base.parentFile, "$BASE-wal")
        if (wal.exists() && wal.length() > 0) ficheros["$BASE-wal"] = wal
        File(app.filesDir, "canales").listFiles()?.sortedBy { it.name }?.forEach {
            if (it.isFile) ficheros[CANALES + it.name] = it
        }
        // Los ficheros de wallet2 y su clave, tal cual (la clave lleva la capa de
        // contenido, que el material de la mudanza reproduce en el teléfono nuevo).
        File(app.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA).listFiles()
            ?.filter { it.isFile && it.name in es.secureaudit.p2pmsg.monero.AlmacenMonedero.FICHEROS }
            ?.sortedBy { it.name }?.forEach { ficheros[MONEDERO + it.name] = it }

        val entradas = piezas.map { Mudanza.Entrada(it.key, it.value.size.toLong()) } +
            ficheros.map { Mudanza.Entrada(it.key, it.value.length()) }

        val manifiesto = Mudanza.Manifiesto(
            versionApp = BuildConfig.VERSION_NAME,
            fechaSegundos = System.currentTimeMillis() / 1000,
            peerId = peerId,
            conMensajes = conMensajes,
            ficheros = entradas,
        )

        var escritos = 0L
        val resolver = app.contentResolver
        (resolver.openOutputStream(destino) ?: throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_escribir)))
            .use { salida ->
                Mudanza.escribir(salida, frase, manifiesto) { nombre ->
                    piezas[nombre]?.inputStream() ?: ficheros.getValue(nombre).inputStream()
                }
            }
        escritos = manifiesto.bytesTotales
        Preferences.marcarExportacion(app)
        Log.i(TAG, "Mudanza exportada: ${manifiesto.ficheros.size} ficheros, $escritos bytes")
        return escritos
    }

    // ---------------- Importar ----------------

    /**
     * Abre la mudanza y devuelve lo que hay dentro, **sin escribir nada**:
     * la pantalla lo enseña y pide confirmación antes de [importar].
     */
    fun mirar(context: Context, origen: Uri, frase: CharArray): Mudanza.Manifiesto {
        val entrada = context.contentResolver.openInputStream(origen)
            ?: throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.error_leer_fichero))
        return entrada.use { Mudanza.Lector(it, frase).manifiesto }
    }

    /**
     * Escribe la mudanza en este teléfono. Bloquea: **solo desde IO**.
     *
     * Se extrae primero a un directorio temporal y solo al final se mueve
     * todo a su sitio. Si algo falla a mitad, este teléfono se queda como
     * estaba: sin identidad, no con una a medias.
     */
    fun importar(context: Context, origen: Uri, frase: CharArray, pin: String) =
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.ejecutar(es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.MUDANZA) { _ ->
            importarDentro(context, origen, frase, pin)
        }

    private fun importarDentro(context: Context, origen: Uri, frase: CharArray, pin: String) {
        val app = context.applicationContext
        if (hayIdentidad(app)) {
            throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_ya_identidad))
        }
        val temporal = File(app.cacheDir, "mudanza_tmp")
        temporal.deleteRecursively()
        temporal.mkdirs()
        try {
            val entrada = app.contentResolver.openInputStream(origen)
                ?: throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.error_leer_fichero))
            val manifiesto = entrada.use { flujo ->
                val lector = Mudanza.Lector(flujo, frase)
                lector.extraer { nombre -> abrirDestino(temporal, nombre) }
                lector.manifiesto
            }
            colocar(app, temporal, manifiesto, pin)
        } catch (e: Exception) {
            deshacer(app)
            throw e
        } finally {
            borrarConCuidado(temporal)
        }
    }

    private fun abrirDestino(raiz: File, nombre: String): OutputStream {
        val destino = File(raiz, nombre.replace('/', '_'))
        destino.parentFile?.mkdirs()
        return destino.outputStream()
    }

    private fun colocar(context: Context, temporal: File, manifiesto: Mudanza.Manifiesto, pin: String) {
        val pieza = { nombre: String -> File(temporal, nombre.replace('/', '_')) }

        // 1) El material de la clave, sellado con el Keystore de ESTE
        //    teléfono. Va primero porque de él sale la clave de contenido con
        //    la que se abre todo lo demás.
        val material = pieza(MATERIAL)
        if (!material.exists()) throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_falta_material))
        val claves = clavesDe(context)
        claves.importarMaterial(material.readBytes())

        // 2) Con el PIN de origen, la clave de contenido. Si el PIN no es el
        //    de aquel teléfono, esto falla al desenvolver la identidad, y se
        //    dice con esas palabras.
        val contentKey = try {
            claves.derive(pin).contentKey
        } catch (e: Exception) {
            throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_pin_no_abre), e)
        }

        // 3) Identidad y prekeys: se les vuelve a poner la capa del Keystore.
        for ((nombre, alias) in CON_KEYSTORE) {
            val f = pieza(nombre)
            if (!f.exists()) continue
            val interior = try {
                ContentVault.unwrap(contentKey, f.readBytes())
            } catch (e: Exception) {
                throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_pin_no_abre), e)
            }
            File(context.filesDir, nombre)
                .writeBytes(ContentVault.wrap(contentKey, KeystoreVault.seal(alias, interior)))
        }

        // 4) Lo que viaja tal cual.
        pieza(HSID).takeIf { it.exists() }?.copyTo(File(context.filesDir, HSID), overwrite = true)
        val base = context.getDatabasePath(BASE)
        base.parentFile?.mkdirs()
        pieza(BASE).takeIf { it.exists() }?.copyTo(base, overwrite = true)
            ?: throw MudanzaImposible(context.getString(es.secureaudit.privchat.R.string.mudanza_err_falta_base))
        pieza("$BASE-wal").takeIf { it.exists() }?.copyTo(File(base.parentFile, "$BASE-wal"), overwrite = true)

        val canales = File(context.filesDir, "canales")
        for (e in manifiesto.ficheros) {
            if (e.nombre.startsWith(MONEDERO)) {
                val monedero = File(context.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA).also { it.mkdirs() }
                pieza(e.nombre).copyTo(File(monedero, e.nombre.removePrefix(MONEDERO)), overwrite = true)
                continue
            }
            if (!e.nombre.startsWith(CANALES)) continue
            canales.mkdirs()
            pieza(e.nombre).copyTo(File(canales, e.nombre.removePrefix(CANALES)), overwrite = true)
        }
        Log.i(TAG, "Mudanza importada: ${manifiesto.ficheros.size} ficheros")
    }

    /** Deja el teléfono sin identidad, que es como estaba: media identidad
     * es peor que ninguna, porque la app arrancaría creyendo ser alguien. */
    private fun deshacer(context: Context) {
        for ((nombre, _) in CON_KEYSTORE) SecureDelete.wipe(File(context.filesDir, nombre))
        SecureDelete.wipe(File(context.filesDir, "db_key.bin"))
        SecureDelete.wipe(File(context.filesDir, HSID))
        val base = context.getDatabasePath(BASE)
        for (sufijo in listOf("", "-wal", "-shm", "-journal")) {
            SecureDelete.wipe(File(base.parentFile, base.name + sufijo))
        }
        File(context.filesDir, "canales").listFiles()?.forEach { SecureDelete.wipe(it) }
        File(context.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA).listFiles()?.forEach { SecureDelete.wipe(it) }
    }

    /** El temporal ha tenido dentro la identidad: no vale con borrarlo. */
    private fun borrarConCuidado(dir: File) {
        dir.listFiles()?.forEach { SecureDelete.wipe(it) }
        dir.delete()
    }

}
