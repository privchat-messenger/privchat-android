package es.secureaudit.privchat.chat

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest

/**
 * Bloqueo de la aplicacion cuando se queda en segundo plano.
 *
 * ## Por que existe
 *
 * El PIN cifra la base y la identidad, y eso protege de verdad contra quien te
 * copie los datos o te haga un analisis forense del telefono. Pero **no
 * bloqueaba la aplicacion**: `AppServices.getOrCreate` guarda la instancia ya
 * abierta y el servicio en primer plano mantiene el proceso vivo, asi que el
 * PIN se pedia una vez en la vida del proceso y nunca mas. Quien cogiera el
 * movil desbloqueado y abriera PrivChat lo veia todo.
 *
 * El dialogo del PIN ya avisaba de eso, asi que la app no mentia. Pero avisar
 * de una carencia no es lo mismo que no tenerla, y cualquiera espera que algo
 * llamado PIN pida el PIN.
 *
 * ## Que es y que no es
 *
 * Esto es un bloqueo **de la interfaz**, no un recifrado. Las claves siguen en
 * memoria mientras el proceso vive, y tienen que seguir: el servicio en segundo
 * plano necesita descifrar los mensajes que llegan con la pantalla apagada, que
 * es media razon de ser de la app. Cerrar el almacen al bloquear significaria
 * dejar de recibir.
 *
 * De modo que esto detiene a quien coge tu telefono, que es la amenaza real y
 * cotidiana, y no a quien tiene root o un depurador enganchado al proceso. Es
 * exactamente el mismo alcance que el bloqueo de aplicacion de WhatsApp o
 * Signal, y conviene no venderlo como mas de lo que es.
 *
 * ## El contador de intentos va en claro, a proposito
 *
 * Tiene que poder leerse **antes** de desbloquear nada, asi que vive en
 * `SharedPreferences` y no en la base cifrada. Quien tenga root puede ponerlo a
 * cero; quien tenga root tiene problemas mayores. Lo que si consigue es que
 * matar la app entre intentos no reinicie la cuenta, que es como se saltaria un
 * contador que solo viviera en memoria.
 */
object AppLock {

    /** Margen antes de bloquear. Ver [Preferences.appLockDelaySeconds]. */
    private const val SIN_MARCA = -1L

    @Volatile
    private var bloqueada = false

    @Volatile
    private var salidaEn = SIN_MARCA

    /**
     * Si la interfaz esta delante del usuario.
     *
     * Vive aqui y no en un objeto aparte porque este ya es quien observa las
     * transiciones del ciclo de vida: un segundo observador para un solo
     * booleano seria otra cosa que mantener sincronizada.
     *
     * Lo usa el aviso de mensaje nuevo, que no debe sonar si el usuario ya
     * esta mirando la conversacion.
     */
    @Volatile
    private var enPrimerPlano = false

    fun enPrimerPlano(): Boolean = enPrimerPlano

    /** Si hay que pedir el PIN antes de enseñar nada. */
    fun bloqueada(): Boolean = bloqueada

    /**
     * La app se va a segundo plano. No se bloquea aqui sino al volver: si se
     * bloqueara ahora, el usuario que abre el selector de archivos para
     * adjuntar algo se encontraria la pantalla de PIN al volver de elegirlo,
     * tres segundos despues, y acabaria apagando la funcion. Con el plazo en
     * Â«al instanteÂ» pasa justo eso, y lo dice el ajuste: es lo que esa
     * persona ha elegido.
     *
     * La marca es `elapsedRealtime`, el reloj monotonico que cuenta tambien
     * en suspension y que nadie puede mover desde Ajustes: con el reloj de
     * pared, atrasar la hora del telefono alargaria el plazo.
     */
    fun alSalir() {
        enPrimerPlano = false
        salidaEn = SystemClock.elapsedRealtime()
    }

    /**
     * Se ha apagado la pantalla (`ACTION_SCREEN_OFF`). Cuenta igual que irse
     * al fondo: la amenaza es la misma â€”el telefono fuera de la vistaâ€” y
     * Android no siempre para la actividad al apagar la pantalla a tiempo de
     * que `ON_STOP` deje la marca. Si ya habia una marca anterior se conserva,
     * que es la mas antigua y por tanto la que mas protege.
     */
    fun alApagarPantalla() {
        if (salidaEn == SIN_MARCA) salidaEn = SystemClock.elapsedRealtime()
    }

    /**
     * La app vuelve al frente. Devuelve true si toca pedir el PIN.
     *
     * Si vuelve antes del plazo, la marca se olvida: el plazo se cancela y la
     * proxima salida empieza a contar de cero.
     */
    fun alVolver(context: Context): Boolean {
        enPrimerPlano = true
        if (bloqueada) return true
        if (!procede(context)) return false
        val marca = salidaEn
        if (marca == SIN_MARCA) return false
        val fuera = (SystemClock.elapsedRealtime() - marca) / 1000
        if (fuera >= Preferences.appLockDelaySeconds(context)) bloqueada = true
        salidaEn = SIN_MARCA
        return bloqueada
    }

    /** Bloquear ahora mismo, sin esperar al margen. */
    fun bloquearYa(context: Context) {
        if (procede(context)) bloqueada = true
    }

    /**
     * Cuántas veces se ha pedido bloquear desde una pantalla que no es la
     * raíz («Probarlo ahora» del disfraz de calculadora, 2.24.0). La raíz lo
     * observa y vuelve a leer [bloqueada]: así el botón vive en `DisfrazUi`
     * sin subir un callback por `ReadyApp`, que no puede crecer. Es estado
     * de Compose en un objeto, como `Disfraz.puestoUi`.
     */
    val bloqueoPedido = androidx.compose.runtime.mutableIntStateOf(0)

    /** [bloquearYa] y aviso a la raíz. Solo procede con PIN puesto, como siempre. */
    fun bloquearYaDesdeLaInterfaz(context: Context) {
        bloquearYa(context)
        bloqueoPedido.intValue++
    }

    /**
     * Con el disfraz de calculadora puesto el bloqueo va siempre encendido
     * (docs/diseno-calculadora.md §5.5): una calculadora que, al volver,
     * enseña la lista de chats no disfraza nada. El plazo elegido se respeta.
     */
    private fun procede(context: Context): Boolean =
        (Preferences.appLockEnabled(context) || es.secureaudit.privchat.disfraz.Disfraz.puesto(context)) &&
            clavesDe(context).pinEnabled()

    /**
     * Comprueba el PIN contra la sesion ya abierta.
     *
     * No vuelve a abrir la base ni recrea nada: deriva la clave de contenido
     * con el PIN tecleado y la compara con la que los servicios ya tienen. Si
     * coinciden, el PIN es el bueno.
     *
     * La comparacion es en tiempo constante. Aqui el canal lateral seria
     * rebuscado —hace falta el telefono en la mano y Argon2id domina el
     * tiempo— pero comparar secretos con `==` es la clase de atajo que luego se
     * copia a un sitio donde si importa.
     */
    fun desbloquear(context: Context, servicios: PrivChatServices, pin: String): Boolean =
        // Con un cambio de PIN a medias, el PIN bueno no abriria y contaria un
        // intento (fallo 124, revision §2.1): se espera a que termine.
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.leer { desbloquearAhora(context, servicios, pin) }

    private fun desbloquearAhora(context: Context, servicios: PrivChatServices, pin: String): Boolean {
        val actual = servicios.contentKey() ?: return false
        val derivada = try {
            // Solo hace falta la clave de contenido: la passphrase que deriva
            // a la vez se borra en el acto, que para comparar no sirve.
            clavesDe(context).derive(pin).let { claves ->
                claves.contentKey.copyOf().also { claves.borrar() }
            }
        } catch (e: Exception) {
            return false
        }
        val correcto = MessageDigest.isEqual(actual, derivada)
        // La copia derivada ya ha hecho su trabajo (lote de endurecimiento,
        // punto 5): fuera del monton antes de que la JVM decida cuando.
        derivada.fill(0)
        if (correcto) {
            bloqueada = false
            salidaEn = SIN_MARCA
            Preferences.setIntentosFallidos(context, 0)
        }
        return correcto
    }

    /**
     * Registra un intento fallido. Devuelve true si toca borrarlo todo.
     *
     * El borrado es **opcional y viene apagado**: una app que destruye la
     * identidad sola es un riesgo por si misma, y el fallo mas probable no es
     * un atacante sino un bolsillo o un niño. Quien lo enciende sabe lo que
     * gana y lo que arriesga, y se le dice al encenderlo.
     */
    fun intentoFallido(context: Context): Boolean {
        val fallos = Preferences.intentosFallidos(context) + 1
        Preferences.setIntentosFallidos(context, fallos)
        return Preferences.wipeOnFailedAttempts(context) && fallos >= Preferences.INTENTOS_MAXIMOS
    }

    fun intentosRestantes(context: Context): Int =
        (Preferences.INTENTOS_MAXIMOS - Preferences.intentosFallidos(context)).coerceAtLeast(0)

    /** Tras un borrado de fabrica no queda nada que bloquear. */
    fun olvidar(context: Context) {
        bloqueada = false
        salidaEn = SIN_MARCA
        Preferences.setIntentosFallidos(context, 0)
    }
}
