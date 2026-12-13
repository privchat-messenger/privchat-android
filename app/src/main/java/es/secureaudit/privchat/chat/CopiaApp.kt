package es.secureaudit.privchat.chat

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import es.secureaudit.p2pmsg.storage.ContentVault
import es.secureaudit.p2pmsg.storage.Copia
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.storage.KeystoreVault
import es.secureaudit.p2pmsg.storage.PurgaCopia
import es.secureaudit.p2pmsg.storage.SecureDelete
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.p2pmsg.storage.Sellado
import es.secureaudit.privchat.BuildConfig
import es.secureaudit.privchat.copia.Completar
import es.secureaudit.privchat.copia.DestinoCopia
import es.secureaudit.privchat.copia.FuentesCopia
import es.secureaudit.privchat.copia.Restaurador
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * La cara Android de la copia de seguridad periodica
 * (docs/diseno-copia-periodica.md). Aqui vive lo que el nucleo no puede
 * saber: que ficheros hacen que seas tu en un Android y como quitarles y
 * ponerles la capa del **Keystore** (como en [MudanzaApp]), la carpeta
 * elegida por SAF, y colocar lo restaurado. Formato, cifrado, purga, cola de
 * rehacer y toques son del nucleo (`Copia`, `GestorCopia`, `Restaurador`).
 */
object CopiaApp {

    private const val TAG = "Copia"

    private val CON_KEYSTORE = listOf(
        Restaurador.IDENTIDAD to "privchat_identity_master_v1",
        Restaurador.PREKEYS to "privchat_prekeys_master_v1",
    )

    class CopiaImposible(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa)

    // ---------------- Las fuentes ----------------

    /** Lo que se mete en la copia, leido del aparato cuando toca. */
    class Fuentes(
        private val context: Context,
        private val storage: SecureStorage,
        private val keys: () -> DatabaseKey.Keys,
        override val peerId: String,
        /** El peer de prueba, si existe: no va en la copia. */
        private val peerDePrueba: () -> String?,
    ) : FuentesCopia {
        private val app = context.applicationContext
        override val versionApp: String get() = BuildConfig.VERSION_NAME
        override val plataforma: String get() = "android"

        private fun sinKeystore(nombre: String, alias: String): ByteArray {
            val f = File(app.filesDir, nombre)
            val contentKey = keys().contentKey
            val interior = try {
                KeystoreVault.open(alias, ContentVault.unwrap(contentKey, f.readBytes()))
            } catch (e: Exception) {
                throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_abrir_pieza, nombre), e)
            }
            // Dentro del sobre sigue haciendo falta el PIN: se vuelve a envolver
            // con la clave de contenido, sin la capa del aparato.
            return ContentVault.wrap(contentKey, interior)
        }

        override fun identidadSinAparato(): ByteArray = sinKeystore(CON_KEYSTORE[0].first, CON_KEYSTORE[0].second)
        override fun prekeysSinAparato(): ByteArray = sinKeystore(CON_KEYSTORE[1].first, CON_KEYSTORE[1].second)
        override fun materialClave(): ByteArray = clavesDe(app).exportarMaterial()
        override fun conPin(): Boolean = clavesDe(app).pinEnabled()
        override val hsid: File? get() = File(app.filesDir, PrivChatServices.TOR_HSID_FILE).takeIf { it.isFile }
        override val dirCanales: File get() = File(app.filesDir, "canales")
        override val dirAdjuntos: File get() = File(app.filesDir, "attachments")
        /** El monedero entero (docs/diseno-monedero-monero.md §3.4): sin topes. */
        override val dirMonedero: File get() = File(app.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA)

        /**
         * `VACUUM INTO` sobre la conexion viva (sqlcipher-android 4.9 deja la
         * copia cifrada con la misma clave; comprobado en el emulador al hacer
         * la primera copia y abrirla aqui mismo) y la purga sobre la copia.
         */
        override fun instantaneaBase(destino: File): Copia.Recuento {
            storage.instantaneaEn(destino)
            val temporal = AlmacenSqlcipherAndroid.abrir(destino.absolutePath, keys().databasePassphrase)
            try {
                return PurgaCopia.aplicar(temporal, peerDePrueba = peerDePrueba()).recuento
            } finally {
                temporal.cerrar()
            }
        }

        override fun ajustesAparatoJson(): String = Preferences.exportarJson(app)

        override fun ultimaEscrituraMs(): Long {
            val base = app.getDatabasePath("privchat.db")
            var m = maxOf(base.lastModified(), File(base.parentFile, "${base.name}-wal").lastModified())
            dirAdjuntos.listFiles()?.forEach { m = maxOf(m, it.lastModified()) }
            dirCanales.listFiles()?.forEach { m = maxOf(m, it.lastModified()) }
            return m
        }
    }

    // ---------------- El destino: una carpeta SAF ----------------

    /**
     * La carpeta que eligio la persona con `OpenDocumentTree`, con permiso
     * persistente. Un pendrive quitado o una nube sin montar hacen que
     * [disponible] diga false y la copia se salte sin error (§4.1).
     */
    class DestinoSaf(private val context: Context, private val arbol: Uri) : DestinoCopia {
        private val resolver get() = context.applicationContext.contentResolver
        private val raiz: Uri get() = DocumentsContract.buildDocumentUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))
        private val hijos: Uri get() = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))

        override fun disponible(): Boolean = try {
            resolver.query(raiz, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } == true
        } catch (e: Exception) {
            false
        }

        override fun descripcion(): String = nombreDeCarpeta(context, arbol)

        private fun uriDe(nombre: String): Uri? {
            resolver.query(hijos, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1) == nombre) return DocumentsContract.buildDocumentUriUsingTree(arbol, c.getString(0))
                }
            }
            return null
        }

        override fun abrir(nombre: String): OutputStream {
            uriDe(nombre)?.let { DocumentsContract.deleteDocument(resolver, it) }
            val uri = DocumentsContract.createDocument(resolver, raiz, "application/octet-stream", nombre)
                ?: throw CopiaImposible(context.getString(es.secureaudit.privchat.R.string.copia_err_crear_fichero))
            return resolver.openOutputStream(uri, "w") ?: throw CopiaImposible(context.getString(es.secureaudit.privchat.R.string.copia_err_escribir))
        }

        override fun abrirLectura(nombre: String): InputStream? = uriDe(nombre)?.let { resolver.openInputStream(it) }

        override fun borrar(nombre: String): Boolean {
            val uri = uriDe(nombre) ?: return false
            return runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
        }

        override fun listar(): List<String> {
            val out = mutableListOf<String>()
            resolver.query(hijos, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) out.add(c.getString(0))
            }
            return out
        }
    }

    /** Un nombre legible para la tarjeta («Pendrive/Copias»), del id del arbol. */
    fun nombreDeCarpeta(context: Context, arbol: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(arbol) }.getOrNull() ?: return arbol.lastPathSegment ?: "carpeta"
        val volumen = id.substringBefore(':')
        val ruta = id.substringAfter(':', "")
        val nombreVolumen = when {
            volumen == "primary" -> context.getString(es.secureaudit.privchat.R.string.copia_carpeta_interna)
            volumen.isEmpty() -> ""
            else -> volumen
        }
        return listOf(nombreVolumen, ruta).filter { it.isNotEmpty() }.joinToString("/").ifEmpty { "carpeta" }
    }

    fun destino(context: Context, arbol: String): DestinoSaf = DestinoSaf(context, Uri.parse(arbol))

    // ---------------- Restaurar en un aparato limpio (§5.1) ----------------

    /** Lee los primeros bytes para saber si es una mudanza (`PCMV`) o una copia. */
    fun esMudanza(context: Context, origen: Uri): Boolean {
        val entrada = context.contentResolver.openInputStream(origen) ?: return false
        return entrada.use { Restaurador.esMudanza(it.leerHasta(8)) }
    }

    /** Abre la copia y devuelve que hay dentro, **sin escribir nada**. Paga un Argon2id: desde IO. */
    fun mirar(context: Context, origen: Uri, frase: String): Restaurador.Vista {
        val entrada = context.contentResolver.openInputStream(origen) ?: throw CopiaImposible(context.getString(es.secureaudit.privchat.R.string.error_leer_fichero))
        return entrada.use { Restaurador.mirar(it, frase) }
    }

    /**
     * Restaura la copia en este telefono, que tiene que estar **sin
     * identidad** (quien llama hizo antes el borrado total). Bloquea: desde IO.
     *
     * Se extrae a `cache/copia_tmp` comprobando tamaños y hashes, se re-sella
     * con el Keystore de este aparato y solo al final se coloca. Si algo
     * falla, [deshacer] deja el telefono sin identidad, no con media, y el
     * temporal se tritura. Al acabar, la base lleva la marca de «vengo de una
     * copia»: el motor arrancara en modo restaurado (§5.1.6).
     *
     * @param pin el del aparato de origen, si la copia dice que lo habia.
     */
    fun restaurar(context: Context, origen: Uri, frase: String, pin: String?): Copia.Manifiesto =
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.ejecutar(es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.RESTAURAR) { _ ->
            restaurarDentro(context, origen, frase, pin)
        }

    private fun restaurarDentro(context: Context, origen: Uri, frase: String, pin: String?): Copia.Manifiesto {
        val app = context.applicationContext
        if (MudanzaApp.hayIdentidad(app)) throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_ya_identidad))
        val temporal = File(app.cacheDir, "copia_tmp")
        try {
            val entrada = app.contentResolver.openInputStream(origen) ?: throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.error_leer_fichero))
            val manifiesto = entrada.use { Restaurador.extraer(it, frase, temporal) }
            if (manifiesto.conPin && pin.isNullOrEmpty()) throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_falta_pin))
            colocar(app, temporal, manifiesto, pin)
            return manifiesto
        } catch (e: Exception) {
            deshacer(app)
            throw e
        } finally {
            Restaurador.triturar(temporal)
        }
    }

    private fun colocar(app: Context, temporal: File, manifiesto: Copia.Manifiesto, pin: String?) {
        val pieza = { nombre: String -> Restaurador.pieza(temporal, nombre) }

        // 1) El material de la clave, sellado con el Keystore de ESTE telefono.
        val material = pieza(Restaurador.MATERIAL)
        if (!material.exists()) throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_falta_material))
        val claves = clavesDe(app)
        claves.importarMaterial(material.readBytes())

        // 2) Con el PIN de origen (si lo habia), la clave de contenido.
        val keys = try {
            claves.derive(pin?.takeIf { it.isNotEmpty() })
        } catch (e: Exception) {
            throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_pin_no_abre), e)
        }

        // 3) Identidad y prekeys: otra vez con la capa del Keystore.
        for ((nombre, alias) in CON_KEYSTORE) {
            val f = pieza(nombre)
            if (!f.exists()) throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_falta_pieza, nombre))
            val interior = try {
                ContentVault.unwrap(keys.contentKey, f.readBytes())
            } catch (e: Exception) {
                throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_pin_no_abre), e)
            }
            File(app.filesDir, nombre).writeBytes(ContentVault.wrap(keys.contentKey, KeystoreVault.seal(alias, interior)))
        }

        // 4) Lo que viaja tal cual: direccion, base, canales, adjuntos.
        pieza(Restaurador.HSID).takeIf { it.exists() }?.copyTo(File(app.filesDir, PrivChatServices.TOR_HSID_FILE), overwrite = true)
        val base = app.getDatabasePath("privchat.db")
        base.parentFile?.mkdirs()
        pieza(Restaurador.BASE).takeIf { it.exists() }?.copyTo(base, overwrite = true)
            ?: throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_falta_base))
        val canales = File(app.filesDir, "canales")
        val adjuntos = File(app.filesDir, "attachments")
        for (e in manifiesto.ficheros) {
            when {
                e.nombre.startsWith(Restaurador.CANALES) -> {
                    canales.mkdirs()
                    pieza(e.nombre).copyTo(File(canales, e.nombre.removePrefix(Restaurador.CANALES)), overwrite = true)
                }
                e.nombre.startsWith(Restaurador.ADJUNTOS) -> {
                    adjuntos.mkdirs()
                    pieza(e.nombre).copyTo(File(adjuntos, e.nombre.removePrefix(Restaurador.ADJUNTOS)), overwrite = true)
                }
                // El monedero, tal cual: `monedero.clave` lleva la capa de la clave
                // de contenido, que el material de la copia reproduce aquí.
                e.nombre.startsWith(Restaurador.MONEDERO) -> {
                    val monedero = File(app.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA).also { it.mkdirs() }
                    pieza(e.nombre).copyTo(File(monedero, e.nombre.removePrefix(Restaurador.MONEDERO)), overwrite = true)
                }
            }
        }

        // 5) La marca de «vengo de una copia», en la base ya colocada, y los
        //    ajustes de la persona.
        val storage = abrirSecureStorage(app, "privchat.db", keys.databasePassphrase)
        try {
            Restaurador.marcarRestauracionPendiente(storage, manifiesto)
        } finally {
            storage.close()
        }
        Preferences.importarJson(app, manifiesto.ajustesJson)
        Log.i(TAG, "Copia restaurada: ${manifiesto.ficheros.size} ficheros, generacion ${manifiesto.generacion}, del ${manifiesto.fechaSegundos}")
    }

    /** Deja el telefono sin identidad, que es como estaba: media identidad es peor que ninguna. */
    private fun deshacer(context: Context) {
        for ((nombre, _) in CON_KEYSTORE) SecureDelete.wipe(File(context.filesDir, nombre))
        SecureDelete.wipe(File(context.filesDir, "db_key.bin"))
        SecureDelete.wipe(File(context.filesDir, PrivChatServices.TOR_HSID_FILE))
        val base = context.getDatabasePath("privchat.db")
        for (sufijo in listOf("", "-wal", "-shm", "-journal")) SecureDelete.wipe(File(base.parentFile, base.name + sufijo))
        File(context.filesDir, "canales").listFiles()?.forEach { SecureDelete.wipe(it) }
        File(context.filesDir, "attachments").listFiles()?.forEach { SecureDelete.wipe(it) }
        File(context.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA).listFiles()?.forEach { SecureDelete.wipe(it) }
    }

    // ---------------- Completar sobre la misma identidad (§5.2) ----------------

    /** El sellado de la copia temporal del material: ninguno. Solo vive en cache mientras se completa. */
    private object SinSellado : Sellado {
        override fun sellar(alias: String, claro: ByteArray): ByteArray = claro
        override fun abrir(alias: String, sellado: ByteArray): ByteArray = sellado
        override fun existe(alias: String): Boolean = true
        override fun destruir(alias: String) {}
    }

    /**
     * Trae de la copia lo que falte en este aparato (mensajes, agenda,
     * fotos, contactos), sin tocar ninguna sesion. Exige la frase (abre la
     * copia) y el PIN (abre lo de dentro y protege la base viva). Bloquea.
     *
     * @throws Completar.IdentidadDistinta si la copia es de otra identidad.
     */
    fun completar(context: Context, services: PrivChatServices, origen: Uri, frase: String, pin: String?): Completar.Resumen =
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.ejecutar(es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.RESTAURAR) { _ ->
            completarDentro(context, services, origen, frase, pin)
        }

    private fun completarDentro(context: Context, services: PrivChatServices, origen: Uri, frase: String, pin: String?): Completar.Resumen {
        val app = context.applicationContext
        val temporal = File(app.cacheDir, "copia_completar")
        var copiaDb: AlmacenSqlcipherAndroid? = null
        try {
            val entrada = app.contentResolver.openInputStream(origen) ?: throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.error_leer_fichero))
            val manifiesto = entrada.use { Restaurador.extraer(it, frase, temporal) }
            if (manifiesto.peerId != services.engine.peerId) throw Completar.IdentidadDistinta(services.engine.peerId, manifiesto.peerId)
            if (manifiesto.conPin && pin.isNullOrEmpty()) throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_falta_pin))
            // La clave de la base de la copia: su material + el PIN de entonces.
            val materialCopia = Restaurador.pieza(temporal, Restaurador.MATERIAL).readBytes()
            val dirClave = File(temporal, "clave").also { it.mkdirs() }
            val clavesCopia = DatabaseKey(dirClave, SinSellado)
            clavesCopia.importarMaterial(materialCopia)
            val keysCopia = try {
                clavesCopia.derive(pin?.takeIf { it.isNotEmpty() })
            } catch (e: Exception) {
                throw CopiaImposible(app.getString(es.secureaudit.privchat.R.string.copia_err_pin_no_abre), e)
            }
            copiaDb = AlmacenSqlcipherAndroid.abrir(Restaurador.pieza(temporal, Restaurador.BASE).absolutePath, keysCopia.databasePassphrase)
            // Los adjuntos de la copia se cifraron con la clave de contenido de
            // entonces: solo se traen si el material (y por tanto el PIN) es el mismo.
            val mismaClave = clavesDe(app).exportarMaterial().contentEquals(materialCopia)
            val (resumen, _) = Completar.aplicar(
                viva = services.almacen,
                copia = copiaDb,
                adjuntosCopia = Restaurador.pieza(temporal, Restaurador.ADJUNTOS.removeSuffix("/")),
                adjuntosVivos = File(app.filesDir, "attachments"),
                mismaClaveDeContenido = mismaClave,
                instantanea = File(app.cacheDir, "copia_previa.db"),
                miPeerId = services.engine.peerId,
            )
            services.engine.refresh()
            // Los contactos traidos con su invitacion: la sesion se rehace como en §2.2.
            for (peer in resumen.contactosConInvitacion) runCatching { services.engine.rehacerSesion(peer) }
            return resumen
        } finally {
            runCatching { copiaDb?.cerrar() }
            Restaurador.triturar(temporal)
        }
    }

    // No se llama `readNBytes`: con ese nombre el miembro de Java 11 le gana a la
    // extension y en Android 11 y 12 (API 30-32, minSdk 30) no existe: la app se
    // caeria al restaurar (lint NewApi, corte de la 2.22.0, 25-10-2026).
    private fun InputStream.leerHasta(n: Int): ByteArray {
        val buf = ByteArray(n)
        var total = 0
        while (total < n) {
            val leidos = read(buf, total, n - total)
            if (leidos < 0) break
            total += leidos
        }
        return buf.copyOf(total)
    }
}
