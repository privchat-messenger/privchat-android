package es.secureaudit.privchat

import android.app.Application
import es.secureaudit.p2pmsg.Registro
import es.secureaudit.privchat.chat.SumideroLogcat
import es.secureaudit.privchat.chat.TextosMotor
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class PrivChatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Insertamos BouncyCastle en la primera posición para asegurar
        // que JCA lo encuentre antes que los proveedores nativos incompletos.
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.insertProviderAt(BouncyCastleProvider(), 1)
        // El nucleo portable no conoce logcat: se le da aqui, en los dos
        // procesos posibles de la app (interfaz y servicio pasan por este
        // onCreate). Sin esto escribiria a stderr, que en Android no lee nadie.
        Registro.sumidero = SumideroLogcat
        // El reloj elegido en Ajustes → Apariencia (24 h o a. m./p. m.), también
        // para el proceso del servicio, que no pinta la interfaz pero sí avisos.
        runCatching { es.secureaudit.privchat.chat.Preferences.apariencia(this) }
        // Los textos que pinta el motor (2.22.1, §4.125): con los recursos de
        // la app, en su idioma. Se leen en cada llamada, asi que cambiar el
        // idioma de la app los cambia sin reiniciar nada.
        TextosMotor.traductor = { clave, a -> textoMotor(this, clave, a) }
    }
}

/** Cada [TextosMotor.Clave] con su cadena. Un `when` sin `else`: una clave nueva no compila sin su cadena. */
internal fun textoMotor(context: android.content.Context, clave: TextosMotor.Clave, a: List<String>): String {
    fun s(id: Int) = context.getString(id)
    fun s1(id: Int) = context.getString(id, a.getOrElse(0) { "" })
    return when (clave) {
        TextosMotor.Clave.PREVIA_RECIBIENDO -> s1(R.string.motor_previa_recibiendo)
        TextosMotor.Clave.PREVIA_UNA_VEZ -> s(R.string.motor_previa_una_vez)
        TextosMotor.Clave.ARCHIVO -> s(R.string.motor_archivo)
        TextosMotor.Clave.MIEMBRO -> s1(R.string.motor_miembro)
        TextosMotor.Clave.CONTACTO_SIN_NOMBRE -> s1(R.string.motor_contacto_sin_nombre)
        TextosMotor.Clave.MI_BUZON -> s(R.string.motor_mi_buzon)
        TextosMotor.Clave.INVITACION_MI_QR -> s(R.string.motor_invitacion_mi_qr)
        TextosMotor.Clave.INVITACION_MI_ENLACE -> s(R.string.motor_invitacion_mi_enlace)
        TextosMotor.Clave.PREVIA_UBICACION -> s(R.string.motor_previa_ubicacion)
        TextosMotor.Clave.PREVIA_FOTO -> s(R.string.motor_previa_foto)
        TextosMotor.Clave.PREVIA_VIDEO -> s(R.string.motor_previa_video)
        TextosMotor.Clave.PREVIA_NOTA_VOZ -> s(R.string.motor_previa_nota_voz)
        TextosMotor.Clave.AVISO_NOTA_VOZ_GRUPO -> s(R.string.motor_aviso_nota_voz_grupo)
        TextosMotor.Clave.PREVIA_PEGATINA -> s(R.string.motor_previa_pegatina)
        TextosMotor.Clave.PREVIA_LLAMADA -> s(R.string.motor_previa_llamada)
        TextosMotor.Clave.PREVIA_VIDEOLLAMADA -> s(R.string.motor_previa_videollamada)
        TextosMotor.Clave.PREVIA_LLAMADA_PERDIDA -> s(R.string.motor_previa_llamada_perdida)
        TextosMotor.Clave.PREVIA_SALA -> s(R.string.motor_previa_sala)
        TextosMotor.Clave.PREVIA_SALA_VIDEO -> s(R.string.motor_previa_sala_video)
        TextosMotor.Clave.PREVIA_DIRECTO -> s(R.string.motor_previa_directo)
        TextosMotor.Clave.PREVIA_PAGO_ENVIADO -> s1(R.string.motor_previa_pago_enviado)
        TextosMotor.Clave.PREVIA_PAGO_RECIBIDO -> s1(R.string.motor_previa_pago_recibido)
        TextosMotor.Clave.PREVIA_ELIMINADO -> s(R.string.motor_previa_eliminado)
        TextosMotor.Clave.PEER_PRUEBA -> s(R.string.motor_peer_prueba)
        TextosMotor.Clave.VERIFICAR_YA_NO_EXISTE -> s(R.string.motor_verificar_ya_no_existe)
        TextosMotor.Clave.VERIFICAR_SIN_CLAVES -> s(R.string.motor_verificar_sin_claves)
        TextosMotor.Clave.BUZON_DESCARTADOS -> context.getString(
            R.string.buzon_descartados,
            a.getOrElse(0) { "0" }.toIntOrNull() ?: 0,
            a.getOrElse(1) { "0" }.toIntOrNull() ?: 0,
        )
        TextosMotor.Clave.CANAL_SIN_NOMBRE -> s(R.string.motor_canal_sin_nombre)
    }
}
