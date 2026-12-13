package es.secureaudit.privchat.ui

import android.content.Context
import android.content.res.Resources
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.p2pmsg.storage.Copia
import es.secureaudit.p2pmsg.storage.Mudanza
import es.secureaudit.p2pmsg.storage.Registros
import es.secureaudit.privchat.Attachments
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.Bloqueado
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.CopiaApp
import es.secureaudit.privchat.chat.DemasiadoGrande
import es.secureaudit.privchat.chat.EncuestaCerrada
import es.secureaudit.privchat.chat.MudanzaApp
import es.secureaudit.privchat.chat.SinPermiso
import es.secureaudit.privchat.chat.SinSesion
import es.secureaudit.privchat.chat.SinSoporteGb
import es.secureaudit.privchat.chat.SoloLectura
import es.secureaudit.privchat.chat.TopePanico
import es.secureaudit.privchat.copia.ColocadorDeDirectorio
import es.secureaudit.privchat.copia.Completar
import es.secureaudit.privchat.copia.CopiaYaNoEsta
import es.secureaudit.privchat.copia.SinCopiasHechas

/**
 * El texto que ve la persona cuando algo falla (2.22.1, docs/implementacion.md
 * §4.125): **nunca el `message` de una excepción tal cual**, que está en
 * español y a veces es técnico. Se elige por el TIPO de la excepción, en el
 * idioma de la app. Lo que la app lanza con un texto ya traducido (las de
 * `CopiaApp` y `MudanzaApp`, que tienen `Context`) sí se enseña tal cual.
 * Lo que no se reconoce dice que algo falló y el nombre de la clase, que
 * sirve para reportarlo sin pintar frases de otro idioma.
 *
 * Devuelve null si no lo reconoce, para que quien llama pueda probar sus
 * propios casos antes del genérico ([textoDeErrorOGenerico]).
 */
fun textoDeError(context: Context, e: Throwable): String? = textoDeError(context.resources, e)

/**
 * Lo mismo leyendo por [Resources]: es lo que usa la interfaz, con
 * `LocalResources.current`, que sí se invalida al cambiar la configuración
 * (regla LocalContextGetResourceValueCall de Compose). La versión con
 * `Context` queda para el servicio, las copias y la mudanza.
 */
fun textoDeError(res: Resources, e: Throwable): String? = when (e) {
    is Invitation.InvalidInvitation -> res.getString(
        when (e.motivo) {
            Invitation.MotivoInvitacionInvalida.NO_ES_PRIVCHAT -> R.string.invitation_error_not_privchat
            Invitation.MotivoInvitacionInvalida.VERSION_NO_SOPORTADA -> R.string.invitation_error_unsupported_version
            Invitation.MotivoInvitacionInvalida.MAL_FORMADA -> R.string.invitation_error_malformed
            Invitation.MotivoInvitacionInvalida.INCOMPLETA -> R.string.invitation_error_incomplete
            Invitation.MotivoInvitacionInvalida.MANIPULADA -> R.string.invitation_error_tampered
            Invitation.MotivoInvitacionInvalida.ES_LA_TUYA -> R.string.invitation_error_is_yours
            Invitation.MotivoInvitacionInvalida.YA_EXISTE -> R.string.invitation_error_already_exists
            Invitation.MotivoInvitacionInvalida.DE_VERSION_ANTERIOR -> R.string.invitation_error_previous_version
            Invitation.MotivoInvitacionInvalida.CADUCADA -> R.string.invitation_error_expired
        },
    )
    is es.secureaudit.p2pmsg.protocol.Canal.CanalInvalido -> res.getString(R.string.canal_err_invitacion)
    is SinSesion -> res.getString(R.string.error_sin_sesion)
    is Bloqueado -> res.getString(R.string.error_bloqueado)
    is SoloLectura -> res.getString(R.string.error_solo_lectura)
    is SinPermiso -> res.getString(R.string.error_sin_permiso)
    is EncuestaCerrada -> res.getString(R.string.error_encuesta_cerrada)
    is SinSoporteGb -> res.getString(R.string.error_sin_soporte_gb, Attachments.tamanoLegible(e.topeBytes))
    is DemasiadoGrande -> res.getString(R.string.error_demasiado_grande, Attachments.tamanoLegible(e.techoBytes))
    is ChatEngine.OrigenPerdido -> res.getString(R.string.error_origen_perdido)
    is TopePanico -> res.getString(R.string.panico_contacto_tope)
    is ChatEngine.DemasiadosClips -> res.getString(R.string.historias_demasiados, e.maximo)
    is Attachments.TooLarge -> res.getString(R.string.attachment_too_large, e.megasAdjunto, e.megasMaximo)
    // Copia periódica y mudanza.
    is Copia.FraseIncorrecta -> res.getString(R.string.copia_frase_incorrecta)
    is Copia.FraseMalFormada -> res.getString(R.string.copia_frase_mal_formada)
    is Completar.IdentidadDistinta -> res.getString(R.string.copia_otra_identidad)
    is Copia.CopiaInvalida, is Registros.RegistroInvalido, is Registros.ManifiestoNoAbre ->
        res.getString(R.string.copia_err_danada)
    is SinCopiasHechas -> res.getString(R.string.copia_err_sin_copias)
    is CopiaYaNoEsta -> res.getString(R.string.copia_err_ya_no_esta)
    is ColocadorDeDirectorio.CopiaImposible -> when (e.motivo) {
        ColocadorDeDirectorio.Motivo.FALTA_MATERIAL -> res.getString(R.string.copia_err_falta_material)
        ColocadorDeDirectorio.Motivo.FALTA_PIEZA -> res.getString(R.string.copia_err_falta_pieza, e.pieza.orEmpty())
        ColocadorDeDirectorio.Motivo.FALTA_BASE -> res.getString(R.string.copia_err_falta_base)
        ColocadorDeDirectorio.Motivo.PIN_NO_ABRE -> res.getString(R.string.copia_err_pin_no_abre)
        ColocadorDeDirectorio.Motivo.FALTA_PIN -> res.getString(R.string.copia_err_falta_pin)
    }
    is Mudanza.FraseIncorrecta -> res.getString(R.string.mudanza_err_frase_incorrecta)
    is Mudanza.MudanzaDeVersionAnterior -> res.getString(R.string.mudanza_err_version_anterior)
    is Mudanza.MudanzaInvalida -> res.getString(R.string.mudanza_err_danada)
    // Estas dos ya traen el texto en el idioma de la app (las lanza la app con su Context).
    is CopiaApp.CopiaImposible -> e.message
    is MudanzaApp.MudanzaImposible -> e.message
    // El almacen y las claves (fallo 124, §1.5.d del diagnostico): ninguna de
    // estas vuelve a salir como «Algo fallo (cr4)».
    is es.secureaudit.p2pmsg.storage.WrongPinException -> res.getString(R.string.error_pin_wrong_vault)
    is es.secureaudit.p2pmsg.storage.PinRequiredException -> res.getString(R.string.error_pin_required)
    is es.secureaudit.p2pmsg.storage.OperacionDeClaves.OperacionEnCurso ->
        res.getString(R.string.claves_en_curso_error, nombreDeOperacion(res, e.tipo))
    is es.secureaudit.p2pmsg.storage.SinEspacioParaCambiarElPin ->
        res.getString(R.string.error_sin_espacio_pin, Attachments.tamanoLegible(e.faltanBytes))
    is es.secureaudit.p2pmsg.storage.VaultUnavailableException -> res.getString(R.string.error_keystore)
    is es.secureaudit.p2pmsg.storage.BaseIlegibleException -> res.getString(R.string.error_base_no_abre)
    else -> if (es.secureaudit.p2pmsg.storage.ClaveBaseDerivada.esClaveQueNoAbre(e)) res.getString(R.string.error_base_no_abre) else null
}

/** El nombre de una operacion de claves, en el idioma de la app. */
fun nombreDeOperacion(context: Context, tipo: es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo): String =
    nombreDeOperacion(context.resources, tipo)

fun nombreDeOperacion(res: Resources, tipo: es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo): String = res.getString(
    when (tipo) {
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.PONER_PIN -> R.string.claves_tipo_poner
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.QUITAR_PIN -> R.string.claves_tipo_quitar
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.PIN_PANICO -> R.string.claves_tipo_panico
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.MUDANZA -> R.string.claves_tipo_mudanza
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.COPIA -> R.string.claves_tipo_copia
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.RESTAURAR -> R.string.claves_tipo_restaurar
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.MIGRAR_B6 -> R.string.claves_tipo_migrar
        es.secureaudit.p2pmsg.storage.OperacionDeClaves.Tipo.BORRAR_TODO -> R.string.claves_tipo_borrar
    },
)

/** [textoDeError], y si no lo reconoce, «algo falló» con el nombre de la clase. */
fun textoDeErrorOGenerico(context: Context, e: Throwable): String = textoDeErrorOGenerico(context.resources, e)

fun textoDeErrorOGenerico(res: Resources, e: Throwable): String =
    textoDeError(res, e) ?: res.getString(R.string.error_generico, e::class.simpleName ?: "?")
