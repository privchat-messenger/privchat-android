package es.secureaudit.privchat.service

import android.content.Context
import android.util.Log
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.storage.ContentVault
import es.secureaudit.p2pmsg.storage.SecureDelete
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.Puentes
import es.secureaudit.privchat.chat.clavesDe
import es.secureaudit.p2pmsg.storage.SecureStorage
import java.io.File

/**
 * Recibir con el almacén cerrado (docs/diseno-buzon-bloqueado.md).
 *
 * Con PIN puesto, si Android mata el proceso la clave del almacén se va con
 * él, y hasta la 1.24.0 eso dejaba el teléfono **sin publicar su dirección**:
 * inalcanzable durante horas, en silencio. La causa era que la semilla del
 * servicio onion vivía dentro del almacén.
 *
 * La dirección no es un secreto del mismo tipo que el contenido: viaja en
 * cada invitación que repartes y la conoce todo el que te escribe. Así que
 * pasa a cifrarse con una clave que sale **solo del secreto de dispositivo**,
 * sellado en el Keystore y no exportable. Con eso el servicio puede levantar
 * Tor, publicar tu dirección y **guardar los sobres que lleguen, sin
 * abrirlos**, hasta que teclees el PIN.
 *
 * **El límite, y es el que sostiene todo el razonamiento**: aquí solo va la
 * dirección y el espejo de los puentes. La identidad, las prekeys, la base,
 * los adjuntos y los canales siguen detrás del PIN. Mover cualquiera de esos
 * a esta clave convertiría una rebaja pequeña en una brecha. Ver §3 del
 * diseño y la entrada de `auditoria-seguridad.md`.
 */
object RecepcionBloqueada {

    private const val TAG = "RecepcionBloqueada"

    // El «modo buzón» de la 1.25.0: en el código se llama recepción bloqueada
    // desde que «Buzón» es el aparato de casa (docs/diseno-buzon.md). El
    // directorio conserva su nombre: cambiarlo dejaría atrás lo ya guardado.
    private const val DIR = "buzon"
    private const val ESPEJO_PUENTES = "puentes_espejo.bin"

    /**
     * Tope de sobres guardados. Sin él, quien conozca tu dirección podría
     * llenarte el disco mientras tienes la app bloqueada. Está para existir,
     * no porque se espere llegar.
     */
    const val MAX = 512

    fun dir(context: Context): File = File(context.filesDir, DIR)

    /** La clave de la dirección: no pasa por el PIN, a propósito. */
    fun clave(context: Context): ByteArray = clavesDe(context).claveDireccion()

    // ---------------- La semilla del onion ----------------

    /**
     * Pasa `tor_hsid.bin` de la clave de contenido a la de dirección.
     *
     * Se llama con el almacén ya abierto —o sea, con el PIN puesto— porque
     * hace falta la clave vieja para leerlo. Después, el servicio ya puede
     * abrirlo sin el PIN. Si el fichero ya está en el formato nuevo no hace
     * nada: se reconoce porque abre con la clave nueva.
     */
    fun migrarSemilla(context: Context, contentKey: ByteArray?) {
        val f = File(context.filesDir, PrivChatServices.TOR_HSID_FILE)
        if (!f.exists()) return
        val nueva = runCatching { clave(context) }.getOrNull() ?: return
        val bytes = f.readBytes()
        if (runCatching { ContentVault.unwrap(nueva, bytes) }.isSuccess) return
        val semilla = runCatching { ContentVault.unwrap(contentKey, bytes) }.getOrNull()
        if (semilla == null) {
            Log.w(TAG, "La semilla del onion no abre con la clave de contenido; no se migra")
            return
        }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeBytes(ContentVault.wrap(nueva, semilla))
        if (!tmp.renameTo(f)) {
            f.writeBytes(ContentVault.wrap(nueva, semilla))
            tmp.delete()
        }
        Log.i(TAG, "Semilla del onion migrada a la clave de direccion")
    }

    // ---------------- El espejo de los puentes ----------------

    /**
     * Las líneas de puente viven en la base, o sea detrás del PIN. Sin este
     * espejo, un usuario tras censura arrancaría en modo buzón y no
     * conectaría — justo quien más necesita seguir siendo alcanzable.
     */
    fun espejarPuentes(context: Context, storage: SecureStorage) {
        val lineas = runCatching { Puentes.leer(storage) }.getOrDefault("")
        val f = File(context.filesDir, ESPEJO_PUENTES)
        val nueva = runCatching { clave(context) }.getOrNull() ?: return
        runCatching {
            if (lineas.isBlank()) {
                if (f.exists()) SecureDelete.wipe(f)
            } else {
                f.writeBytes(ContentVault.wrap(nueva, lineas.toByteArray(Charsets.UTF_8)))
            }
        }.onFailure { Log.w(TAG, "No se pudo espejar los puentes", it) }
    }

    /** Lo que lee el modo buzón, sin la base. Vacío = entrada directa. */
    fun puentesEspejados(context: Context): String {
        val f = File(context.filesDir, ESPEJO_PUENTES)
        if (!f.exists()) return ""
        return runCatching {
            String(ContentVault.unwrap(clave(context), f.readBytes()), Charsets.UTF_8)
        }.getOrDefault("")
    }

    // ---------------- Los sobres ----------------

    /**
     * Guarda un sobre tal como llegó: cifrado de punta a punta y **sin
     * abrir**. En este modo no hay con qué abrirlo, y esa es la propiedad.
     *
     * @return false si el buzón está lleno.
     */
    fun guardar(context: Context, sobre: ByteArray): Boolean {
        val d = dir(context)
        d.mkdirs()
        val cuantos = d.listFiles()?.size ?: 0
        if (cuantos >= MAX) {
            Log.w(TAG, "RecepcionBloqueada lleno ($cuantos): se descarta un sobre")
            return false
        }
        val nombre = CryptoPrimitives.randomBytes(16).joinToString("") { "%02x".format(it) }
        return runCatching {
            File(d, nombre).writeBytes(ContentVault.wrap(clave(context), sobre))
            true
        }.getOrElse {
            Log.w(TAG, "No se pudo guardar un sobre en el buzon", it)
            false
        }
    }

    fun cuantos(context: Context): Int = dir(context).listFiles()?.size ?: 0

    /**
     * Vacía el buzón por [entregar], que es el mismo camino que sigue un
     * sobre recién llegado de la red. Un duplicado no hace daño —el ratchet
     * lo descarta— y uno corrupto tampoco.
     *
     * Cada sobre se borra **después** de entregarlo, y con sobrescritura: ha
     * estado en la flash y no basta con desenlazarlo.
     */
    fun vaciar(context: Context, entregar: (ByteArray) -> Unit): Int {
        val sobres = sacar(context)
        for (sobre in sobres) {
            runCatching { entregar(sobre) }
                .onFailure { Log.w(TAG, "Un sobre del buzon no se pudo entregar", it) }
        }
        return sobres.size
    }

    /**
     * Los sobres retenidos, en orden de llegada y ya desenvueltos, y el
     * directorio vacío. Desde la 2.24.0 es lo que `PrivChatServices.create`
     * le pasa a `engine.start(retenidos)`, para que entren **antes** del
     * mantenimiento de prekeys (docs/diseno-recuperacion-invisible.md §4.8
     * regla 5): si no, un apretón con OTP que hubiera esperado más de una
     * semana en el buzón se descartaba siempre al desbloquear.
     */
    fun sacar(context: Context): List<ByteArray> {
        val d = dir(context)
        val ficheros = d.listFiles()?.sortedBy { it.lastModified() }
        if (ficheros == null) {
            Log.i(TAG, "RecepcionBloqueada: no hay directorio que vaciar")
            return emptyList()
        }
        if (ficheros.isEmpty()) return emptyList()
        // Los retornos de arriba eran silenciosos y costo una tarde entender
        // por que el buzon no se vaciaba: si hay sobres y no se entregan, se
        // dice por que.
        val k = runCatching { clave(context) }.getOrNull()
        if (k == null) {
            Log.w(TAG, "RecepcionBloqueada: ${ficheros.size} sobres y no se pudo derivar la clave de direccion")
            return emptyList()
        }
        val sobres = mutableListOf<ByteArray>()
        for (f in ficheros) {
            val bytes = runCatching { f.readBytes() }.getOrNull()
            // Tiene que venir ENVUELTO. ContentVault.unwrap devuelve tal cual
            // lo que no lleva la capa —es su contrato con los ficheros
            // antiguos—, asi que sin esta comprobacion cualquier cosa que
            // apareciera en el directorio se le entregaria al motor como si
            // hubiera llegado por Tor. Lo encontro la prueba instrumentada.
            val sobre = if (bytes != null && ContentVault.isProtected(bytes)) {
                runCatching { ContentVault.unwrap(k, bytes) }.getOrNull()
            } else {
                null
            }
            if (sobre != null) sobres.add(sobre)
            SecureDelete.wipe(f)
        }
        Log.i(TAG, "RecepcionBloqueada vaciado: ${sobres.size} sobres")
        return sobres
    }

    /** El PIN de pánico y el borrado total pasan por aquí. */
    fun borrarTodo(context: Context) {
        dir(context).listFiles()?.forEach { SecureDelete.wipe(it) }
        dir(context).delete()
        SecureDelete.wipe(File(context.filesDir, ESPEJO_PUENTES))
    }
}
