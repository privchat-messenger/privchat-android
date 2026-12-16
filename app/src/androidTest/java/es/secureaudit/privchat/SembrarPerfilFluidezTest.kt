package es.secureaudit.privchat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.secureaudit.p2pmsg.crypto.AlmacenPrekeys
import es.secureaudit.p2pmsg.crypto.ClavePrivadaX25519
import es.secureaudit.p2pmsg.crypto.CryptoPrimitives
import es.secureaudit.p2pmsg.crypto.IdentityKeyPair
import es.secureaudit.p2pmsg.crypto.PrekeyBundle
import es.secureaudit.p2pmsg.protocol.Invitation
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.privchat.agenda.DatosEntrada
import es.secureaudit.privchat.agenda.Fecha
import es.secureaudit.privchat.agenda.Momento
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.ChatEngine
import es.secureaudit.privchat.chat.PrivChatServices
import es.secureaudit.privchat.chat.abrirSecureStorage
import es.secureaudit.privchat.chat.clavesDe
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar

/**
 * DIAGNÓSTICO de fluidez (docs/prompt-anexo-fluidez-y-calculadora.md,
 * incidencias 3 y 4). No prueba nada: **siembra un perfil realista** en el
 * almacén de la app instalada —unos 50 chats, grupos, canales, pestañas
 * personalizadas y «Mis notas» con agenda y adjuntos— para medir después,
 * en una compilación de release con R8, lo que tarda cambiar de pestaña,
 * entrar en un chat y ver aparecer lo que se envía.
 *
 * Corre dentro del proceso de la app (instrumentada, sobre el APK debug) y
 * deja los datos en disco; después se instala encima el release firmado con
 * la misma clave y abre ese mismo perfil. Doce contactos son motores de
 * verdad dentro del proceso (como el peer de prueba, por el bus local), así
 * que tienen sesión en los dos sentidos y contestan: eso da mensajes
 * entrantes y «no leídos» reales. El resto son contactos pasivos con sesión
 * de ida (su invitación la firma una identidad desechable).
 *
 * Nunca contra los emuladores emparejados ni contra un teléfono real: se
 * lanza con `am instrument` y `adb -s emulator-5594`.
 */
@RunWith(AndroidJUnit4::class)
class SembrarPerfilFluidezTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** Prekeys en memoria para los motores falsos (copiado del diagnóstico JVM). */
    private class PrekeysEnMemoria(private val identity: IdentityKeyPair) : AlmacenPrekeys {
        private val gens = mutableListOf(PrekeyBundle.generate(identity, numOneTime = 0))
        private val otps = LinkedHashMap<String, ClavePrivadaX25519>()
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        @Synchronized override fun vigente() = gens.first()
        @Synchronized override fun generaciones() = gens.toList()
        @Synchronized override fun nuevaOtp(inviteId: String): ByteArray {
            val par = CryptoPrimitives.generateX25519()
            otps[par.publicKey.hex()] = par.jcaPrivate
            return par.publicKey
        }
        @Synchronized override fun otpPrivada(publica: ByteArray) = otps[publica.hex()]
        @Synchronized override fun consumirOtp(publica: ByteArray) { otps.remove(publica.hex()) }
        override fun mantenimiento(ahoraMs: Long) = false
        override fun rotarAhora(): Boolean { gens.add(0, PrekeyBundle.generate(identity, numOneTime = 0)); return true }
        override fun olvidarClaves() {}
    }

    /** Un contacto de verdad dentro del proceso: motor, base propia y bus local. */
    private inner class Vivo(val nombre: String, keys: DatabaseKey.Keys, i: Int) {
        val identity: IdentityKeyPair = IdentityKeyPair.generate()
        val storage = abrirSecureStorage(ctx, "siembra_vivo_$i.db", keys.databasePassphrase)
        val engine = ChatEngine(
            identity = identity,
            prekeys = PrekeysEnMemoria(identity),
            storage = storage,
            transport = LoopbackTransport(PrivChatServices.loopbackAddress(identity.peerId)),
            displayName = nombre,
            attachmentsDir = File(ctx.filesDir, "siembra_att_$i"),
            contentKey = keys.contentKey,
        ).also {
            it.direccionesLocalesPermitidas = true
            it.onIncomingText = { de, texto -> it.sendText(de, "Recibido: ${texto.take(40)}") }
            it.start()
        }
        val peerId: String get() = identity.peerId
        fun cerrar() { runCatching { engine.close() }; runCatching { storage.close() } }
    }

    private fun jpeg(ancho: Int, alto: Int, semilla: Int, calidad: Int = 85): ByteArray {
        val bmp = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        val r = java.util.Random(semilla.toLong())
        c.drawColor(Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256)))
        repeat(60) {
            p.color = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
            c.drawCircle(r.nextInt(ancho).toFloat(), r.nextInt(alto).toFloat(), 10f + r.nextInt(ancho / 4), p)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, calidad, out)
        return out.toByteArray()
    }

    private fun pdf(paginas: Int): ByteArray {
        val sb = StringBuilder("%PDF-1.4\n")
        sb.append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
        sb.append("2 0 obj << /Type /Pages /Kids [")
        for (i in 0 until paginas) sb.append("${3 + i} 0 R ")
        sb.append("] /Count $paginas >> endobj\n")
        for (i in 0 until paginas) sb.append("${3 + i} 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] >> endobj\n")
        sb.append("trailer << /Root 1 0 R >>\n%%EOF\n")
        return sb.toString().toByteArray()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun sembrarPerfilRealista() {
        val services = AppServices.getOrCreate(ctx)
        val engine = services.engine
        val keys = clavesDe(ctx).derive()

        // El peer de prueba de siempre: contesta y tiene sesión.
        services.createTestPeer()

        val nombres = listOf(
            "Ana", "Bruno", "Carla", "Daniel", "Elena", "Fermín", "Gloria", "Hugo", "Irene", "Jorge",
            "Katia", "Luis", "Marta", "Nacho", "Olga", "Pablo", "Quique", "Rosa", "Sergio", "Teresa",
            "Ulises", "Vera", "Wenceslao", "Ximena", "Yago", "Zoe", "Abuela", "Tío Pepe", "Vecina 3ºB", "Taller",
            "Dentista", "Colegio", "Fontanero", "Banco", "Club de lectura", "Padel", "Coro", "Huerto", "Mecánico", "Carmen",
            "Diego", "Esther", "Félix", "Gema", "Hilario", "Inés", "Javi", "Lola", "Mónica", "Nuria",
        )

        // Doce contactos vivos (motores de verdad): sesión en los dos sentidos.
        val vivos = (0 until 12).map { Vivo(nombres[it], keys, it) }
        for ((i, v) in vivos.withIndex()) {
            val inv = v.engine.createInvitation("perfil")
            engine.addContactFromInvitation(inv, v.nombre)
            repeat(3 + i % 5) { k ->
                engine.sendText(v.peerId, "Hola ${v.nombre}, te escribo por lo del ${listOf("sábado", "trabajo", "viaje", "cumpleaños", "informe")[k % 5]} ($k).")
                Thread.sleep(120)
            }
        }
        // Que lleguen las respuestas (bus local): no leídos de verdad.
        Thread.sleep(4_000)
        // La mitad se lee; el resto se queda con «no leídos».
        for (v in vivos.take(6)) engine.markRead(v.peerId)

        // Contactos pasivos: invitación firmada por una identidad desechable.
        for (i in 12 until nombres.size) {
            val id = IdentityKeyPair.generate()
            val bundle = PrekeyBundle.generate(id, numOneTime = 0).bundle
            val inviteId = CryptoPrimitives.randomBytes(Invitation.INVITE_ID_BYTES).hex()
            val inv = Invitation.encode(inviteId, PrivChatServices.loopbackAddress(id.peerId), nombres[i], bundle)
            val peer = engine.addContactFromInvitation(inv, nombres[i])
            engine.sendText(peer, "¿Quedamos esta semana? Dime qué día te viene bien.")
            if (i % 3 == 0) engine.sendText(peer, "Te mando luego lo que hablamos.")
        }

        // Grupos (con contactos vivos): cuatro, con conversación.
        val grupos = listOf(
            "Familia" to vivos.take(4), "Trabajo" to vivos.drop(4).take(5),
            "Excursión del domingo" to vivos.drop(2).take(6), "Cumpleaños de Marta" to vivos.drop(6).take(4),
        ).map { (nombre, miembros) ->
            val gid = engine.createGroup(nombre, miembros.map { it.peerId })
            repeat(5) { k -> engine.sendGroupText(gid, "Mensaje $k del grupo $nombre: ¿quién se apunta?") }
            gid
        }

        // Canales propios con publicaciones.
        val canales = listOf("Avisos del barrio" to "Lo que pasa en la calle", "Recetas" to "Una al día", "Noticias" to "Resumen").map { (n, d) ->
            val cid = services.canales.crearCanal(n, d)
            repeat(5) { k -> services.canales.publicar(cid, "Publicación $k de $n. Texto de unas pocas líneas para que la vista previa tenga algo que enseñar.") }
            cid
        }

        // Pestañas personalizadas.
        val familia = services.pestanas.crear("Familia")
        val trabajo = services.pestanas.crear("Trabajo")
        val vecinos = services.pestanas.crear("Vecinos")
        for (v in vivos.take(6)) services.pestanas.setChatEnPestana(familia, v.peerId, true)
        services.pestanas.setChatEnPestana(familia, grupos[0], true)
        for (v in vivos.drop(4).take(8)) services.pestanas.setChatEnPestana(trabajo, v.peerId, true)
        services.pestanas.setChatEnPestana(trabajo, grupos[1], true)
        services.pestanas.setChatEnPestana(trabajo, canales[0], true)
        for (v in vivos.drop(8)) services.pestanas.setChatEnPestana(vecinos, v.peerId, true)

        // Fijados, archivados, silenciados.
        services.estadoChats.fijar(vivos[0].peerId, true)
        services.estadoChats.fijar(grupos[0], true)
        services.estadoChats.archivar(vivos[10].peerId, true)
        services.estadoChats.archivar(vivos[11].peerId, true)
        services.estadoChats.silenciar(grupos[2], true)

        // Mis notas: texto, agenda y adjuntos.
        val yo = engine.peerId
        repeat(25) { k -> engine.sendText(yo, "Nota $k: ${listOf("comprar pilas", "llamar al seguro", "idea para el huerto", "libro que me recomendó Ana", "contraseña del router (no, aquí no)")[k % 5]}") }
        val hoy = Calendar.getInstance()
        repeat(8) { k ->
            val c = hoy.clone() as Calendar
            c.add(Calendar.DAY_OF_MONTH, k % 3)
            val fecha = Fecha(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
            engine.guardarNotaConFecha("Cita $k: ${listOf("dentista", "reunión", "recoger paquete", "gimnasio")[k % 4]}", DatosEntrada(cuando = Momento(fecha, 9 * 60 + 30 * k)))
        }
        repeat(6) { k -> engine.sendAttachment(yo, "foto-nota-$k.jpg", jpeg(800, 600, k)) }
        repeat(2) { k -> engine.sendAttachment(yo, "escaneo-$k.pdf", pdf(3)) }
        engine.sendAttachment(yo, "lista.txt", "pan\nleche\nhuevos\n".toByteArray())
        // Fotos también en dos chats vivos, para que la lista tenga miniaturas.
        engine.sendAttachment(vivos[1].peerId, "foto-playa.jpg", jpeg(1200, 900, 77))
        engine.sendAttachment(vivos[2].peerId, "informe.pdf", pdf(2))

        Thread.sleep(3_000)
        vivos.forEach { it.cerrar() }
        services.close()
        android.util.Log.i("Siembra", "Perfil sembrado: ${nombres.size} contactos, ${grupos.size} grupos, ${canales.size} canales")
    }
}
