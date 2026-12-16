package es.secureaudit.privchat

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.storage.CambioDePin
import es.secureaudit.p2pmsg.storage.ContentVault
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.clavesDe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * El cambio de PIN todo o nada **por el camino de Android** (sqlcipher-android,
 * Keystore, `filesDir`), que la prueba JVM no recorre (fallo 124, §1.6 y §7
 * del diagnóstico). Cada fase es una ejecución de `am instrument` aparte, y
 * entre dos de ellas el proceso ha muerto: o porque el gancho lo mató en la
 * fase pedida, o porque la instrumentación terminó. La guía
 * `herramientas/fluidez/cortar_pin.sh` las encadena en un AVD desechable
 * (nunca `connectedAndroidTest`, nunca el teléfono real).
 *
 * Argumentos (`-e`):
 * - `fase`: `sembrar` (perfil sin PIN con `mb` MB de adjuntos), `comprobar`
 *   (arranque en frío: abre con `pin` si lo hay y cuenta los adjuntos que
 *   abren), `pinMalo` (2.24.1: arranque en frío con un PIN equivocado tras el
 *   corte; no abre y no toca nada; sin PIN en el material no hay nada que
 *   probar), o el nombre de un gancho de [CambioDePin.Ganchos] en el que el
 *   proceso muere (`trasDiario`, `trasAdjuntosPrevios`, `trasFicheroCritico`,
 *   `trasBases`, `antesDeConmutar`, `trasConmutar`, `trasAdjuntos`) o
 *   `completo` (sin morir).
 * - `direccion`: `poner` (por defecto) o `quitar`.
 * - `pin`: el PIN (por defecto 2468). `mb`: MB de adjuntos al sembrar (300).
 */
@RunWith(AndroidJUnit4::class)
class CambioDePinCorteTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val pin get() = args.getString("pin") ?: "2468"

    private fun adjuntos() = File(ctx.filesDir, "attachments")
    private fun marcador() = File(ctx.filesDir, "corte_pin_adjuntos.txt")

    @Test
    fun fase() {
        when (val fase = args.getString("fase") ?: "completo") {
            "sembrar" -> sembrar(args.getString("mb")?.toIntOrNull() ?: 300)
            "comprobar" -> comprobar()
            "pinMalo" -> pinMalo()
            else -> cambiar(fase, args.getString("direccion") ?: "poner")
        }
    }

    private fun sembrar(mb: Int) {
        AppServices.current()?.close()
        PrivChatServices.factoryReset(ctx)
        val services = AppServices.getOrCreate(ctx)
        val clave = services.contentKey()!!
        val dir = adjuntos().also { it.mkdirs() }
        // Relleno, no secreto: `SecureRandom` de Android se niega a mas de
        // 32 KB por peticion y con 1 MB lanzaba IllegalArgumentException.
        val rnd = java.util.Random(124)
        val trozo = ByteArray(1024 * 1024)
        for (i in 0 until mb) {
            rnd.nextBytes(trozo)
            File(dir, "sembrado-%04d".format(i)).writeBytes(ContentVault.wrap(clave, trozo))
        }
        marcador().writeText(mb.toString())
        services.close()
        android.util.Log.i("CambioDePinCorte", "Sembrados $mb adjuntos de 1 MB sin PIN")
    }

    private fun cambiar(fase: String, direccion: String) {
        val conPin = clavesDe(ctx).pinEnabled()
        val services = AppServices.getOrCreate(ctx, if (conPin) pin else null)
        val matar = { donde: String ->
            if (fase == donde) {
                android.util.Log.w("CambioDePinCorte", "FASE $donde: el proceso muere aqui")
                Process.killProcess(Process.myPid())
            }
        }
        services.ganchosCambioDePin = object : CambioDePin.Ganchos {
            override fun trasDiario() = matar("trasDiario")
            override fun trasAdjuntosPrevios() = matar("trasAdjuntosPrevios")
            override fun trasFicheroCritico(nombre: String) { if (nombre == "identity.bin") matar("trasFicheroCritico") }
            override fun trasBases() = matar("trasBases")
            override fun antesDeConmutar() = matar("antesDeConmutar")
            override fun trasConmutar() = matar("trasConmutar")
            override fun trasAdjuntos() = matar("trasAdjuntos")
        }
        val inicio = System.currentTimeMillis()
        if (direccion == "quitar") services.disablePin() else services.enablePin(pin)
        android.util.Log.i("CambioDePinCorte", "$direccion completo en ${System.currentTimeMillis() - inicio} ms")
        services.close()
    }

    /**
     * 2.24.1: con un cambio de PIN cortado y el material ya con PIN, un PIN
     * equivocado en el arranque en frío dejaba la base ilegible (la
     * recuperación terminaba el cambio con claves derivadas de ese PIN). Ahora
     * no abre, dice «PIN incorrecto» y no toca nada: lo demuestra el
     * `comprobar` que va detrás, con el PIN bueno.
     */
    private fun pinMalo() {
        if (!clavesDe(ctx).pinEnabled()) {
            android.util.Log.i("CambioDePinCorte", "PINMALO: material sin PIN, nada que probar")
            return
        }
        val malo = if (pin == "0000") "1111" else "0000"
        val load = loadApp(ctx, malo)
        android.util.Log.i("CambioDePinCorte", "PINMALO: $load")
        if (load is AppLoad.Ready) load.services.close()
        assertEquals("un PIN equivocado no abre y lo dice", AppLoad.Locked(wrongPin = true), load)
    }

    private fun comprobar() {
        val conPin = clavesDe(ctx).pinEnabled()
        val esperado = marcador().takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
        val load = loadApp(ctx, if (conPin) pin else null)
        assertTrue("el arranque en frio tiene que abrir (material con PIN=$conPin): $load", load is AppLoad.Ready)
        val services = (load as AppLoad.Ready).services
        val clave = services.contentKey()!!
        val ficheros = adjuntos().listFiles()?.filter { it.isFile && it.name.startsWith("sembrado-") } ?: emptyList()
        val abren = ficheros.count { ContentVault.abreCon(clave, it) }
        val restos = ctx.filesDir.walkTopDown().count { it.isFile && (it.name.endsWith(".tmp") || it.name.endsWith(".rewrap") || it.name == "pin_cambio.bin") } +
            ctx.getDatabasePath("privchat.db").parentFile!!.listFiles()!!.count { it.name.endsWith(".antes") }
        android.util.Log.i("CambioDePinCorte", "COMPROBAR: material con PIN=$conPin abren=$abren de ${ficheros.size} (esperados $esperado) restos=$restos")
        services.close()
        assertEquals("todos los adjuntos sembrados siguen ahi", esperado, ficheros.size)
        assertEquals("todos abren con la clave del material", ficheros.size, abren)
        assertEquals("sin restos del cambio", 0, restos)
    }
}
