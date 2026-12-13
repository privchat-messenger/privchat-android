package es.secureaudit.privchat.disfraz

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * La calculadora del disfraz (docs/diseno-calculadora.md §5.1), sin nada de
 * Android: se prueba en la JVM (`CalculadoraTest`).
 *
 * ## Por qué tiene que calcular de verdad
 *
 * Quien teclea «7 + 3 =» y no ve «10» ya sabe lo que es. Así que esto es una
 * calculadora básica corriente: cifras, coma, `+ − × ÷`, `%`, cambio de
 * signo, `C`, retroceso e `=`. Nada más: lo que no está no puede fallar.
 *
 * ## Encadenada, sin precedencia
 *
 * `2 + 3 × 4 =` da `20`, como las calculadoras básicas de Samsung y del AOSP
 * (pregunta 4 del diseño, decidida así). Cada operador aplica lo pendiente
 * antes de quedarse esperando el siguiente número, y no hace falta ningún
 * analizador de expresiones.
 *
 * ## La tira de teclas
 *
 * La secuencia secreta (§5.2) es el PIN seguido de «=» con la pantalla
 * enseñando solo ese número. Lo que se compara es **lo tecleado**, no el
 * número: un PIN `0042` se teclea `0`, `0`, `4`, `2`, la pantalla enseña `42`
 * como cualquier calculadora, y la tira sigue siendo `0042`. Si se comparara
 * el número, un PIN con ceros delante no abriría nunca. Por eso la entrada en
 * curso se guarda como la tira de teclas y el número se deriva de ella.
 *
 * Esta clase **no sabe** nada del PIN: solo dice, al pulsar «=», si lo que hay
 * en pantalla es una tira de 4 cifras o más tecleada a mano y sin nada
 * pendiente ([Resultado.candidata]). Quién la compara y cuándo lo decide
 * [PuertaSecreta].
 */
class Calculadora {

    enum class Tecla {
        D0, D1, D2, D3, D4, D5, D6, D7, D8, D9,
        COMA, MAS, MENOS, POR, ENTRE, PORCIENTO, SIGNO, BORRAR_TODO, RETROCESO, IGUAL;

        val cifra: Char? get() = if (ordinal <= D9.ordinal) '0' + ordinal else null

        companion object {
            fun deCifra(c: Char): Tecla = entries[c - '0']
        }
    }

    enum class Operador(val simbolo: String) { MAS("+"), MENOS("−"), POR("×"), ENTRE("÷") }

    /**
     * Lo que devuelve cada pulsación. [candidata] solo puede ser no nula al
     * pulsar «=»: es la tira tecleada cuando cumple la forma de la secuencia
     * secreta (número suelto de [MIN_CIFRAS_SECRETA]+ cifras, sin operador
     * pendiente, sin signo ni porcentaje ni coma).
     */
    data class Resultado(val candidata: String? = null)

    /** Lo pendiente de la operación encadenada: el valor acumulado y su operador. */
    private var acumulado: BigDecimal? = null
    private var pendiente: Operador? = null

    /**
     * La entrada en curso, como la tira de teclas: cifras y como mucho una
     * coma (guardada como '.'). Null = no hay entrada empezada y la pantalla
     * enseña [mostrado] (un resultado o el acumulado).
     */
    private var tira: StringBuilder? = null
    private var negativa = false

    /** La entrada la ha tocado algo que no es teclear cifras (± o %): ya no es una tira limpia. */
    private var tocada = false

    /** El valor de la entrada tras un %, que sustituye a lo tecleado. */
    private var sustituto: BigDecimal? = null

    /** Lo que se enseña cuando no hay entrada en curso. */
    private var mostrado: BigDecimal = BigDecimal.ZERO

    /** Tras una división por cero (o un número fuera de rango): hasta C o una cifra. */
    var error: Boolean = false
        private set

    fun pulsar(tecla: Calculadora.Tecla): Resultado {
        tecla.cifra?.let { cifra(it); return Resultado() }
        when (tecla) {
            Tecla.COMA -> coma()
            Tecla.MAS -> operador(Operador.MAS)
            Tecla.MENOS -> operador(Operador.MENOS)
            Tecla.POR -> operador(Operador.POR)
            Tecla.ENTRE -> operador(Operador.ENTRE)
            Tecla.PORCIENTO -> porciento()
            Tecla.SIGNO -> signo()
            Tecla.BORRAR_TODO -> borrarTodo()
            Tecla.RETROCESO -> retroceso()
            Tecla.IGUAL -> return igual()
            else -> Unit
        }
        return Resultado()
    }

    /** Atajo para las pruebas: «12+3=» etc. Espacios ignorados. */
    fun teclear(texto: String): Resultado {
        var ultimo = Resultado()
        for (c in texto) {
            ultimo = when (c) {
                in '0'..'9' -> pulsar(Tecla.deCifra(c))
                '.', ',' -> pulsar(Tecla.COMA)
                '+' -> pulsar(Tecla.MAS)
                '-', '−' -> pulsar(Tecla.MENOS)
                '*', '×', 'x' -> pulsar(Tecla.POR)
                '/', '÷' -> pulsar(Tecla.ENTRE)
                '%' -> pulsar(Tecla.PORCIENTO)
                's' -> pulsar(Tecla.SIGNO)
                'C' -> pulsar(Tecla.BORRAR_TODO)
                '<' -> pulsar(Tecla.RETROCESO)
                '=' -> pulsar(Tecla.IGUAL)
                ' ' -> ultimo
                else -> throw IllegalArgumentException("tecla desconocida: $c")
            }
        }
        return ultimo
    }

    // ---------------------------------------------------------------- teclas

    private fun cifra(c: Char) {
        if (error) borrarTodo()
        val t = tira
        if (t == null || sustituto != null) {
            empezarEntrada()
        }
        val actual = tira!!
        // Un tope como el de cualquier calculadora: 15 cifras tecleadas. La
        // tira tambien, para que la secuencia secreta no crezca sin fin.
        if (actual.count { it.isDigit() } >= MAX_CIFRAS) return
        actual.append(c)
    }

    private fun coma() {
        if (error) borrarTodo()
        if (tira == null || sustituto != null) empezarEntrada()
        val actual = tira!!
        if ('.' in actual) return
        actual.append('.')
    }

    private fun operador(op: Operador) {
        if (error) return
        if (tira != null) {
            // Hay un número tecleado: se aplica lo pendiente con él.
            val valor = valorEntrada()
            val acc = acumulado
            val p = pendiente
            val nuevo = if (acc != null && p != null) aplicar(acc, p, valor) ?: return else valor
            acumulado = nuevo
            mostrado = nuevo
            cerrarEntrada()
        } else if (acumulado == null) {
            // Sin entrada: el operador se aplica a lo que se ve (un resultado).
            acumulado = mostrado
        }
        // Dos operadores seguidos: el segundo sustituye al primero.
        pendiente = op
    }

    private fun igual(): Resultado {
        if (error) return Resultado()
        val acc = acumulado
        val p = pendiente
        if (acc != null && p != null) {
            if (tira != null) {
                val r = aplicar(acc, p, valorEntrada()) ?: return Resultado()
                mostrado = r
            } else {
                mostrado = acc
            }
            acumulado = null
            pendiente = null
            cerrarEntrada()
            return Resultado()
        }
        // Sin nada pendiente: una calculadora normal se limita a repetir el
        // número. Aquí, además, se dice si la tira tiene la forma de la
        // secuencia secreta.
        val candidata = candidataSecreta()
        if (tira != null) {
            mostrado = valorEntrada()
            cerrarEntrada()
        }
        acumulado = null
        return Resultado(candidata)
    }

    private fun porciento() {
        if (error) return
        val valor = valorActual()
        val acc = acumulado
        val nuevo = when (pendiente) {
            // «50 + 10 %» es 50 + 5, como en cualquier calculadora; con × y ÷,
            // o sin nada pendiente, el número entre cien.
            Operador.MAS, Operador.MENOS -> if (acc != null) acc.multiply(valor).movePointLeft(2) else valor.movePointLeft(2)
            else -> valor.movePointLeft(2)
        }
        if (tira == null) empezarEntrada()
        sustituto = nuevo.stripTrailingZeros()
        negativa = false
        tocada = true
    }

    private fun signo() {
        if (error) return
        if (tira == null) {
            // Sobre un resultado: se cambia el resultado y se sigue con él.
            if (pendiente == null) {
                mostrado = mostrado.negate()
            } else {
                // «5 + ±» empieza el siguiente número en negativo.
                empezarEntrada()
                negativa = true
                tocada = true
            }
            return
        }
        val s = sustituto
        if (s != null) sustituto = s.negate() else negativa = !negativa
        tocada = true
    }

    private fun borrarTodo() {
        acumulado = null
        pendiente = null
        cerrarEntrada()
        mostrado = BigDecimal.ZERO
        error = false
    }

    private fun retroceso() {
        if (error) {
            borrarTodo()
            return
        }
        val t = tira ?: return
        if (sustituto != null) {
            // Tras un %, el retroceso borra el número entero, no una cifra
            // de algo que ya no se tecleó así.
            empezarEntrada()
            return
        }
        if (t.isNotEmpty()) t.setLength(t.length - 1)
    }

    // ---------------------------------------------------------------- estado

    private fun empezarEntrada() {
        tira = StringBuilder()
        negativa = false
        tocada = false
        sustituto = null
    }

    private fun cerrarEntrada() {
        tira = null
        negativa = false
        tocada = false
        sustituto = null
    }

    private fun valorEntrada(): BigDecimal {
        sustituto?.let { return it }
        val t = tira?.toString().orEmpty()
        val limpio = t.trimEnd('.').ifEmpty { "0" }.let { if (it.startsWith('.')) "0$it" else it }
        val v = BigDecimal(limpio)
        return if (negativa) v.negate() else v
    }

    private fun valorActual(): BigDecimal = if (tira != null) valorEntrada() else mostrado

    /** Ver [Resultado.candidata]. */
    private fun candidataSecreta(): String? {
        val t = tira ?: return null
        if (pendiente != null || acumulado != null) return null
        if (tocada || negativa || sustituto != null) return null
        val s = t.toString()
        if (s.length < MIN_CIFRAS_SECRETA || !s.all { it in '0'..'9' }) return null
        return s
    }

    private fun aplicar(a: BigDecimal, op: Operador, b: BigDecimal): BigDecimal? {
        val r = when (op) {
            Operador.MAS -> a.add(b)
            Operador.MENOS -> a.subtract(b)
            Operador.POR -> a.multiply(b)
            Operador.ENTRE -> {
                if (b.signum() == 0) {
                    ponerError()
                    return null
                }
                a.divide(b, MathContext(PRECISION_DIVISION, RoundingMode.HALF_UP))
            }
        }
        // Lo que no cabe en ninguna pantalla es un error, no un número.
        if (r.abs() >= LIMITE) {
            ponerError()
            return null
        }
        return r.stripTrailingZeros()
    }

    private fun ponerError() {
        error = true
        acumulado = null
        pendiente = null
        cerrarEntrada()
        mostrado = BigDecimal.ZERO
    }

    // ---------------------------------------------------------------- pantalla

    /**
     * El número de la pantalla con [separador] como coma decimal. Lo tecleado
     * se enseña tal cual se va escribiendo (`3,` mientras se teclea `3,5`), sin
     * los ceros de delante; un resultado, con hasta 12 cifras significativas y
     * en notación `1,2345E+15` por encima. «Error» lo pinta la pantalla
     * ([error]).
     */
    fun pantalla(separador: Char = ','): String {
        if (error) return ""
        val t = tira
        if (t != null && sustituto == null) {
            var s = t.toString()
            // Sin ceros de delante, como cualquier calculadora: 0042 → 42.
            val entero = s.substringBefore('.').trimStart('0').ifEmpty { "0" }
            s = if ('.' in s) entero + "." + s.substringAfter('.') else entero
            if (negativa) s = "-$s"
            return s.replace('.', separador)
        }
        return formatear(valorActual(), separador)
    }

    /** La línea pequeña de arriba: «12 +» mientras hay un operador pendiente. */
    fun expresion(separador: Char = ','): String {
        val acc = acumulado ?: return ""
        val p = pendiente ?: return ""
        return formatear(acc, separador) + " " + p.simbolo
    }

    companion object {
        /** El mínimo del PIN en `SetPinDialog`: por debajo no se comprueba nada. */
        const val MIN_CIFRAS_SECRETA = 4
        const val MAX_CIFRAS = 15
        /** Cifras con que se divide; se enseñan [SIGNIFICATIVAS]. */
        private const val PRECISION_DIVISION = 20
        private const val SIGNIFICATIVAS = 12
        private val LIMITE = BigDecimal("1E100")
        private val UMBRAL_CIENTIFICA = BigDecimal("1E12")
        private val MINIMO_PLANO = BigDecimal("1E-9")

        fun formatear(valor: BigDecimal, separador: Char = ','): String {
            if (valor.signum() == 0) return "0"
            val redondeado = valor.round(MathContext(SIGNIFICATIVAS, RoundingMode.HALF_UP)).stripTrailingZeros()
            val abs = redondeado.abs()
            val texto = if (abs >= UMBRAL_CIENTIFICA || abs < MINIMO_PLANO) {
                cientifica(redondeado)
            } else {
                redondeado.toPlainString()
            }
            return texto.replace('.', separador)
        }

        /** `1.2345E+15`: mantisa con hasta 5 decimales, sin ceros de cola. */
        private fun cientifica(v: BigDecimal): String {
            val exp = v.precision() - v.scale() - 1
            val mantisa = v.movePointLeft(exp).round(MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros()
            val m = mantisa.toPlainString()
            return m + "E" + (if (exp >= 0) "+" else "-") + kotlin.math.abs(exp)
        }
    }
}
