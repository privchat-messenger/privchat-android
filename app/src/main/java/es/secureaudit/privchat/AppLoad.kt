package es.secureaudit.privchat

import android.content.Context
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.p2pmsg.storage.IdentityUnavailableException
import es.secureaudit.p2pmsg.storage.PinRequiredException
import es.secureaudit.p2pmsg.storage.WrongPinException
import es.secureaudit.p2pmsg.storage.BaseIlegibleException
import android.database.sqlite.SQLiteException

/**
 * Resultado de arrancar la app. El caso [Unavailable] existe porque la
 * identidad puede estar guardada pero ilegible (Keystore reseteado, backup
 * restaurado en otro dispositivo): en ese caso hay que preguntar al usuario,
 * nunca generar otra identidad por nuestra cuenta.
 */
sealed interface AppLoad {
    data object Loading : AppLoad
    data class Ready(val services: PrivChatServices) : AppLoad
    data class Unavailable(val reason: String) : AppLoad

    /** El almacén está protegido con PIN y todavía no se ha introducido. */
    data class Locked(val wrongPin: Boolean) : AppLoad

    /**
     * La identidad abre pero la base no (fallo 124, §1.5.f y §7.9 del
     * diagnóstico): el PIN es el bueno y aun así no hay conversaciones que
     * abrir. Nunca se pinta como «PIN incorrecto»: la pantalla dice la verdad
     * y ofrece lo que conserva la identidad.
     */
    data class BaseIlegible(val conPin: Boolean) : AppLoad

    /**
     * Hay una identidad de PrivChat 1.x guardada y el usuario todavía no ha
     * visto la pantalla que explica qué va a pasar con ella
     * (docs/diseno-firmas-postcuanticas.md §7.1). Nada arranca hasta que la
     * confirme: la app no puede funcionar con esa identidad y no va a
     * cambiarla a sus espaldas.
     */
    data object MigracionPendiente : AppLoad
}

/** Bloqueante (Keystore, disco, SQLCipher): llamar desde un dispatcher de IO. */
fun loadApp(context: Context, pin: String? = null, alConfirmarPin: (() -> Unit)? = null): AppLoad = try {
    AppLoad.Ready(AppServices.getOrCreate(context, pin, alConfirmarPin))
} catch (e: PinRequiredException) {
    AppLoad.Locked(wrongPin = false)
} catch (e: PrivChatServices.MigracionPendienteException) {
    AppLoad.MigracionPendiente
} catch (e: BaseIlegibleException) {
    // Solo despues de que `create` haya agotado la recuperacion del diario y
    // la derivada sin PIN (fallo 124): lo que viene roto de antes de la 2.24.0.
    AppLoad.BaseIlegible(e.conPin)
} catch (e: WrongPinException) {
    // La excepcion propia de "esto no abre con esta clave". Con PIN puesto, la
    // identidad se descifra antes que la base, asi que este es el camino
    // habitual de un PIN mal tecleado — y sin este catch acababa en la
    // pantalla de error irrecuperable, que dice que la clave del Keystore ya
    // no sirve (falso), no ofrece donde volver a escribir el PIN, y pone
    // "Borrar todo y empezar de cero" al alcance del dedo. Un error de tecleo
    // no puede llevar a un boton que destruye la identidad para siempre.
    AppLoad.Locked(wrongPin = true)
} catch (e: SQLiteException) {
    // Solo la firma concreta de "esto no descifra" cuenta como PIN incorrecto.
    // Tratar cualquier SQLiteException como PIN malo manda al usuario a probar
    // combinaciones cuando el problema real es otro — y esconde el error de
    // verdad, que es justo lo contrario de lo que debe hacer un mensaje.
    val wrongKey = e.message?.contains("file is not a database", ignoreCase = true) == true
    if (pin != null && wrongKey) AppLoad.Locked(wrongPin = true) else AppLoad.Unavailable(e.toString())
} catch (e: IdentityUnavailableException) {
    // En el idioma de la app (2.22.1, §4.125); el detalle tecnico, al registro.
    AppLoad.Unavailable(context.getString(R.string.load_identidad_ilegible))
} catch (e: Exception) {
    AppLoad.Unavailable(e.toString())
}
