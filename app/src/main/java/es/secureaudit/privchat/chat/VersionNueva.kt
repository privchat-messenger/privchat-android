package es.secureaudit.privchat.chat

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import es.secureaudit.privchat.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * El aviso de version nueva para el APK directo (lote de endurecimiento,
 * punto 4; idea de Molly §3.4; docs/implementacion.md §4.119).
 *
 * Quien instala el APK de la web no se entera de las versiones nuevas: Play
 * avisa a los suyos y a estos no les avisa nadie. Esto lee, **por Tor** y como
 * mucho **una vez al dia**, `https://privchat.wiki/descargas/version.json`
 * (lo genera `web/generador/artefactos.py` con cada version) y, si el
 * `version_code` de alli es mayor que el nuestro, pone una tarjeta en la
 * lista de chats. **Solo avisa**: descargar e instalar sigue en manos de la
 * persona (Play prohibe lo otro y no queremos `REQUEST_INSTALL_PACKAGES`).
 *
 * Lo que ve el servidor: un GET desde un nodo de salida de Tor por un fichero
 * estatico, sin User-Agent, sin cookies, sin ningun identificador. Lo que ve
 * la red local: nada distinto del resto del trafico de Tor.
 *
 * Solo en la copia directa ([esCopiaDirecta]): la de Play la actualiza Play y
 * alli ni se comprueba ni se enseña el interruptor de Ajustes.
 */
object VersionNueva {
    private const val TAG = "VersionNueva"
    const val HOST = "privchat.wiki"
    const val RUTA = "/descargas/version.json"
    private const val UN_DIA_MS = 24L * 60 * 60 * 1000
    private const val INSTALADOR_PLAY = "com.android.vending"

    private val _aviso = MutableStateFlow<Pair<Int, String>?>(null)

    /** (versionCode, nombre) de la version nueva que hay que enseñar, o null. */
    val aviso: StateFlow<Pair<Int, String>?> = _aviso

    @Volatile
    private var copiaDirecta: Boolean? = null

    /**
     * true si esta copia NO vino de Google Play: el instalador no es Play y el
     * APK no viene partido en splits (Play instala bundles, siempre partidos;
     * el APK universal de la web no tiene splits). Las dos señales tienen que
     * decir «directa»: ante la duda, se calla, que es lo que hace Play.
     */
    fun esCopiaDirecta(context: Context): Boolean {
        copiaDirecta?.let { return it }
        val calculado = runCatching {
            val pm = context.packageManager
            val instalador = pm.getInstallSourceInfo(context.packageName).installingPackageName
            val splits = context.applicationInfo.splitSourceDirs
            instalador != INSTALADOR_PLAY && splits.isNullOrEmpty()
        }.getOrDefault(false)
        copiaDirecta = calculado
        return calculado
    }

    /** Recalcula [aviso] a partir de lo guardado (el ajuste, lo que dijo la web, lo ocultado). */
    fun refrescar(context: Context) {
        val nueva = Preferences.versionNueva(context)
        _aviso.value = when {
            !esCopiaDirecta(context) -> null
            !Preferences.versionNuevaAvisar(context) -> null
            nueva == null -> null
            nueva.first <= BuildConfig.VERSION_CODE -> null
            nueva.first == Preferences.versionOcultada(context) -> null
            else -> nueva
        }
    }

    /** La persona no quiere seguir viendo esta version en la lista (una mas nueva volvera a salir). */
    fun ocultar(context: Context) {
        _aviso.value?.let { Preferences.setVersionOcultada(context, it.first) }
        refrescar(context)
    }

    /**
     * Comprueba si toca (copia directa, ajuste encendido, mas de un dia desde
     * la ultima vez) y, si toca, pregunta a la web por Tor. Bloquea (red): IO.
     * Un fallo de red no se apunta como comprobacion: se reintenta la proxima
     * vez que Tor se publique (pocas veces por sesion), y nunca mas de una
     * vez al dia con exito.
     */
    fun comprobarSiToca(context: Context, servicios: PrivChatServices) {
        if (!esCopiaDirecta(context) || !Preferences.versionNuevaAvisar(context)) return
        refrescar(context)
        val ultima = Preferences.versionNuevaComprobada(context)
        if (ultima > 0 && System.currentTimeMillis() - ultima < UN_DIA_MS) return
        val cuerpo = servicios.torHttpGet(HOST, RUTA) ?: run {
            Log.i(TAG, "La web no contesto por Tor; se probara mas tarde")
            return
        }
        procesarRespuesta(context, cuerpo)
    }

    /**
     * Interpreta el `version.json` y guarda el resultado. Separado de la red
     * para probarlo sin ella (y, en debug, desde `adb` con un JSON de prueba:
     * ver MainActivity). Un JSON ilegible (un 404 con HTML, por ejemplo) no
     * cuenta como comprobacion ni borra lo que se sabia.
     */
    fun procesarRespuesta(context: Context, cuerpo: String): Boolean {
        val android = runCatching { JSONObject(cuerpo).getJSONObject("android") }.getOrNull() ?: run {
            Log.w(TAG, "version.json ilegible")
            return false
        }
        val code = android.optInt("version_code", 0)
        val nombre = android.optString("version", "")
        if (code <= 0 || nombre.isBlank()) return false
        val nueva = if (code > BuildConfig.VERSION_CODE) code to nombre else null
        Preferences.marcarVersionComprobada(context, nueva)
        refrescar(context)
        return true
    }

    /** Esta copia la instalo Google Play: lo dice la linea de la version de Ajustes → PrivChat (§4.126). */
    fun versionDePlay(context: Context): Boolean = runCatching {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName == INSTALADOR_PLAY
    }.getOrDefault(false)
}
