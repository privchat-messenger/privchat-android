package es.secureaudit.privchat.disfraz

/**
 * Cuándo se puede conmutar el lanzador si lo único que cambia es el **color
 * del icono** (21-11-2026; el porqué, en `Disfraz.kt`, «el color: cuándo se
 * conmuta»). La decisión va aparte y sin nada de Android para poder probarla
 * en la JVM (`EsperaDelColorTest`); `Disfraz` le da los hechos.
 *
 * La regla: solo cuando la persona se ha ido de verdad de la app. No se ha
 * ido si la pantalla se apagó o se bloqueó con la app delante, si la propia
 * app abrió lo que la tapa (un selector de archivos, un enlace, Ajustes) o si
 * otra app sigue encima de la tarea. Y aun yéndose, se espera un poco: quien
 * sale y vuelve enseguida tocando el icono, que el lanzador aún no ha
 * repintado, tiene que poder entrar.
 *
 * Límites conocidos (no se pueden distinguir de una salida): otra app que se
 * pone delante por su cuenta en su propia tarea (una llamada entrante, una
 * alarma) cuenta como «se ha ido»; y pasada la espera, el lanzador tarda uno
 * o dos segundos en repintar el icono, y quien toque el viejo en ese rato ve
 * «La aplicación no está instalada». Y al revés: quien se va desde lo que
 * abrió la app (Inicio con el navegador o la hoja de compartir delante) sigue
 * contando como «dentro», y el color no cambia hasta que vuelva y salga.
 *
 * Con la calculadora de por medio nada de esto se aplica: el disfraz se
 * conmuta como siempre (docs/diseno-calculadora.md §6.2 y Apéndice D).
 */
internal object EsperaDelColor {

    /** Todavía no: hay que esperar a que la persona vuelva a la app y se vaya de verdad. */
    const val NO_AHORA = -1L

    /** Lo que se espera tras irse la app antes de conmutar. */
    const val GRACIA_MS = 4_000L

    /**
     * Si al dejar de verse la app la persona sigue «dentro»: la pantalla no
     * estaba en uso (apagada o bloqueada), o la app había abierto otra
     * pantalla y aún no ha vuelto delante ([abrioOtra]: se pone al abrirla y
     * se quita en `onResume`; es un hecho, no un plazo: una hoja de compartir
     * puede estar medio minuto abierta antes de que su destino tape la app).
     */
    fun sigueDentro(pantallaEnUsoAlIrse: Boolean, abrioOtra: Boolean): Boolean =
        !pantallaEnUsoAlIrse || abrioOtra

    /**
     * Cuánto falta para poder conmutar: 0 = ya; [NO_AHORA] = no por ahora;
     * otro valor = milisegundos que quedan de la espera.
     *
     * [ocultaDesdeMs] es el reloj al quedarse la app sin pantallas a la vista,
     * o 0 si este proceso no ha pintado ninguna (lo arrancó el servicio): ahí
     * no se sabe cómo se fue la app y solo se puede mirar la pantalla.
     * [pantallaEnUso] y [tareaTapada] preguntan al sistema; solo se llaman si
     * hacen falta.
     */
    fun espera(
        vistas: Int,
        girando: Boolean,
        ocultaDesdeMs: Long,
        ahoraMs: Long,
        sigueDentro: Boolean,
        pantallaEnUso: () -> Boolean,
        tareaTapada: () -> Boolean,
    ): Long {
        if (vistas != 0 || girando) return NO_AHORA
        if (ocultaDesdeMs == 0L) {
            // Aquí [sigueDentro] es lo que dejó apuntado el proceso anterior
            // (la app había abierto otra pantalla cuando murió).
            if (sigueDentro || !pantallaEnUso()) return NO_AHORA
        } else {
            if (sigueDentro) return NO_AHORA
            val falta = GRACIA_MS - (ahoraMs - ocultaDesdeMs)
            if (falta > 0L) return falta
        }
        if (tareaTapada()) return NO_AHORA
        return 0L
    }
}
