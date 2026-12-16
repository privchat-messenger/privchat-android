package es.secureaudit.privchat

import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.privchat.service.Notificaciones
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Los avisos con el disfraz de calculadora puesto (docs/diseno-calculadora.md
 * §6.4), contra el NotificationManager de verdad del AVD desechable:
 * el aviso de mensaje nuevo no se pinta; el recordatorio sí, sin texto.
 * Deja el fichero del disfraz como lo encontró.
 *
 * Solo en el AVD desechable (`am instrument`), nunca en los emparejados.
 */
@RunWith(AndroidJUnit4::class)
class DisfrazAvisosTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("privchat_disfraz", Context.MODE_PRIVATE)
    private var antes = false

    @Before
    fun guardar() {
        antes = prefs.getBoolean("puesto", false)
        Notificaciones.limpiar(context)
        Notificaciones.quitarRecordatorios(context)
    }

    @After
    fun restaurar() {
        prefs.edit().putBoolean("puesto", antes).commit()
        Notificaciones.limpiar(context)
        Notificaciones.quitarRecordatorios(context)
    }

    private fun mensaje() = nm.activeNotifications.firstOrNull { it.notification.channelId == "privchat_mensajes" }

    @Test
    fun sinDisfrazElAvisoDeMensajeSale() {
        prefs.edit().putBoolean("puesto", false).commit()
        Notificaciones.crearCanal(context)
        Notificaciones.avisar(context, "Ana", "hola")
        Thread.sleep(500)
        assertNotNull("sin disfraz el aviso de mensaje tiene que salir", mensaje())
    }

    @Test
    fun conDisfrazElAvisoDeMensajeNoSale() {
        prefs.edit().putBoolean("puesto", true).commit()
        Notificaciones.crearCanal(context)
        Notificaciones.avisar(context, "Ana", "hola")
        Notificaciones.avisarCanales(context)
        Thread.sleep(500)
        assertNull("con disfraz no hay aviso de mensaje", mensaje())
        assertNull(
            "ni de novedades de canales",
            nm.activeNotifications.firstOrNull { it.notification.channelId == "privchat_canales" },
        )
    }

    @Test
    fun conDisfrazElRecordatorioSuenaSinTexto() {
        prefs.edit().putBoolean("puesto", true).commit()
        Notificaciones.crearCanal(context)
        val aviso = es.secureaudit.privchat.agenda.AvisoVencido(
            msgId = "prueba-disfraz",
            chatId = "notas",
            texto = "Médico a las 5",
            tocaba = System.currentTimeMillis() / 1000.0,
            deAgenda = true,
            ocurrencia = null,
        )
        Notificaciones.avisarAgenda(context, listOf(aviso)) { "Mis notas" }
        Thread.sleep(500)
        val r = nm.activeNotifications.firstOrNull { it.notification.channelId == "privchat_recordatorios" }
        assertNotNull("el recordatorio tiene que salir con el disfraz", r)
        assertNull("y sin texto", r!!.notification.extras.getCharSequence("android.text"))
        assertEquals(context.getString(R.string.notif_recordatorio), r.notification.extras.getCharSequence("android.title").toString())
    }
}
