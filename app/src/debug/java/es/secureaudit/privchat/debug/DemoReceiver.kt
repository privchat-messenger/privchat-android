package es.secureaudit.privchat.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import es.secureaudit.privchat.R
import es.secureaudit.privchat.chat.AppServices
import es.secureaudit.privchat.chat.DemoScript
import es.secureaudit.privchat.chat.ScreenshotMode

/**
 * Puebla una conversacion de ejemplo (Bob) para las capturas de la web, en el
 * idioma que la app tenga puesto. **Solo existe en builds debug**: vive en
 * `src/debug`, asi que no viaja en el APK publicado.
 *
 * Se dispara desde adb:
 *
 * ```
 * adb shell am broadcast -a es.secureaudit.privchat.SEED_DEMO \
 *   -n es.secureaudit.privchat/es.secureaudit.privchat.debug.DemoReceiver
 * ```
 *
 * Las cadenas de la conversacion salen de `src/debug/res`, asi que se traducen
 * solas al cambiar el idioma de la app y nunca llegan a release.
 */
class DemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val services = AppServices.current()
        val engine = services?.engine
        if (engine == null) {
            Log.w("DemoReceiver", "No hay servicios: abre la app antes de sembrar")
            return
        }
        val script = DemoScript(
            contactName = context.getString(R.string.demo_contact),
            inMsg1 = context.getString(R.string.demo_in_1),
            outMsg1 = context.getString(R.string.demo_out_1),
            inMsg2 = context.getString(R.string.demo_in_2),
            attachName = context.getString(R.string.demo_attach),
            outMsg2 = context.getString(R.string.demo_out_2),
            outMsg3 = context.getString(R.string.demo_out_3),
            inviteFreeLabel = context.getString(R.string.demo_invite_free),
        )
        // Oculta los elementos solo-debug (boton «Crear peer de prueba») para
        // que las capturas se vean como la app publicada. Antes de sembrar: el
        // refresh() final del seeder recompone la lista ya con el flag puesto.
        ScreenshotMode.on = true

        // La siembra escribe en SQLCipher: fuera del hilo principal.
        // `--ez verified true` siembra a Bob ya verificado (para la captura de
        // la cabecera verificada, sin el aviso de «sin verificar»).
        val verified = intent.getBooleanExtra("verified", false)
        // `--ez extra true` siembra ademas un grupo y dos canales de ejemplo
        // (capturas de las guias de la 1.6/1.7). Opcional para que el
        // procedimiento original siga dando exactamente las mismas capturas.
        val extra = intent.getBooleanExtra("extra", false)
        // `--ez limpio true`: todo entregado (sin «sin confirmar» ni «en cola»), para
        // capturas sin bandas rojas.
        val limpio = intent.getBooleanExtra("limpio", false)
        // O107 (15-11): `--ei album N [--ez recibido true] [--ei desfase S]`
        // siembra en el chat de Bob N fotos seguidas (recibidas o enviadas),
        // desde «ahora + S» segundos y a 3 s una de otra: un álbum para las
        // capturas. Como la siembra del motor, escribe el adjunto cifrado y la
        // fila; las dos piezas son privadas del motor y se llegan por
        // reflexión, que aquí vale porque este receptor solo existe en debug.
        // §19 (16-11): `--es estado "…" --es portada oceano` pone a Bob la frase y
        // la portada como si las hubiera mandado él (para las capturas del perfil).
        // Capturas de la guía (18-11): `--ez miperfil true [--es miportada oceano]`
        // pone MI foto (capturas/perfil-perro.jpg), mi frase (demo_mi_estado) y
        // mi portada escribiendo los ajustes directamente: sin mandar nada a
        // nadie, para que no aparezca nada «en cola».
        if (intent.getBooleanExtra("miperfil", false)) {
            val pendiente = goAsync()
            Thread {
                try {
                    val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
                    fotoReal(context, "perfil-perro.jpg")?.let { original ->
                        val foto = es.secureaudit.privchat.Fotos.paraPerfil(es.secureaudit.privchat.Fotos.procesarParaEnvio(original).content)
                        storage.setSetting("perfil.mi_foto", android.util.Base64.encodeToString(foto, android.util.Base64.NO_WRAP))
                    }
                    storage.setSetting("perfil.mi_estado", context.getString(R.string.demo_mi_estado))
                    storage.setSetting("perfil.mi_portada", intent.getStringExtra("miportada") ?: "oceano")
                    storage.setSetting("perfil.mi_foto_version", System.currentTimeMillis().toString())
                    engine.refresh()
                    Log.i("DemoReceiver", "Mi perfil sembrado")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar mi perfil", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        // Capturas de la guía, segunda tanda (18-11): `--ez lote2 true` siembra el chat
        // de Bruno con dos pagos de Monero, dos mensajes con Clara y la agenda de Mis
        // notas. Hay que repetirlo tras cada arranque (el estado del monedero va en memoria).
        // Tercera tanda (18-11): `--ez grande true` pone en el chat de Clara un archivo
        // grande saliendo (barra a medias, «enviando…») y otro grande ya recibido.
        // «enviando…» dura 10 min desde la siembra (RetryPolicy.CALMA_SECONDS).
        if (intent.getBooleanExtra("grande", false)) {
            val pendiente = goAsync()
            Thread {
                try {
                    sembrarGrande(context, engine)
                    Log.i("DemoReceiver", "Archivos grandes sembrados")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar los archivos grandes", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        if (intent.getBooleanExtra("diario", false)) {
            val pendiente = goAsync()
            Thread {
                try {
                    sembrarDiario(context, engine)
                    Log.i("DemoReceiver", "Diario sembrado")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar el diario", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        if (intent.getBooleanExtra("lote2", false)) {
            val pendiente = goAsync()
            Thread {
                try {
                    sembrarLote2(context, engine, services)
                    Log.i("DemoReceiver", "Lote 2 sembrado (Bruno, Clara, agenda)")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar el lote 2", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        val estadoBob = intent.getStringExtra("estado")
        val portadaBob = intent.getStringExtra("portada")
        if (estadoBob != null || portadaBob != null) {
            val pendiente = goAsync()
            Thread {
                try {
                    val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
                    val bob = engine.state.value.contacts.firstOrNull { it.name == context.getString(R.string.demo_contact) }?.peerId
                        ?: error("Sin Bob: siembra antes la conversación de ejemplo")
                    storage.setContactEstadoPortada(bob, estadoBob, portadaBob)
                    engine.refresh()
                    Log.i("DemoReceiver", "Frase y portada de Bob sembradas")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar la frase y la portada", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        val album = intent.getIntExtra("album", 0)
        if (album > 0) {
            val recibido = intent.getBooleanExtra("recibido", false)
            val desfase = intent.getIntExtra("desfase", 0)
            val pendiente = goAsync()
            Thread {
                try {
                    sembrarAlbum(context, engine, album, recibido, desfase)
                    Log.i("DemoReceiver", "Album de $album fotos sembrado (recibido=$recibido)")
                } catch (e: Throwable) {
                    Log.e("DemoReceiver", "Fallo al sembrar el album", e)
                } finally {
                    pendiente.finish()
                }
            }.start()
            return
        }
        val pending = goAsync()
        Thread {
            try {
                // Volver a sembrar (otro idioma) chocaba con las dos invitaciones de demo:
                // deleteInvitation solo las marca borradas y el INSERT repetía la clave.
                // Aquí se quitan de verdad antes (solo esas dos, por su id fijo).
                runCatching {
                    val st = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
                    val crudo = st.javaClass.declaredMethods.first { it.name.startsWith("ejecutarCrudo") && it.parameterTypes.size == 2 }.apply { isAccessible = true }
                    crudo.invoke(st, "DELETE FROM invitations WHERE invite_id IN (?, ?)", arrayOf<Any?>("b0".repeat(16), "a1".repeat(16)))
                }.onFailure { Log.w("DemoReceiver", "No se pudieron quitar las invitaciones de demo", it) }
                val parque = fotoReal(context, "parque.jpg")?.let { es.secureaudit.privchat.Fotos.procesarParaEnvio(it).content }
                engine.seedDemoConversation(script, parque ?: fotoDemo(), verified, todoEntregado = limpio)
                if (parque != null) {
                    // Capturas de la guía (18-11): con la foto de verdad empujada por adb,
                    // «parque.jpg» (la respuesta a «¿Me pasas la foto de antes?») pasa a
                    // ser esa foto, y la foto de relleno de antes desaparece del chat.
                    val clase = engine.javaClass
                    val storage = clase.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
                    clase.getDeclaredMethod("writeAttachment", String::class.java, ByteArray::class.java).apply { isAccessible = true }
                        .invoke(engine, "demo-4", parque)
                    storage.deleteMessageRow("demo-foto")
                    engine.refresh()
                }
                if (extra) {
                    engine.seedDemoGrupo(
                        nombre = context.getString(R.string.demo_grupo_nombre),
                        miembro2 = context.getString(R.string.demo_contact2),
                        inMsg1 = context.getString(R.string.demo_grupo_in_1),
                        outMsg1 = context.getString(R.string.demo_grupo_out_1),
                        inMsg2 = context.getString(R.string.demo_grupo_in_2),
                    )
                    // seedDemo solo quita el canal propio con el MISMO nombre: al volver a
                    // sembrar en otro idioma quedaba el de antes («Avisos» junto a
                    // «Announcements»). En este aparato de capturas no hay más canales propios.
                    runCatching {
                        val st = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
                        for (c in st.listCanalesPropios()) st.borrarCanalPropio(c.canalId)
                    }.onFailure { Log.w("DemoReceiver", "No se pudieron quitar los canales de demo de antes", it) }
                    services.canales.seedDemo(
                        nombre = context.getString(R.string.demo_canal_nombre),
                        descripcion = context.getString(R.string.demo_canal_desc),
                        posts = listOf(
                            context.getString(R.string.demo_canal_p1),
                            context.getString(R.string.demo_canal_p2),
                            context.getString(R.string.demo_canal_p3),
                        ),
                        suscNombre = context.getString(R.string.demo_susc_nombre),
                        suscDesc = context.getString(R.string.demo_susc_desc),
                        suscPosts = listOf(
                            context.getString(R.string.demo_susc_p1),
                            context.getString(R.string.demo_susc_p2),
                            context.getString(R.string.demo_susc_p3),
                        ),
                    )
                }
                if (limpio) capturasSinFallos(context, engine, services, extra)
                Log.i("DemoReceiver", "Conversacion de ejemplo sembrada" + if (extra) " (con grupo y canales)" else "")
            } catch (e: Throwable) {
                Log.e("DemoReceiver", "Fallo al sembrar", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    /**
     * Una foto de ejemplo dibujada en memoria (un paisaje simple), para que la
     * conversacion de demo tenga una miniatura real en la captura. Vivia en el
     * motor; se vino aqui porque el motor ya no sabe de `android.graphics`
     * (es codigo del nucleo portable) y esta es la unica que lo necesitaba.
     */
    private fun fotoDemo(): ByteArray {
        val ancho = 900
        val alto = 1200
        val bmp = android.graphics.Bitmap.createBitmap(ancho, alto, android.graphics.Bitmap.Config.RGB_565)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        // Cielo con degradado.
        paint.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, alto.toFloat(),
            android.graphics.Color.rgb(122, 178, 214),
            android.graphics.Color.rgb(224, 236, 244),
            android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, ancho.toFloat(), alto.toFloat(), paint)
        paint.shader = null
        // Sol.
        paint.color = android.graphics.Color.rgb(255, 224, 138)
        canvas.drawCircle(660f, 320f, 120f, paint)
        // Montañas al fondo.
        paint.color = android.graphics.Color.rgb(150, 170, 180)
        canvas.drawPath(triangulo(0f, 780f, 520f, 980f), paint)
        // Montañas en primer plano.
        paint.color = android.graphics.Color.rgb(74, 120, 92)
        canvas.drawPath(triangulo(260f, 900f, 900f, 1200f), paint)
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun sembrarAlbum(context: Context, engine: es.secureaudit.privchat.chat.ChatEngine, n: Int, recibido: Boolean, desfase: Int) {
        val clase = engine.javaClass
        val storage = clase.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
        val escribir = clase.getDeclaredMethod("writeAttachment", String::class.java, ByteArray::class.java).apply { isAccessible = true }
        val bob = engine.state.value.contacts.firstOrNull { it.name == context.getString(R.string.demo_contact) }?.peerId
            ?: error("Sin Bob: siembra antes la conversación de ejemplo")
        val ahora = System.currentTimeMillis() / 1000.0
        val lejos = ahora + 3650.0 * 24 * 3600
        repeat(n) { i ->
            val id = "album-$desfase-$i"
            val real = ALBUM.getOrNull(Math.floorMod(i + desfase / 60, ALBUM.size))?.let { fotoReal(context, it) }
                ?.let { es.secureaudit.privchat.Fotos.procesarParaEnvio(it).content }
            escribir.invoke(engine, id, real ?: fotoAlbum(i + desfase / 60))
            storage.enqueueMessage(
                msgId = id, peerId = bob, direction = if (recibido) "incoming" else "outgoing",
                ciphertextBlob = ByteArray(0), bucketSize = "b1k", body = "foto-album-$i.jpg", msgType = "attachment",
            )
            storage.markAcked(id)
            storage.debugSeedTimes(id, ahora + desfase + i * 3, lejos)
        }
        engine.refresh()
    }

    /**
     * Capturas de la guía (18-11), con `--ez limpio true`: que nada salga en estado
     * de fallo. Solo toca la base y el estado en memoria de este aparato de pruebas:
     *
     * - Bob y Clara llevan una sesión **de pega** (ilegible: el motor la descarta al
     *   usarla, ChatEngine.session) para que la cabecera del grupo diga sus miembros
     *   y no «Conectado con 0 de 2»;
     * - mi mensaje del grupo cuenta como entregado a los dos (no «en cola»);
     * - los canales suscritos de demo no se marcan «no responde» (su onion no existe).
     */
    private fun capturasSinFallos(context: Context, engine: es.secureaudit.privchat.chat.ChatEngine, services: es.secureaudit.privchat.chat.PrivChatServices, extra: Boolean) {
        val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
        val contactos = storage.listContacts()
        for (nombre in listOf(context.getString(R.string.demo_contact), context.getString(R.string.demo_contact2))) {
            contactos.firstOrNull { it.displayName == nombre }?.let { storage.saveRatchetState(it.peerId, "{}") }
        }
        if (extra) {
            repeat(2) { storage.confirmarCopiaGrupo("demo-g2-copia-$it", "demo-g2") }
            val campo = services.canales.javaClass.getDeclaredField("inalcanzables").apply { isAccessible = true }
            campo.set(services.canales, java.util.Collections.newSetFromMap(object : java.util.AbstractMap<String, Boolean>() {
                override val entries: MutableSet<MutableMap.MutableEntry<String, Boolean>> get() = java.util.HashSet()
                override fun put(key: String, value: Boolean): Boolean? = null
            }))
            services.canales.refresh()
        }
        engine.refresh()
    }

    /**
     * Una foto de verdad (CC0) para las capturas de la guía, si se empujó por adb a
     * `/sdcard/Android/data/es.secureaudit.privchat/files/capturas/<nombre>`
     * (`getExternalFilesDir`, sin permisos); null si no está, y entonces se dibuja.
     */
    private fun fotoReal(context: Context, nombre: String): ByteArray? =
        context.getExternalFilesDir("capturas")?.let { java.io.File(it, nombre) }?.takeIf { it.isFile }?.readBytes()

    /**
     * El diario de Mis notas, para la captura de la guía (24-12): tres notas
     * de hoy, el ánimo de hoy y de los últimos meses, y notas sueltas en días
     * pasados para que el año y la actividad tengan color. Todo en la base de
     * este aparato; se puede repetir (quita lo sembrado antes).
     */
    private fun sembrarDiario(context: Context, engine: es.secureaudit.privchat.chat.ChatEngine) {
        val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
        val yo = engine.peerId
        val ahora = System.currentTimeMillis() / 1000.0
        val lejos = ahora + 3650.0 * 24 * 3600
        fun nota(id: String, texto: String, cuando: Double) {
            storage.deleteMessageRow(id)
            storage.enqueueMessage(
                msgId = id, peerId = yo, direction = "outgoing", ciphertextBlob = ByteArray(0),
                bucketSize = "TEXT", body = texto, msgType = "text", initialState = "acked",
            )
            storage.debugSeedTimes(id, cuando, lejos)
        }
        fun fecha(c: java.util.Calendar) =
            es.secureaudit.privchat.agenda.Fecha(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        engine.diario.setAjustes(engine.diario.ajustes().copy(animo = true, recuerdos = true))
        val hoy = java.util.Calendar.getInstance()
        fun aLas(c: java.util.Calendar, h: Int, m: Int): Double {
            val x = c.clone() as java.util.Calendar
            x.set(java.util.Calendar.HOUR_OF_DAY, h); x.set(java.util.Calendar.MINUTE, m); x.set(java.util.Calendar.SECOND, 0)
            return minOf(x.timeInMillis / 1000.0, ahora - 30)
        }
        nota("demo-d-hoy1", context.getString(R.string.demo_diario_1), ahora - 3 * 3600 - 420)
        nota("demo-d-hoy2", context.getString(R.string.demo_diario_2), ahora - 95 * 60)
        nota("demo-d-hoy3", context.getString(R.string.demo_diario_3), ahora - 12 * 60)
        engine.diario.setAnimo(fecha(hoy), 4)
        // Días pasados: un dibujo fijo (no al azar), para que la captura salga igual cada vez.
        val pasados = listOf(R.string.demo_diario_p1, R.string.demo_diario_p2, R.string.demo_diario_p3, R.string.demo_diario_p4)
        for (d in 1..330) {
            val c = hoy.clone() as java.util.Calendar
            c.add(java.util.Calendar.DAY_OF_MONTH, -d)
            val semilla = (d * 7919 + 13) % 17
            val cuantas = when {
                semilla < 5 -> 0
                semilla < 11 -> 1
                semilla < 15 -> 2
                else -> 4
            }
            for (k in 0 until 4) storage.deleteMessageRow("demo-d-$d-$k")
            for (k in 0 until cuantas) nota("demo-d-$d-$k", context.getString(pasados[(d + k) % pasados.size]), aLas(c, 9 + 3 * k, (d * 7) % 60))
            engine.diario.setAnimo(fecha(c), if (cuantas == 0) 0 else 2 + (d * 31 + 5) % 4)
        }
        // El mismo día de hace un año, para «tal día como hoy».
        val haceUnAnio = hoy.clone() as java.util.Calendar
        haceUnAnio.add(java.util.Calendar.YEAR, -1)
        nota("demo-d-anio", context.getString(R.string.demo_diario_anio), aLas(haceUnAnio, 17, 30))
        engine.refresh()
    }

    /**
     * Segunda tanda de capturas (18-11), todo solo en la base de este aparato:
     *
     * - Bruno, verificado y con sesión de pega, con un pago enviado de 0,01 XMR
     *   («Confirmado») y otro recibido de 0,005 XMR (7 de 10), y su último texto
     *   anunciando el monedero; el monedero propio se da por creado y encendido
     *   en memoria (no hay monedero de verdad), para que salga «Enviar Monero»;
     * - dos mensajes con Clara, para la captura de la voz distorsionada;
     * - la agenda de Mis notas: lo atrasado, lo de hoy, lo de mañana y la semana.
     */
    private fun sembrarLote2(context: Context, engine: es.secureaudit.privchat.chat.ChatEngine, services: es.secureaudit.privchat.chat.PrivChatServices) {
        val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
        val ahora = System.currentTimeMillis() / 1000.0
        val lejos = ahora + 3650.0 * 24 * 3600
        fun fila(id: String, peer: String, dir: String, cuerpo: String, tipo: String, cuando: Double) {
            storage.deleteMessageRow(id)
            storage.enqueueMessage(
                msgId = id, peerId = peer, direction = dir, ciphertextBlob = ByteArray(0),
                bucketSize = "b1k", body = cuerpo, msgType = tipo,
            )
            storage.markAcked(id)
            storage.debugSeedTimes(id, cuando, lejos)
        }

        // Bruno y sus pagos.
        val idBruno = es.secureaudit.p2pmsg.crypto.PublicIdentity(ByteArray(32) { 0x0D }, ByteArray(es.secureaudit.p2pmsg.crypto.MlDsa.PUBLIC_KEY_BYTES) { 0x2D }, ByteArray(32) { 0x1D })
        val bruno = idBruno.peerId
        storage.deleteContact(bruno)
        storage.upsertContact(bruno, context.getString(R.string.demo_contact3), null, idBruno, verified = true)
        storage.saveRatchetState(bruno, "{}")
        val base = ahora - 20 * 60
        val txEnviado = ByteArray(32) { (0xA0 + it).toByte() }
        val txRecibido = ByteArray(32) { (0x50 + it * 3).toByte() }
        fun pago(id: Int, importe: Long, txid: ByteArray) = es.secureaudit.p2pmsg.protocol.PagoPayload.hex(
            es.secureaudit.p2pmsg.protocol.PagoPayload.encode(
                es.secureaudit.p2pmsg.protocol.PagoPayload.Enviado(ByteArray(16) { id.toByte() }, importe, txid, listOf(ByteArray(32) { (id * 7).toByte() })),
            ),
        )
        fila("demo-b1", bruno, "incoming", context.getString(R.string.demo_bruno_in_1), "text", base)
        fila("demo-b2", bruno, "outgoing", pago(1, 10_000_000_000L, txEnviado), "pago", base + 120)
        fila("demo-b3", bruno, "incoming", context.getString(R.string.demo_bruno_in_2), "text", base + 300)
        fila("demo-b4", bruno, "incoming", pago(2, 5_000_000_000L, txRecibido), "pago", base + 330)
        storage.setSoportaMonero(bruno, true)
        val hex = es.secureaudit.p2pmsg.protocol.PagoPayload::hex
        val estados = mapOf(
            hex(txEnviado) to es.secureaudit.p2pmsg.monero.ServicioMonedero.EstadoPago(entra = false, pendiente = false, fallida = false, confirmaciones = 15),
            hex(txRecibido) to es.secureaudit.p2pmsg.monero.ServicioMonedero.EstadoPago(entra = true, pendiente = false, fallida = false, confirmaciones = 7),
        )
        val monedero = services.monedero
        storage.setSetting("monero.estados_pago", estados.entries.joinToString(";") { (t, v) -> "$t,${if (v.entra) 'E' else 'S'},0,0,${v.confirmaciones}" })
        @Suppress("UNCHECKED_CAST")
        (monedero.javaClass.getDeclaredField("_estados").apply { isAccessible = true }.get(monedero) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, es.secureaudit.p2pmsg.monero.ServicioMonedero.EstadoPago>>).value = estados
        @Suppress("UNCHECKED_CAST")
        (monedero.javaClass.getDeclaredField("_vista").apply { isAccessible = true }.get(monedero) as kotlinx.coroutines.flow.MutableStateFlow<es.secureaudit.p2pmsg.monero.ServicioMonedero.Vista>).value =
            es.secureaudit.p2pmsg.monero.ServicioMonedero.Vista(encendido = true, existe = true)

        // Clara: dos mensajes, para que la voz distorsionada tenga chat detrás.
        engine.state.value.contacts.firstOrNull { it.name == context.getString(R.string.demo_contact2) }?.peerId?.let { clara ->
            fila("demo-c1", clara, "incoming", context.getString(R.string.demo_clara_in_1), "text", ahora - 8 * 60)
            fila("demo-c2", clara, "outgoing", context.getString(R.string.demo_clara_out_1), "text", ahora - 7 * 60)
        }

        // La agenda de Mis notas: se quita la de antes y se pone la de demo.
        val yo = engine.peerId
        for (f in storage.agendaDe(yo)) {
            storage.borrarAgenda(f.msgId)
            storage.deleteMessageRow(f.msgId)
        }
        val hoy = java.util.Calendar.getInstance()
        fun dia(mas: Int): es.secureaudit.privchat.agenda.Fecha {
            val c = hoy.clone() as java.util.Calendar
            c.add(java.util.Calendar.DAY_OF_MONTH, mas)
            return es.secureaudit.privchat.agenda.Fecha(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
        val tarea = es.secureaudit.privchat.agenda.Entrada.Tipo.TAREA
        val cita = es.secureaudit.privchat.agenda.Entrada.Tipo.CITA
        fun nota(texto: Int, tipo: es.secureaudit.privchat.agenda.Entrada.Tipo, mas: Int, minutos: Int, diaria: Boolean = false) {
            engine.guardarNotaConFecha(
                context.getString(texto),
                es.secureaudit.privchat.agenda.DatosEntrada(
                    tipo = tipo,
                    cuando = es.secureaudit.privchat.agenda.Momento(dia(mas), minutos),
                    regla = if (diaria) es.secureaudit.privchat.agenda.Regla(es.secureaudit.privchat.agenda.Regla.Frecuencia.DIARIA) else null,
                ),
            )
        }
        nota(R.string.demo_agenda_pastilla, tarea, 0, 21 * 60 + 30, diaria = true)
        nota(R.string.demo_agenda_dentista, cita, 0, 18 * 60)
        nota(R.string.demo_agenda_informe, tarea, 2, 12 * 60)
        nota(R.string.demo_agenda_cena, cita, 3, 21 * 60)
        engine.refresh()
    }

    /**
     * Archivos de cualquier tamaño (tercera tanda, 18-11), en el chat de Clara:
     *
     * - un .zip de 62 GiB que sale, rozando el tope de 64 GiB: fila del adjunto «pending» de hace un minuto
     *   («enviando…»), su transferencia con la ventana llena (16 en vuelo, así el
     *   motor no intenta leer un documento que no existe) y las filas de los
     *   fragmentos ya salidos y confirmados, que es de donde la burbuja saca la barra;
     * - un archivo de 40 GiB ya recibido entero (transferencia «hecha»).
     *
     * Solo filas en la base de este aparato; no sale nada por la red.
     */
    private fun sembrarGrande(context: Context, engine: es.secureaudit.privchat.chat.ChatEngine) {
        val storage = engine.javaClass.getDeclaredField("storage").apply { isAccessible = true }.get(engine) as es.secureaudit.p2pmsg.storage.SecureStorage
        val crudo = storage.javaClass.declaredMethods.first { it.name.startsWith("ejecutarCrudo") && it.parameterTypes.size == 2 }.apply { isAccessible = true }
        val clara = engine.state.value.contacts.firstOrNull { it.name == context.getString(R.string.demo_contact2) }?.peerId
            ?: error("Sin Clara: siembra antes con --ez extra true")
        val ahora = System.currentTimeMillis() / 1000.0
        val lejos = ahora + 3650.0 * 24 * 3600
        val trozo = 1024 * 1024
        val idZip = "e1".repeat(16)
        val idMapas = "e2".repeat(16)

        // Lo de antes fuera: los dos mensajes de Clara del lote 2, y estos si ya estaban.
        for (id in listOf("demo-c1", "demo-c2", "demo-g-1", "demo-g-2", idZip, idMapas)) storage.deleteMessageRow(id)
        crudo.invoke(storage, "DELETE FROM messages WHERE id LIKE ?", arrayOf<Any?>("$idZip-%"))
        crudo.invoke(storage, "DELETE FROM transferencias WHERE id IN (?, ?)", arrayOf<Any?>(idZip, idMapas))

        fun fila(id: String, dir: String, cuerpo: String, tipo: String, cuando: Double, estado: String = "acked") {
            storage.enqueueMessage(msgId = id, peerId = clara, direction = dir, ciphertextBlob = ByteArray(0), bucketSize = "b1k", body = cuerpo, msgType = tipo)
            if (estado == "acked") storage.markAcked(id) else storage.markState(id, estado)
            storage.debugSeedTimes(id, cuando, lejos)
        }
        fila("demo-g-1", "incoming", context.getString(R.string.demo_grande_in_1), "text", ahora - 4 * 60)

        // El .zip que sale: 62 GiB (63 488 partes de 1 MiB; el tope es MAX_FRAGMENTOS = 65 535).
        val bytesZip = 63488L * trozo
        val totalZip = ((bytesZip + trozo - 1) / trozo).toInt()
        val confirmados = 33012
        val siguiente = confirmados + es.secureaudit.privchat.chat.VENTANA_FRAGMENTOS
        storage.crearTransferencia(
            id = idZip, peerId = clara, direccion = "outgoing", origen = null, nombre = context.getString(R.string.demo_grande_zip),
            pie = null, ttl = null, totalBytes = bytesZip, totalFrag = totalZip, trozo = trozo, cabeceraBytes = 0, colaBytes = 0, copiaLocal = false,
        )
        crudo.invoke(storage, "UPDATE transferencias SET siguiente = ?, confirmados = ?, ultimo_ok = ? WHERE id = ?", arrayOf<Any?>(siguiente, confirmados, ahora - 5, idZip))
        fila(idZip, "outgoing", context.getString(R.string.demo_grande_zip), "attachment", ahora - 60, estado = "pending")
        // Las filas de las partes, de una sola vez (decenas de miles: una a una tardaba
        // minutos). Las confirmadas «acked» y las 16 en vuelo «sent_unconfirmed»; el
        // reintento aparcado lejos, como el resto de la siembra.
        crudo.invoke(
            storage,
            """WITH RECURSIVE n(i) AS (SELECT 0 UNION ALL SELECT i + 1 FROM n WHERE i + 1 < ?)
               INSERT OR IGNORE INTO messages
               (id, peer_id, direction, ciphertext_blob, msg_type, bucket_size, fragment_index, total_fragments,
                state, attempt_count, next_retry_at, created_at, read)
               SELECT ? || '-' || i, ?, 'outgoing', X'', 'fragment', 'b1m', i, ?,
                      CASE WHEN i < ? THEN 'acked' ELSE 'sent_unconfirmed' END, 0, ?, ?, 1 FROM n""",
            arrayOf<Any?>(siguiente, idZip, clara, totalZip, confirmados, lejos, ahora - 60),
        )

        // El que llegó entero: 40 GiB, transferencia hecha.
        fila("demo-g-2", "incoming", context.getString(R.string.demo_grande_in_2), "text", ahora - 40)
        val bytesMapas = 40960L * trozo
        storage.crearTransferencia(
            id = idMapas, peerId = clara, direccion = "incoming", origen = null, nombre = context.getString(R.string.demo_grande_mapas),
            pie = null, ttl = null, totalBytes = bytesMapas, totalFrag = ((bytesMapas + trozo - 1) / trozo).toInt(), trozo = trozo, cabeceraBytes = 0, colaBytes = 0, copiaLocal = false,
        )
        storage.setEstadoTransferencia(idMapas, "hecha")
        fila(idMapas, "incoming", context.getString(R.string.demo_grande_mapas), "attachment", ahora - 30)
        engine.refresh()
    }

    private companion object {
        val ALBUM = listOf("album-1-lago.jpg", "album-2-atardecer.jpg", "album-3-puente.jpg")
    }

    /** Una foto de álbum (O107): degradado y sol, distinta para cada [i]. */
    private fun fotoAlbum(i: Int): ByteArray {
        val ancho = if (i % 2 == 0) 1200 else 900
        val alto = if (i % 2 == 0) 900 else 1200
        val bmp = android.graphics.Bitmap.createBitmap(ancho, alto, android.graphics.Bitmap.Config.RGB_565)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val tonos = intArrayOf(20, 200, 120, 300, 40, 260, 160, 340)
        val arriba = android.graphics.Color.HSVToColor(floatArrayOf(tonos[i % tonos.size].toFloat(), 0.45f, 0.95f))
        val abajo = android.graphics.Color.HSVToColor(floatArrayOf((tonos[i % tonos.size] + 40f) % 360f, 0.6f, 0.55f))
        paint.shader = android.graphics.LinearGradient(0f, 0f, 0f, alto.toFloat(), arriba, abajo, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, ancho.toFloat(), alto.toFloat(), paint)
        paint.shader = null
        paint.color = android.graphics.Color.rgb(255, 224, 138)
        canvas.drawCircle(ancho * 0.7f, alto * 0.28f, ancho * 0.1f, paint)
        paint.color = android.graphics.Color.rgb(60, 110, 85)
        canvas.drawPath(triangulo(0f, alto * 0.55f, ancho * 0.9f, alto.toFloat()), paint)
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** Un triangulo que arranca en (izqX, cima) y llena hasta la base [alto]. */
    private fun triangulo(izqX: Float, cima: Float, derX: Float, alto: Float): android.graphics.Path =
        android.graphics.Path().apply {
            moveTo(izqX, alto)
            lineTo((izqX + derX) / 2, cima)
            lineTo(derX, alto)
            close()
        }
}
