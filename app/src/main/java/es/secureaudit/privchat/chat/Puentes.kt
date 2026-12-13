package es.secureaudit.privchat.chat

import android.content.Context
import es.secureaudit.privchat.R
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.p2pmsg.transport.PuentesTexto

/**
 * Puentes de Tor, **la parte que depende de Android**.
 *
 * Leer, normalizar y clasificar líneas de puente vive desde ahora en
 * [PuentesTexto], dentro de `:nucleo`, porque el escritorio necesita
 * exactamente lo mismo y **es un parser que decide si se sale disfrazado o por
 * conexión directa**: dos copias de eso se separan, y la que se queda atrás no
 * falla, miente. Ahí está también toda la explicación de qué son los puentes,
 * qué esconden y qué no, y por qué [PuentesTexto.normaliza] existe (fallo 16).
 *
 * Aquí se queda lo que sí es de esta plataforma: de dónde salen los puentes que
 * vienen con la aplicación (un recurso `raw`) y dónde está el binario de
 * transportes (`nativeLibraryDir`, porque desde Android 10 no se puede ejecutar
 * nada del directorio de datos).
 *
 * ## Dónde se guardan
 *
 * En la base cifrada, no en `SharedPreferences`. Son datos del usuario y de los
 * comprometedores: dicen que esta persona necesita esquivar censura y por dónde
 * entra a la red.
 */
object Puentes {

    /** Clave en la tabla `settings` de [SecureStorage]. */
    const val CLAVE = PuentesTexto.CLAVE

    /** Transportes que implementa el `liblyrebird.so` que empaquetamos. */
    val SOPORTADOS: Set<String> get() = PuentesTexto.SOPORTADOS

    /**
     * Pasa por [PuentesTexto.normaliza] también al leer, no solo al guardar: lo
     * guardado antes de que existiera la normalización puede llevar varios
     * puentes pegados en una línea, y arti se los tragaría sin avisar (fallo 16).
     */
    fun leer(storage: SecureStorage): String =
        PuentesTexto.normaliza(storage.getSetting(CLAVE).orEmpty())

    fun guardar(storage: SecureStorage, lineas: String) {
        storage.setSetting(CLAVE, PuentesTexto.normaliza(lineas))
    }

    /** @see PuentesTexto.normaliza */
    fun normaliza(texto: String): String = PuentesTexto.normaliza(texto)

    /** @see PuentesTexto.clasifica */
    fun clasifica(lineas: String): PuentesTexto.Clasificacion = PuentesTexto.clasifica(lineas)

    /** @see PuentesTexto.modoDe */
    fun modoDe(guardado: String, incorporados: String): PuentesTexto.Modo =
        PuentesTexto.modoDe(guardado, incorporados)

    /**
     * Los puentes que vienen con la aplicación.
     *
     * Existen porque si hay que salir a buscarlos y pegarlos, para casi todo el
     * mundo la función **no existe**. No son secretos —los lleva cualquiera con
     * Tor Browser— y por eso mismo son los primeros que un censor intenta
     * bloquear.
     */
    fun incorporados(context: Context): String =
        context.resources.openRawResource(R.raw.puentes_incorporados)
            .bufferedReader()
            .use { PuentesTexto.incorporadosDe(it.readText()) }

    /**
     * Ruta del binario de transportes, o vacía si no está.
     *
     * Vive en `nativeLibraryDir` porque desde Android 10 no se puede ejecutar
     * nada del directorio de datos. De ahí también que se llame `.so` sin ser
     * una librería. Ver `useLegacyPackaging` en `app/build.gradle.kts`.
     */
    fun binarioTransportes(context: Context): String {
        val f = java.io.File(context.applicationInfo.nativeLibraryDir, "liblyrebird.so")
        return if (f.canExecute()) f.absolutePath else ""
    }
}
