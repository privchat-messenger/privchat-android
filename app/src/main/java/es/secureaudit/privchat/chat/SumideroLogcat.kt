package es.secureaudit.privchat.chat

import android.util.Log
import es.secureaudit.privchat.BuildConfig
import es.secureaudit.p2pmsg.Registro

/**
 * El registro del nucleo, a logcat. Es lo que `ChatEngine`, `Canales` y
 * `TorTransport` hacian directamente hasta la 1.9.0; ahora escriben en
 * [Registro] y la app decide que eso es logcat (el demonio decide que es
 * stderr). Mismos niveles, mismas etiquetas, mismo texto.
 */
object SumideroLogcat : Registro.Sumidero {
    override fun escribir(nivel: Registro.Nivel, tag: String, mensaje: String, error: Throwable?) {
        // En release solo avisos y errores: las lineas de INFO del motor son
        // una bitacora de trafico (con quien, cuando, cuantos bytes, cuanto
        // tardo) que el resto de la app paga buckets y relleno por esconder,
        // y logcat la leia cualquiera con depuracion USB (auditoria 2026-09,
        // M-2). La regla de R8 de proguard-rules.pro es la segunda red.
        if (!BuildConfig.DEBUG && nivel.ordinal < Registro.Nivel.AVISO.ordinal) return
        when (nivel) {
            Registro.Nivel.DEPURACION -> Log.d(tag, mensaje)
            Registro.Nivel.INFO -> Log.i(tag, mensaje)
            Registro.Nivel.AVISO -> if (error != null) Log.w(tag, mensaje, error) else Log.w(tag, mensaje)
            Registro.Nivel.ERROR -> if (error != null) Log.e(tag, mensaje, error) else Log.e(tag, mensaje)
        }
    }
}
