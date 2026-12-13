package es.secureaudit.privchat.disfraz

/**
 * Cuándo la calculadora comprueba el PIN, y el retardo creciente que la frena
 * (docs/diseno-calculadora.md §5.2–5.4 y Apéndice D.1). Sin Android: se prueba
 * en la JVM (`SecuenciaSecretaTest`, `RetardoCalculadoraTest`).
 *
 * ## Por qué un retardo y no el contador de 10 intentos
 *
 * El borrado tras 10 PIN fallidos **no cuenta** con el disfraz puesto: una
 * tarde de cuentas, o un niño con el teléfono, no puede borrar una identidad.
 * Pero «suspender» a secas dejaba a quien adivina probar sin freno más allá
 * de Argon2id. Lo que se adoptó (Apéndice D.1, idea de Anonomi) es un
 * retardo: 5 «=» libres con un número suelto de 4+ cifras que no es el PIN, y
 * a partir del sexto, 30 s que se doblan hasta 1 h. Durante el retardo la
 * calculadora calcula igual y **no comprueba nada**, en silencio: ni el PIN
 * bueno ni el de pánico. Un PIN bueno pone la cuenta a cero.
 *
 * ## Dos relojes, y gana el plazo más largo
 *
 * El reloj de pared lo adelanta cualquiera desde Ajustes; el monotónico
 * (`elapsedRealtime`) no se puede mover, pero vuelve a cero al reiniciar. Se
 * miden los dos y manda el que deja más espera:
 *
 * - Adelantar la hora no sirve: el monotónico sigue contando.
 * - Reiniciar no sirve: tras un arranque el monotónico solo cuenta desde el
 *   arranque (nunca más de lo que de verdad ha pasado), y la hora de pared
 *   sigue contando aparte.
 * - Atrasar la hora tampoco: el plazo de pared se vuelve a anclar en «ahora»,
 *   así que nunca se espera más que el plazo entero (la persona a la que el
 *   teléfono le corrige la hora no se queda fuera un día).
 *
 * ## Un estado ilegible no desbloquea y no lo dice
 *
 * Una cuenta de fallos fuera de rango (negativa, mayor que el tope) se trata
 * como el tope: espera máxima, no «cero fallos». Nunca abre más de la cuenta.
 *
 * ## Repetir la misma tira equivocada no cuenta (P1, 2.24.0)
 *
 * Quien adivina cambia de número; quien repite la misma tira es la persona
 * (un dedo torpe, «fijar» el mismo número dos veces). Una tira que ya falló
 * no da información nueva, así que la inmediata repetición no cuenta como
 * fallo ni deriva Argon2id. Se guarda solo un resumen (SHA-256) de la última
 * tira fallida, en memoria del proceso, nunca en disco; se compara en tiempo
 * constante y se olvida con el primer «=» distinto, con el PIN bueno o al
 * morir el proceso (entonces vuelve a contar, que es aceptable;
 * docs/diagnostico-fluidez-calculadora.md §2.4 y §7.10).
 */
class PuertaSecreta(
    private val almacen: Almacen,
    private val reloj: Reloj = Reloj.Sistema,
) {

    /** Resumen de la última tira que falló, o null. Solo en memoria. */
    private var ultimaFallida: ByteArray? = null

    /** La tira que se está comprobando, para saber qué resumen guardar al terminar. */
    private var enCurso: ByteArray? = null

    /** Donde vive la cuenta: un fichero aparte que el borrado no toca (Disfraz). */
    interface Almacen {
        fun leer(): Estado
        fun escribir(estado: Estado)
    }

    /** Los dos relojes; en las pruebas, uno de mentira. */
    interface Reloj {
        fun paredMs(): Long
        fun monotonicoMs(): Long

        object Sistema : Reloj {
            override fun paredMs(): Long = System.currentTimeMillis()
            override fun monotonicoMs(): Long = android.os.SystemClock.elapsedRealtime()
        }
    }

    /**
     * @param fallos «=» con un número suelto de 4+ cifras que no era el PIN.
     * @param paredMs hora de pared del último fallo.
     * @param monotonicoMs `elapsedRealtime` del último fallo.
     */
    data class Estado(val fallos: Int = 0, val paredMs: Long = 0, val monotonicoMs: Long = 0)

    /** true mientras una derivación de Argon2id está en curso: el segundo «=» se ignora, no se encola. */
    @Volatile
    var comprobando: Boolean = false
        private set

    /**
     * Se ha pulsado «=». Devuelve la tira a comprobar, o null si no toca: no
     * tiene la forma de la secuencia (ver [Calculadora.Resultado.candidata]),
     * hay otra comprobación en curso, o dura el retardo. Si devuelve algo,
     * queda [comprobando] hasta [terminar].
     */
    @Synchronized
    fun alIgual(candidata: String?): String? {
        if (candidata == null || comprobando) return null
        if (restanteMs() > 0) return null
        val resumen = resumir(candidata)
        // P1: la misma tira que acaba de fallar no se vuelve a comprobar ni a
        // contar. Comparación en tiempo constante sobre el resumen.
        val anterior = ultimaFallida
        if (anterior != null && java.security.MessageDigest.isEqual(anterior, resumen)) return null
        comprobando = true
        enCurso = resumen
        return candidata
    }

    /**
     * Fin de la comprobación. [abre] = era el PIN: la cuenta vuelve a cero.
     * [panico] = era el de pánico (lo que pase después ya no es cosa de la
     * cuenta). Si no era ninguno, cuenta un fallo con la hora de los dos relojes.
     */
    @Synchronized
    fun terminar(abre: Boolean, panico: Boolean = false) {
        comprobando = false
        val tira = enCurso
        enCurso = null
        when {
            abre -> {
                ultimaFallida = null
                almacen.escribir(Estado())
            }
            panico -> ultimaFallida = null
            else -> {
                ultimaFallida = tira
                val fallos = (fallosLegibles(almacen.leer()) + 1).coerceAtMost(TOPE_FALLOS)
                almacen.escribir(Estado(fallos, reloj.paredMs(), reloj.monotonicoMs()))
            }
        }
    }

    /** Los fallos que cuenta hoy el almacén (para la línea de estado de la tarjeta, P4). */
    @Synchronized
    fun fallos(): Int = fallosLegibles(almacen.leer())

    /** Hora de pared en la que la puerta vuelve a comprobar, o 0 si ya comprueba. */
    @Synchronized
    fun comprobaraDesdeParedMs(): Long {
        val resta = restanteMs()
        return if (resta > 0) reloj.paredMs() + resta else 0
    }

    private fun resumir(tira: String): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest(tira.toByteArray(Charsets.UTF_8))

    /** Milisegundos que faltan para que se vuelva a comprobar; 0 = se comprueba. */
    @Synchronized
    fun restanteMs(): Long {
        val estado = almacen.leer()
        val plazo = plazoMs(fallosLegibles(estado))
        if (plazo == 0L) return 0
        val ahoraPared = reloj.paredMs()
        val ahoraMono = reloj.monotonicoMs()
        // Hora atrasada: se ancla en ahora, para que nunca se espere más
        // que el plazo entero (ver el kdoc de la clase).
        var marcaPared = estado.paredMs
        if (ahoraPared < marcaPared) {
            marcaPared = ahoraPared
            almacen.escribir(estado.copy(paredMs = ahoraPared))
        }
        val pasadoPared = ahoraPared - marcaPared
        // Monotónico menor que la marca = ha habido un reinicio: solo cuenta
        // lo que lleva encendido, que nunca es más de lo que ha pasado.
        val pasadoMono = if (ahoraMono >= estado.monotonicoMs) ahoraMono - estado.monotonicoMs else ahoraMono
        val restaPared = plazo - pasadoPared.coerceIn(0, plazo)
        val restaMono = plazo - pasadoMono.coerceIn(0, plazo)
        return maxOf(restaPared, restaMono)
    }

    companion object {
        /** Los fallos que no cuestan nada. */
        const val FALLOS_LIBRES = 5

        /** La cuenta no pasa de aquí (Apéndice D.1, como Anonomi). */
        const val TOPE_FALLOS = 37

        const val PRIMER_PLAZO_MS = 30_000L
        const val PLAZO_MAXIMO_MS = 3_600_000L

        /** 0 hasta el quinto fallo; 30 s en el sexto, y el doble en cada uno hasta 1 h. */
        fun plazoMs(fallos: Int): Long {
            if (fallos <= FALLOS_LIBRES) return 0
            val dobles = (fallos - FALLOS_LIBRES - 1).coerceAtMost(20)
            return (PRIMER_PLAZO_MS shl dobles).coerceAtMost(PLAZO_MAXIMO_MS)
        }

        /** Fuera de rango = el tope: un estado ilegible no abre más de la cuenta. */
        fun fallosLegibles(estado: Estado): Int =
            if (estado.fallos < 0 || estado.fallos > TOPE_FALLOS) TOPE_FALLOS else estado.fallos
    }
}
