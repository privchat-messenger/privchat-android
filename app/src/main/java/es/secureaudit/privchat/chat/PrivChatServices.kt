package es.secureaudit.privchat.chat

import es.secureaudit.privchat.BuildConfig
import android.content.Context
import es.secureaudit.privchat.service.Notificaciones
import android.content.pm.ApplicationInfo
import es.secureaudit.privchat.Attachments
import es.secureaudit.p2pmsg.storage.ContentVault
import android.util.Log
import es.secureaudit.p2pmsg.storage.DatabaseKey
import es.secureaudit.p2pmsg.storage.IdentityStore
import es.secureaudit.p2pmsg.storage.IdentidadDeVersionAnterior
import es.secureaudit.privchat.R
import es.secureaudit.p2pmsg.storage.KeystoreVault
import es.secureaudit.p2pmsg.storage.PrekeyStore
import es.secureaudit.p2pmsg.storage.SecureStorage
import es.secureaudit.p2pmsg.storage.SecureDelete
import es.secureaudit.p2pmsg.storage.BaseIlegibleException
import es.secureaudit.p2pmsg.storage.CambioDePin
import es.secureaudit.p2pmsg.storage.ClaveBaseDerivada
import es.secureaudit.p2pmsg.storage.OperacionDeClaves
import es.secureaudit.p2pmsg.transport.LoopbackNetwork
import es.secureaudit.p2pmsg.transport.LoopbackTransport
import es.secureaudit.p2pmsg.transport.RoutingTransport
import es.secureaudit.p2pmsg.transport.TransporteCerca
import es.secureaudit.privchat.cerca.EnPersona
import es.secureaudit.p2pmsg.transport.TorStatus
import es.secureaudit.p2pmsg.transport.Moat
import es.secureaudit.p2pmsg.transport.TorTransport
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import es.secureaudit.privchat.service.RecepcionBloqueada

/**
 * Montaje de la app: identidad persistida + prekeys persistidas + base
 * cifrada + transporte, en ese orden.
 *
 * Todo lo que crea aquí es de larga vida y se comparte durante toda la
 * ejecución. Construirlo bloquea (Keystore, disco, SQLCipher): llamar desde
 * un dispatcher de IO. Se construye una sola vez por proceso a través de
 * [AppServices].
 */
class PrivChatServices private constructor(
    val engine: ChatEngine,
    val identityWasJustCreated: Boolean,
    private val tor: TorTransport,
    /** «En persona» (docs/diseno-sin-internet.md): el transporte cercano, debajo del mismo sobre. */
    val cerca: TransporteCerca,
    /** La malla LoRa (docs/diseno-meshtastic.md): el último recurso, detrás de Tor. */
    private val transporteMalla: es.secureaudit.privchat.malla.TransporteMalla,
    private val storage: SecureStorage,
    /** Las prekeys del motor: el cambio de PIN las para y les da la clave nueva (fallo 124). */
    private val prekeys: PrekeyStore,
    private var keys: DatabaseKey.Keys,
    private val context: Context,
    /** Lo que hizo la migracion a 2.0 en ESTE arranque, o null si no la hubo. */
    val migradoA2: Migracion2.Resultado? = null,
) {

    /**
     * Hay una identidad de 1.x y el usuario aun no ha confirmado la pantalla
     * de la 2.0: nada arranca (docs/diseno-firmas-postcuanticas.md §7.1).
     */
    class MigracionPendienteException : Exception("Identidad de PrivChat 1.x a la espera de que el usuario confirme la migracion")

    /**
     * Cuando se migro a 2.0 (epoch s), despedidas enviadas y canales recreados;
     * null si esta base nacio en 2.0, **o si la base ya esta cerrada** (fallo
     * 110: la interfaz puede preguntar mientras «empezar de cero» cierra todo;
     * un resumen que no se ensena vale mas que un cierre de la app).
     */
    fun migracion2Resumen(): Triple<Long, Int, Int>? = runCatching {
        val fecha = Migracion2.fecha(storage) ?: return null
        Triple(fecha, Migracion2.despedidas(storage), Migracion2.canalesRecreados(storage))
    }.getOrNull()

    /**
     * Los canales viven aparte del motor de mensajeria a proposito: no tocan
     * sesiones, sobres ni cola. Este gestor publica los propios (sirviendo
     * desde su servicio onion separado) y sondea los suscritos.
     */
    /** El modo «En persona» visto desde la interfaz: encender con quién y hasta cuándo. */
    val enPersona: EnPersona by lazy { EnPersona(context, engine, cerca) }

    /** La malla LoRa vista desde la interfaz: el interruptor, el nodo por Bluetooth y lo que se le propone (§7, §8). */
    val malla: es.secureaudit.privchat.malla.Malla by lazy {
        es.secureaudit.privchat.malla.Malla(context, engine, storage, transporteMalla).also { it.arrancar() }
    }

    /**
     * Mi Buzón (docs/diseno-buzon.md): darle las claves del día y lo
     * pendiente, y recoger lo que me dejaron. Y, como cualquiera, abrir como
     * un paquete lo que me entregue el Buzón de un contacto.
     */
    val buzon: es.secureaudit.privchat.buzon.ClienteBuzon by lazy {
        es.secureaudit.privchat.buzon.Buzon.depositante(engine, cerca)
        es.secureaudit.privchat.buzon.ClienteBuzon(storage, engine, cerca).also {
            // 2.21.0: el aviso de lo que el Buzón descartó, en el idioma del teléfono.
            it.textoDescartados = { n, m -> context.getString(R.string.buzon_descartados, n, m) }
            // Fase 4 de la malla: fuera de casa y sin internet, el Buzón por radio.
            it.porRadio = { transporteMalla.encendido && transporteMalla.nodoPuedeEmitir }
            it.torEnLinea = { tor.status.value is es.secureaudit.p2pmsg.transport.TorStatus.Online }
            it.arrancar()
        }
    }

    val canales: Canales = Canales(
        dirCanales = java.io.File(context.filesDir, "canales"),
        storage = storage,
        tor = tor,
        contentKey = keys.contentKey,
    ).also { gestor ->
        tor.manejadorCanales = gestor::servir
        gestor.refresh()
    }

    // ---------------- Llamadas (docs/diseno-videollamadas.md §15) ----------------

    /**
     * Las llamadas 1:1: señalización por el motor, transporte por arti, micro y
     * altavoz de Android ([es.secureaudit.privchat.MediosLlamadaAndroid]). La
     * distorsión es la del contacto (§15.6).
     */
    /** Una sola cosa con micro o altavoz a la vez: una llamada 1:1 o una sala (docs/diseno-llamadas-grupo-y-directos.md §6.6). */
    private val turnoDeVoz = es.secureaudit.privchat.llamada.TurnoDeVoz()

    val llamadas: es.secureaudit.privchat.llamada.GestorLlamadas =
        es.secureaudit.privchat.llamada.GestorLlamadas(
            senal = es.secureaudit.privchat.llamada.SenalizacionMotor(engine),
            transporte = tor,
            medios = { es.secureaudit.privchat.MediosLlamadaAndroid(context) },
            distorsionDe = { peer -> runCatching { storage.listContacts().firstOrNull { it.peerId == peer }?.vozDistorsionada == true }.getOrDefault(false) },
            aceptoLlamadas = { peer -> engine.aceptoLlamadasDe(peer) },
            // Videollamadas (§15.7): CameraX y H.264 por hardware.
            mediosVideo = { es.secureaudit.privchat.MediosVideoAndroid(context) },
            videoDisponible = { true },
            turno = turnoDeVoz,
        ).also { g ->
            engine.alLlamada = g::alRecibir
            engine.anunciaLlamadas = Preferences.recibirLlamadas(context)
            // Se reintenta en el siguiente arranque si la base no se puede tocar ahora.
            runCatching { engine.migrarLlamadasPorChat(Preferences.recibirLlamadasAntes(context)) }
            // Aviso de entrante y servicio con micrófono (§15.5).
            g.alCambiarSistema = { e -> es.secureaudit.privchat.service.AvisoLlamada.alCambiar(context, e) }
            // El ajuste se cambia desde Ajustes, que no conoce los servicios.
            Preferences.vigilarRecibirLlamadas(context) { si -> engine.ponerLlamadasGeneral(si) }
        }

    /**
     * Las llamadas de grupo (docs/diseno-llamadas-grupo-y-directos.md §5): una
     * sala en malla, con el micro y el altavoz de las llamadas 1:1 (el sistema
     * cancela el eco, así que se entra con el micro abierto) y su mismo turno.
     * El servicio en primer plano de tipo micrófono es el de las llamadas.
     */
    val salas: es.secureaudit.privchat.llamada.GestorSala =
        es.secureaudit.privchat.llamada.GestorSala(
            senal = es.secureaudit.privchat.llamada.SenalizacionSalaMotor(engine),
            transporte = tor,
            medios = { es.secureaudit.privchat.MediosLlamadaAndroid(context) },
            turno = turnoDeVoz,
            // El vídeo de una sala (§7): la cámara de las videollamadas 1:1 y un descodificador por persona.
            mediosVideo = { es.secureaudit.privchat.MediosVideoSalaAndroid(context) },
            videoDisponible = { true },
        ).also { g ->
            engine.alSala = g::alRecibir
            engine.salaConGente = g::conGente
            g.alCambiarSistema = { e -> es.secureaudit.privchat.service.AvisoLlamada.alCambiarSala(context, e) }
            // El timbre (§6.2) se engancha aquí y no en la pantalla: tiene que sonar aunque la app no esté delante.
            g.alTimbre = { gid, idSala, de, conVideo -> es.secureaudit.privchat.ui.VistaSala.suena(context, gid, idSala, de, conVideo) }
        }

    /**
     * El directo de canal por segmentos (docs/diseno-llamadas-grupo-y-directos.md
     * §9): el micro y el altavoz de las llamadas y su mismo turno. Mientras se
     * emite, el servicio pasa a tipo micrófono, como en una llamada. Lo
     * guardado vive en `files/directos/`, aparte de `canales/`: no lleva la
     * capa del PIN, no entra en la copia ni en la mudanza, y el borrado y el
     * PIN de pánico lo barren ([DIRECTORIES]).
     */
    val directosCanal: es.secureaudit.privchat.chat.DirectosCanal =
        es.secureaudit.privchat.chat.DirectosCanal(
            canales = canales,
            dir = java.io.File(context.filesDir, DIRECTOS_DIR),
            tor = tor,
            medios = { es.secureaudit.privchat.MediosLlamadaAndroid(context) },
            turno = turnoDeVoz,
            // El vídeo del directo (§9.9): la cámara de las videollamadas y una pantalla, las de las salas.
            mediosVideo = { es.secureaudit.privchat.MediosVideoSalaAndroid(context, maxPantallas = 1) },
            // Los subtítulos de lo que miro (F4 de la traducción): con el mismo servicio de las notas de voz, sin guardar nada.
            motorSubtitulos = { es.secureaudit.p2pmsg.traduccion.MotorSubtitulosDeServicio(traduccion) },
        ).also { d ->
            canales.directos = d
            d.alCambiarSistema = { e -> es.secureaudit.privchat.service.AvisoLlamada.alCambiarDirectoCanal(e) }
        }

    /** Enciende o apaga todas las llamadas de este aparato; los contactos activados lo saben al momento. */
    fun recibirLlamadas(si: Boolean) {
        Preferences.setRecibirLlamadas(context, si)
        engine.ponerLlamadasGeneral(si)
    }

    /** Pestañas de la lista principal (docs/diseno-pestanas.md). */
    val pestanas: Pestanas = Pestanas(storage).also { it.refresh() }

    /** Silenciar, fijar, archivar y el borrador de cada chat. Todo local. */
    val estadoChats: EstadoChats = EstadoChats(storage).also { e ->
        e.refresh()
        // El motor borra el borrador al vaciar o borrar un chat (2.22.1): la
        // copia en memoria se entera.
        engine.onEstadoChatCambia = { runCatching { e.refresh() } }
    }

    /** true si el almacén local pide PIN para abrirse. */
    fun pinEnabled(): Boolean = clavesDe(context).pinEnabled()

    // ---------------- Copia de seguridad periodica (docs/diseno-copia-periodica.md) ----------------

    /** La base, para quien copia filas en ella (el modo «completar»). */
    val almacen: SecureStorage get() = storage

    /** Hace, rota, prueba y tritura copias; la carpeta y los topes en `settings`. */
    val copia: es.secureaudit.privchat.copia.GestorCopia by lazy {
        es.secureaudit.privchat.copia.GestorCopia(
            storage,
            CopiaApp.Fuentes(context, storage, { keys }, engine.peerId) { testPeer?.engine?.peerId },
            cache = java.io.File(context.cacheDir, "copia"),
            peerDePrueba = testPeer?.engine?.peerId,
        )
    }

    /** La carpeta elegida, o null si no hay (o se olvido). */
    fun destinoCopia(): CopiaApp.DestinoSaf? = copia.ajustes.carpeta?.let { CopiaApp.destino(context, it) }

    /**
     * El tick de la copia (§4.2): con el almacen abierto —que es la unica
     * condicion—, si toca y algo cambio, se escribe; con la carpeta ausente
     * se salta sin error; y a los 7 dias sin copia, un recordatorio. Con la
     * bateria baja no se escribe (se espera al siguiente tick). Bloquea:
     * desde el hilo del servicio o del worker, nunca desde la interfaz.
     */
    fun copiaSiToca(forzar: Boolean = false): es.secureaudit.privchat.copia.ResultadoCopia? {
        val gestor = copia
        if (!gestor.ajustes.configurada) return null
        if (gestor.recordatorioToca()) {
            es.secureaudit.privchat.service.Notificaciones.avisarCopia(context, gestor.diasSinCopia())
            gestor.ajustes.recordatorioEn = System.currentTimeMillis() / 1000
        }
        if (!forzar && !gestor.toca()) return null
        if (!forzar && Bateria.baja(context)) return null
        val destino = destinoCopia() ?: return null
        // Una operacion de claves mas (fallo 124, regla §4.1): con un cambio de
        // PIN a medias no se copia nada (la copia llevaria claves a medias);
        // se espera al siguiente tick.
        return try {
            OperacionDeClaves.ejecutar(OperacionDeClaves.Tipo.COPIA) { _ -> gestor.hacer(destino, forzar = forzar) }
        } catch (e: OperacionDeClaves.OperacionEnCurso) {
            Log.i("PrivChatServices", "Copia aplazada: ${e.tipo} en marcha")
            null
        }
    }

    /**
     * Restaurado de una copia (§2.5): la parte de los canales propios, que el
     * motor no conoce. Una sola vez, al primer arranque tras colocar la copia.
     */
    private fun cortarCanalesSiRestaurado() {
        val fase = es.secureaudit.privchat.chat.Restauracion.fase(storage) ?: return
        if (fase == es.secureaudit.privchat.chat.Restauracion.FASE_COLOCADA) return
        if (storage.getSetting(es.secureaudit.privchat.chat.Restauracion.CANALES) != null) return
        val fecha = storage.getSetting(es.secureaudit.privchat.chat.Restauracion.FECHA)?.toLongOrNull() ?: 0L
        val texto = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(fecha * 1000))
        val n = runCatching { canales.cortarTrasRestaurar(context.getString(R.string.copia_aviso_canal, texto)) }
            .onFailure { Log.w("PrivChatServices", "Corte de canales tras restaurar fallido", it) }
            .getOrDefault(0)
        storage.setSetting(es.secureaudit.privchat.chat.Restauracion.CANALES, n.toString())
    }

    /**
     * Activa el PIN: recifra las dos bases con la clave derivada de
     * Argon2id(PIN) + el secreto del Keystore, y solo entonces guarda el
     * cambio. Si el recifrado falla a mitad, el material persistido sigue
     * siendo el anterior y la base se abre como antes.
     *
     * Bloquea (Argon2id + PRAGMA rekey): llamar desde IO.
     */
    fun enablePin(pin: String) = OperacionDeClaves.ejecutar(OperacionDeClaves.Tipo.PONER_PIN) { progreso ->
        val viejas = keys
        cambioDePin().poner(pin, viejas, progreso, ganchosCambioDePin) { nuevas -> adoptarClaves(nuevas) }
        viejas.borrar()
        // Con PIN, las proximas horas de aviso se apuntan fuera de la base
        // para que sigan sonando con el almacen cerrado
        // (docs/diseno-calendario-notas.md §3.3). Visto al probarlo: sin esto
        // el fichero no existia hasta el siguiente cambio de la agenda.
        es.secureaudit.privchat.service.AvisosAgenda.reprogramar(context, engine)
    }

    /** Lo que hay en marcha (poner el PIN, quitarlo, copia…) y su avance, para la interfaz. */
    val estadoClaves: StateFlow<OperacionDeClaves.EnCurso?> get() = OperacionDeClaves.estado

    /**
     * Solo para las pruebas instrumentadas del fallo 124 (`CambioDePinCorteTest`):
     * un gancho que mata el proceso en la fase que se le diga, para medir que
     * el siguiente arranque en frio deja el almacen como debe. En produccion
     * nadie lo toca.
     */
    internal var ganchosCambioDePin: CambioDePin.Ganchos = CambioDePin.Ganchos.NINGUNO

    /**
     * El cambio de PIN todo o nada (fallo 124), montado con lo que tiene la
     * app: los ficheros criticos, los directorios de adjuntos, canales y
     * mapas, las dos bases (la del peer de prueba solo en depuracion) y la
     * pausa de escritores: el cerrojo de las prekeys y la puerta de ficheros
     * del motor (y del peer de prueba).
     */
    private fun cambioDePin(): CambioDePin {
        val app = context
        val bases = mutableListOf(
            CambioDePin.Base(app.getDatabasePath("privchat.db"), storage) { pass -> AlmacenSqlcipherAndroid.abrir(app.getDatabasePath("privchat.db").absolutePath, pass) },
        )
        testPeer?.let { tp ->
            val ruta = app.getDatabasePath("test_peer.db")
            if (ruta.exists()) bases.add(CambioDePin.Base(ruta, tp.storage) { pass -> AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, pass) })
        }
        return CambioDePin(
            material = clavesDe(app),
            ficherosCriticos = ficherosCriticos(app),
            directorios = directoriosCifrados(app),
            bases = bases,
            pararEscritores = { bloque ->
                prekeys.conCerrojo {
                    val tp = testPeer
                    engine.conFicherosParados(alEsperar = { n -> OperacionDeClaves.anotar("transferencias:$n") }) {
                        if (tp != null) tp.prekeys.conCerrojo { tp.engine.conFicherosParados { bloque() } } else bloque()
                    }
                }
            },
            espacioLibre = { app.filesDir.usableSpace },
            registro = { Log.i("PrivChatServices", it) },
        )
    }

    /**
     * Justo despues del punto de no retorno, con los escritores parados: todo
     * lo que tiene la clave de contenido en memoria pasa a la nueva, y `keys`
     * tambien. Las viejas NO se borran aqui: el cambio las sigue usando para
     * los adjuntos (al poner el PIN van despues de conmutar); las borra quien
     * llama cuando termina.
     */
    private fun adoptarClaves(nuevas: DatabaseKey.Keys) {
        prekeys.actualizarContentKey(nuevas.contentKey)
        engine.actualizarContentKey(nuevas.contentKey)
        canales.actualizarContentKey(nuevas.contentKey)
        testPeer?.let {
            it.prekeys.actualizarContentKey(nuevas.contentKey)
            it.engine.actualizarContentKey(nuevas.contentKey)
        }
        // `mapas` lee `{ keys.contentKey }` por lambda: se entera aqui.
        keys = nuevas
    }

    /**
     * true si [pin] es el PIN actual.
     *
     * Hace falta porque quitar el PIN no necesita descifrar nada: la app ya
     * esta abierta y tiene las claves en memoria. Sin comprobarlo, cualquiera
     * que coja el movil desbloqueado con la app delante puede quitar el PIN
     * sin conocerlo, y con el se va la proteccion de la base, la identidad y
     * los adjuntos.
     *
     * Bloquea medio segundo (Argon2id): fuera del hilo principal.
     */
    fun checkPin(pin: String): Boolean = OperacionDeClaves.leer { checkPinAhora(pin) }

    private fun checkPinAhora(pin: String): Boolean {
        val derivada = clavesDe(context).derivePassphrase(pin) ?: return false
        // Sin pasar por `String`: era una copia mas de la clave de la base,
        // imborrable, y solo para compararla (auditoria 2026-09, B-6). En
        // tiempo constante igual que antes, y sobre los caracteres.
        val actual = keys.databasePassphrase
        var iguales = derivada.size == actual.size
        var diferencia = 0
        for (i in derivada.indices) {
            if (i < actual.size) diferencia = diferencia or (derivada[i].code xor actual[i].code)
        }
        iguales = iguales && diferencia == 0
        java.util.Arrays.fill(derivada, ' ')
        return iguales
    }

    /** Quita el PIN y vuelve a las claves que solo dependen del Keystore. */
    fun disablePin() = OperacionDeClaves.ejecutar(OperacionDeClaves.Tipo.QUITAR_PIN) { progreso ->
        val viejas = keys
        cambioDePin().quitar(viejas, progreso, ganchosCambioDePin) { nuevas ->
            adoptarClaves(nuevas)
            // Sin PIN normal la app no se bloquea, asi que un PIN de panico no
            // tendria donde teclearse: el conmutador ya lo retiro del material;
            // y el disfraz de calculadora (docs/diseno-calculadora.md §6.5): sin
            // PIN no hay secuencia que teclear, y una calculadora que no abre
            // nunca dejaria a la persona fuera de su propia app.
            runCatching { es.secureaudit.privchat.disfraz.Disfraz.quitar(context) }
        }
        viejas.borrar()
        // Sin PIN el fichero de horas sobra: el proceso abre la base el solo.
        es.secureaudit.privchat.service.AvisosAgenda.reprogramar(context, engine)
    }

    fun panicPinEnabled(): Boolean = clavesDe(context).hasPanicPin()

    /**
     * Fija el PIN de pánico. Debe ser distinto del PIN normal (si no, teclearlo
     * abriría la app en vez de borrarla): esa comprobación la hace quien llama,
     * que es quien conoce el PIN normal. Bloquea (Argon2id): desde IO.
     */
    fun setPanicPin(panicPin: String) =
        OperacionDeClaves.ejecutar(OperacionDeClaves.Tipo.PIN_PANICO) { _ -> clavesDe(context).setPanicPin(panicPin) }

    fun clearPanicPin() =
        OperacionDeClaves.ejecutar(OperacionDeClaves.Tipo.PIN_PANICO) { _ -> clavesDe(context).clearPanicPin() }

    /** Clave con la que se cifran los adjuntos en disco; null si no hay PIN. */
    fun contentKey(): ByteArray? = keys.contentKey

    /** Estado del nodo Tor, para que la UI no tenga que adivinar. */
    val torStatus: StateFlow<TorStatus> get() = tor.status

    /** Si la ultima autoprueba volvio: lo unico que demuestra que este nodo es alcanzable (fallo 80). */
    val torAlcanzable: StateFlow<Boolean> get() = tor.alcanzable

    /**
     * Arranca Tor y publica el servicio onion. Bloquea durante todo el
     * bootstrap (decenas de segundos): lo llama el foreground service, nunca
     * la UI.
     */
    fun startTor(): TorStatus = tor.start()

    /**
     * Para Tor y deja su clave de identidad guardada cifrada. Lo llama el
     * foreground service al morir: es el dueno del ciclo de vida del
     * transporte, y sin este aviso la clave se quedaria en claro en el
     * directorio de arti hasta el siguiente arranque.
     */
    fun stopTor() = tor.stop()

    /**
     * Que el proximo arranque de Tor sea de cero: sin guardianes ni cache de
     * directorio. Es la ultima escala del vigilante (fallo 80), lo que el
     * usuario hacia a mano forzando «sin puentes» y «Aplicar».
     */
    fun pedirTorDeCero() = tor.pedirArranqueDeCero()

    /** Lineas de puente configuradas, vacio si se entra a Tor directamente. */
    fun puentes(): String = Puentes.leer(storage)

    /** Ver [TorTransport.bridgesInUse]: lo que arti acepto, no lo que se pidio. */
    fun puentesEnUso(): Int = tor.bridgesInUse()

    /**
     * Pide puentes frescos a moat (por Tor si hay circuito, si no directo) y los
     * **amplia** sobre los que se le pasen, sin duplicar. Bloquea (red): IO.
     *
     * Devuelve el conjunto ampliado y por donde se obtuvo, o null si no se pudo
     * por ningun camino. No guarda ni reinicia nada: eso lo decide el usuario
     * pulsando «Aplicar» sobre el resultado.
     */
    fun buscarMasPuentes(base: String): Pair<String, Moat.Via>? {
        val res = Moat.pedir(tor) ?: return null
        return Moat.ampliar(base, res.lineas) to res.via
    }

    /**
     * GET HTTPS **por Tor** (lote de endurecimiento, punto 4), para la
     * comprobacion de version nueva del APK directo ([VersionNueva]). Solo por
     * el arti embebido: sin circuito no hay peticion, y nunca por la red
     * directa. Bloquea (red): IO. Devuelve el cuerpo o null.
     */
    fun torHttpGet(host: String, path: String): String? = tor.torHttpGet(host, 443, useTls = true, path = path)

    /**
     * Los mapas (docs/diseno-lugar-en-mapa.md): teselas importadas o en línea
     * **solo por Tor**, cifradas en `files/mapas` con la clave de contenido.
     * Se crea al primer uso (abrir un mapa o los ajustes), nunca al recibir.
     */
    /**
     * El monedero de Monero (docs/diseno-monedero-monero.md): apagado de
     * fábrica, con su red **solo por Tor a nodos `.onion`**, dentro del proceso
     * (`TorTransport.torPeticionCruda`). La biblioteca nativa no se carga aquí:
     * solo al abrir el monedero. Se crea al arrancar los servicios para que el
     * motor sepa desde el principio si anuncia el monedero y quién atiende un
     * `PAGO`.
     */
    val monedero: es.secureaudit.p2pmsg.monero.ServicioMonedero by lazy {
        es.secureaudit.p2pmsg.monero.ServicioMonedero(
            engine = engine,
            storage = storage,
            almacen = es.secureaudit.p2pmsg.monero.AlmacenMonedero(File(context.filesDir, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA)) { keys.contentKey },
            transporte = es.secureaudit.p2pmsg.monero.TransporteMoneroTor { tor },
            io = kotlinx.coroutines.Dispatchers.IO,
            motor = es.secureaudit.p2pmsg.monero.MotorMoneroJni,
            nombreDe = { peer -> engine.state.value.contact(peer)?.name ?: peer.take(8) },
        )
    }

    /** Lo ya traducido y qué idiomas hay descargados (docs/diseno-traduccion-chats.md §11.1). */
    val indiceTraduccion: es.secureaudit.p2pmsg.traduccion.IndiceTraduccion by lazy {
        es.secureaudit.p2pmsg.traduccion.IndiceTraduccion(storage)
    }

    /**
     * Los paquetes de idioma: **solo por Tor** desde privchat.wiki (el GET de
     * arti, sin User-Agent), en trozos de 1 MiB comprobados contra la huella
     * que lleva la app, y cifrados en `modelos/` con la clave de contenido.
     * Nada se baja solo: solo cuando la persona lo pide.
     */
    val modelos: es.secureaudit.p2pmsg.traduccion.GestorModelos by lazy {
        es.secureaudit.p2pmsg.traduccion.GestorModelos(
            dir = File(context.filesDir, MODELOS_DIR),
            indice = indiceTraduccion,
            clave = { keys.contentKey },
            red = { huella, que ->
                tor.torHttpGetBytes(
                    es.secureaudit.p2pmsg.traduccion.GestorModelos.HOST, 443, true,
                    es.secureaudit.p2pmsg.traduccion.GestorModelos.ruta(huella, que), "*/*", "",
                    es.secureaudit.p2pmsg.transport.TOPE_GET, es.secureaudit.p2pmsg.traduccion.GestorModelos.PLAZO_TROZO_MS,
                )?.takeIf { it.codigo == 200 }?.cuerpo
            },
            // «Solo con Wi-Fi» vale también con la pantalla cerrada: sin red permitida, la descarga espera
            // (como cuando no hay Tor) en vez de seguir por datos (docs/diseno-traduccion-chats.md §8.2).
            torEnLinea = { tor.status.value is TorStatus.Online && redParaModelos() },
            despachador = kotlinx.coroutines.Dispatchers.IO,
        )
    }

    /** false si «Descargar solo con Wi-Fi» está puesto, la red es de pago y nadie pidió «con datos». */
    private fun redParaModelos(): Boolean {
        if (!traduccion.ajustes.value.soloWifi) return true
        val conDatos = synchronized(es.secureaudit.privchat.ui.DescargasEnEspera.conDatos) { es.secureaudit.privchat.ui.DescargasEnEspera.conDatos.toList() }
        if (conDatos.any { traduccion.estadoIdioma(it) is es.secureaudit.p2pmsg.traduccion.GestorModelos.Estado.Bajando }) return true
        if (es.secureaudit.privchat.ui.DescargasEnEspera.vozConDatos &&
            traduccion.estadoVoz() is es.secureaudit.p2pmsg.traduccion.GestorModelos.Estado.Bajando
        ) return true
        if (es.secureaudit.privchat.ui.DescargasEnEspera.hablaConDatos &&
            traduccion.estadoHabla() is es.secureaudit.p2pmsg.traduccion.GestorModelos.Estado.Bajando
        ) return true
        return es.secureaudit.privchat.ui.redSinTarifa(context)
    }

    /** Traduce en el aparato (bergamot por JNI); la biblioteca se carga la primera vez que se traduce. */
    val traductor: es.secureaudit.p2pmsg.traduccion.Traductor by lazy {
        // Solo en 64 bits: Marian en ARM pide NEON de AArch64 y no hay biblioteca para armeabi-v7a
        // (docs/diseno-traduccion-chats.md §14.2). En un teléfono de 32 bits todo sale «No disponible».
        val motor = es.secureaudit.p2pmsg.traduccion.TraductorNativo.takeIf { android.os.Process.is64Bit() }
        es.secureaudit.p2pmsg.traduccion.Traductor(motor, modelos, kotlinx.coroutines.Dispatchers.IO)
    }

    /** Transcribe notas de voz en el aparato (whisper.cpp por JNI, §9); la biblioteca se carga la primera vez. */
    val transcriptor: es.secureaudit.p2pmsg.traduccion.Transcriptor by lazy {
        // Solo en 64 bits, como el traductor: no hay biblioteca para armeabi-v7a.
        val motor = es.secureaudit.p2pmsg.traduccion.VozNativa.takeIf { android.os.Process.is64Bit() }
        es.secureaudit.p2pmsg.traduccion.Transcriptor(
            motor, modelos, kotlinx.coroutines.Dispatchers.IO,
            hilos = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
        )
    }

    /**
     * Lee en voz alta la traducción de una nota (F3, §4.3): sherpa-onnx con Supertonic-3 por JNI, con su paquete
     * descargado. El TTS del sistema NO se usa: pasa el texto a una app cerrada con permiso de red.
     */
    val lector: es.secureaudit.p2pmsg.traduccion.Lector by lazy {
        // Solo en 64 bits, como el traductor y el transcriptor.
        val motor = es.secureaudit.p2pmsg.traduccion.HablaNativa.takeIf { android.os.Process.is64Bit() }
        es.secureaudit.p2pmsg.traduccion.Lector(
            motor, modelos, kotlinx.coroutines.Dispatchers.IO,
            hilos = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
        )
    }

    /** Lo que las pantallas usan de la traducción: ajustes, chip, traducir al pulsar y lo ya traducido. */
    val traduccion: es.secureaudit.p2pmsg.traduccion.ServicioTraduccion by lazy {
        es.secureaudit.p2pmsg.traduccion.ServicioTraduccion(storage, indiceTraduccion, modelos, traductor, transcriptor, lector) {
            context.resources.configuration.locales[0].language
        }
    }

    val mapas: es.secureaudit.p2pmsg.mapa.GestorMapas by lazy {
        es.secureaudit.p2pmsg.mapa.GestorMapas(
            dirMapas = File(context.filesDir, MAPAS_DIR),
            storage = storage,
            clave = { keys.contentKey },
            red = { p, ruta, ua ->
                tor.torHttpGetBytes(p.host, p.puerto, p.tls, ruta, es.secureaudit.p2pmsg.mapa.GestorMapas.ACCEPT, ua, es.secureaudit.p2pmsg.transport.TOPE_GET, es.secureaudit.p2pmsg.mapa.GestorMapas.PLAZO_MS)
                    ?.let { es.secureaudit.p2pmsg.mapa.DescargadorTeselas.Respuesta(it.codigo, it.cuerpo) }
            },
            torEnLinea = { tor.status.value is TorStatus.Online },
            decodifica = MapasApp::decodifica,
            userAgent = es.secureaudit.p2pmsg.mapa.GestorMapas.userAgentDe(BuildConfig.VERSION_NAME),
            despachador = kotlinx.coroutines.Dispatchers.IO,
        ).also { g ->
            // Rápido desde la 2.24.2: lo que sobra se aparta y se tritura en
            // segundo plano (esto se crea al entrar en Ajustes → Mapas).
            runCatching { g.comprobarCoherencia() }
            runCatching { MapasApp.limpiarTemporalDespues(context) }
            // El mundo de serie (2.22.0): de solo lectura, dentro del APK.
            g.ponerMundo(runCatching { context.assets.open(es.secureaudit.p2pmsg.mapa.MundoDeSerie.RECURSO).use { it.readBytes() } }.getOrNull())
        }
    }

    /**
     * Guarda los puentes y **vuelve a levantar Tor** para que se apliquen.
     *
     * El reinicio no es un extra: los puentes se tocan justo cuando Tor no
     * consigue arrancar, y pedirle a esa persona que cierre y abra la app seria
     * dejarla adivinando si el cambio ha servido de algo. Bloquea todo el
     * bootstrap, decenas de segundos: llamar desde IO.
     */
    fun guardarPuentes(lineas: String): TorStatus {
        Puentes.guardar(storage, lineas)
        // Espejo para el modo buzon (1.25.0): los puentes viven en la base, o
        // sea detras del PIN, y sin ellos quien esta tras censura arrancaria
        // en modo buzon sin poder conectarse — justo quien mas necesita
        // seguir siendo alcanzable.
        runCatching { RecepcionBloqueada.espejarPuentes(context, storage) }
            .onFailure { Log.w("PrivChatServices", "No se pudo espejar los puentes", it) }
        // **Siempre**, no solo cuando la configuracion cambia.
        //
        // Pulsar «Aplicar» es la persona diciendo "intentalo otra vez, ahora".
        // arti marca un puente como caido tras unos fallos y le impone una espera
        // de reintento que sobrevive al reinicio: mientras dura, **ni siquiera
        // lanza el transporte**, asi que volver a aplicar los mismos puentes no
        // hacia absolutamente nada y la pantalla decia "no ha vuelto nada" para
        // siempre.
        //
        // Medido: con dos puentes snowflake marcados caidos, `No usable guards.
        // Rejected 2/2 as down` y cero intentos; borrando este fichero, lyrebird
        // arranca en menos de veinte segundos. Ver el fallo 54.
        //
        // Y **apuntado, no hecho aqui**, que es lo que el arreglo del fallo 71
        // obliga a separar: borrar esos ficheros solo surte efecto si no hay un
        // arti vivo --uno en marcha los reescribe con lo que tiene en memoria--
        // y justo cuando mas falta hace, con un arranque atascado porque la red
        // bloquea Tor, hay uno. Antes eso no se notaba porque `stop()` no volvia
        // y el borrado ni se ejecutaba. Lo hace el transporte en su
        // `antesDeArrancar`, que corre con el anterior ya soltado y el siguiente
        // sin empezar; y el apunte va a la base para que sobreviva a cerrar la
        // aplicacion, que es la otra salida de un arranque que no vuelve.
        runCatching { storage.setSetting(AJUSTE_LIMPIAR_ARTI, "1") }
            .onFailure { Log.w("PrivChatServices", "No se pudo apuntar la limpieza de estado", it) }
        tor.stop()
        // Y arrancar **con plazo**, que es lo que faltaba.
        //
        // `start()` bloquea todo el bootstrap, y el bootstrap puede no terminar
        // NUNCA: si la red bloquea o intercepta Tor, arti reintenta sin fin y
        // `nativeStart` no vuelve (§8.36). Comprobado en un emulador con la red
        // caida: la pantalla se quedaba en «Reconectando...» indefinidamente y
        // ademas no se deja cerrar mientras esta ocupada, o sea que la persona
        // que esta esquivando censura se quedaba encerrada en un dialogo. Eso
        // ya pasaba antes del arreglo del fallo 71; el fallo tapaba este, que
        // es del mismo tipo: una espera sin final.
        //
        // Con plazo, se devuelve la verdad —«sigue arrancando»— y el arranque
        // continua por su cuenta en un hilo propio. Cuando acabe, la pantalla
        // se entera sola: observa `torStatus`, que es un StateFlow.
        val hecho = java.util.concurrent.CountDownLatch(1)
        val resultado = java.util.concurrent.atomic.AtomicReference<TorStatus>(null)
        Thread({
            try {
                val estado = tor.start()
                resultado.set(estado)
                // Republicar los canales propios. `stop()`+`start()` crean un
                // handle nuevo y sus servicios onion colgaban del viejo: sin
                // esto se quedaban mudos hasta reabrir la aplicacion, y el
                // vigilante no lo veia porque su autoprueba mira el onion de
                // mensajeria, que si vuelve solo. Va en este hilo a proposito,
                // para que el caso lento --el que devuelve Bootstrapping y sigue
                // arrancando por su cuenta-- tambien quede cubierto.
                if (estado is TorStatus.Online) {
                    runCatching { canales.arrancarServicios() }
                        .onFailure { Log.w("PrivChatServices", "Canales sin republicar", it) }
                }
            } catch (e: Throwable) {
                Log.w("PrivChatServices", "Arranque de Tor tras aplicar puentes fallido", e)
            } finally {
                hecho.countDown()
            }
        }, "privchat-puentes").apply { isDaemon = true }.start()
        val aTiempo = hecho.await(ESPERA_ARRANQUE_PUENTES_S, java.util.concurrent.TimeUnit.SECONDS)
        return if (aTiempo) resultado.get() ?: TorStatus.Bootstrapping else TorStatus.Bootstrapping
    }


    /**
     * Comprueba el circuito onion enviándose un paquete a sí mismo. Bloquea
     * hasta minuto y medio: llamar desde IO.
     */
    fun testOnionCircuit(): Boolean = tor.selfTest()

    private var testPeer: TestPeer? = null

    /** true si el peer de prueba ya está creado Y añadido como contacto. */
    fun hasTestPeer(): Boolean {
        val peer = testPeer ?: return false
        return engine.state.value.contacts.any { it.peerId == peer.engine.peerId }
    }

    /** El motor del peer de prueba, si existe: sus reintentos también hay que mover. */
    fun testPeerEngine(): ChatEngine? = testPeer?.engine

    /**
     * Crea (o recupera) el peer de prueba y lo deja añadido como contacto.
     * Devuelve su peer_id.
     */
    fun createTestPeer(): String {
        // En release no hay peer de prueba. Con DEBUG constante a false, R8
        // borra esta rama y con ella todo el grafo de TestPeer: no viaja en
        // la app publicada ni deja una identidad de juguete en el dispositivo.
        if (!BuildConfig.DEBUG) return ""
        val peer = testPeer ?: TestPeer.create(context, keys).also { testPeer = it }
        val alreadyContact = engine.state.value.contacts.any { it.peerId == peer.engine.peerId }
        if (!alreadyContact) {
            // El peer de prueba emite una invitacion para nosotros, igual que
            // haria una persona real antes de pasarnos su QR.
            engine.addContactFromInvitation(peer.engine.createInvitation("Yo"), TestPeer.NAME)
        }
        return peer.engine.peerId
    }

    /** Cierra bases y transportes. Tras esto los engines quedan inservibles. */
    fun close() {
        // El monedero primero: guarda su caché y suelta wallet2 antes de que
        // Tor y el motor se vayan (si nunca se abrió, no hay nada que cerrar).
        runCatching { kotlinx.coroutines.runBlocking { monedero.cerrar() } }
        transporteMalla.parar()
        cerca.parar()
        tor.stop()
        engine.close()
        testPeer?.engine?.close()
        testPeer = null
        // Cero sobre la passphrase y la clave de contenido (lote de
        // endurecimiento, punto 5): el motor ya borro la suya, que es la misma
        // instancia; aqui cae la passphrase de la base. Al bloquear con PIN
        // NO se pasa por aqui, a proposito: las claves siguen en memoria para
        // seguir recibiendo (docs/diseno-buzon-bloqueado.md).
        keys.borrar()
    }

    companion object {

        /**
         * Donde se apunta que «Aplicar» pidio empezar de cero. En la base y no
         * en memoria a proposito: cuando un arranque de Tor se queda atascado
         * —la red bloquea Tor— la unica salida es cerrar y abrir la
         * aplicacion, y el apunte tiene que seguir ahi.
         */
        private const val AJUSTE_LIMPIAR_ARTI = "limpiar_estado_arti_v1"

        /**
         * Lo que «Aplicar» espera a que Tor arranque antes de contestar «sigue
         * arrancando». Generoso a proposito: un bootstrap legitimo con puentes
         * obfs4 tarda decenas de segundos, y contestar antes mandaria a la
         * gente a reiniciar la aplicacion sin motivo. Lo que no puede es no
         * tener final: ver el comentario de `guardarPuentes`.
         */
        private const val ESPERA_ARRANQUE_PUENTES_S = 90L

        /**
         * Borra el estado de arti que puede quedar envenenado por un puente roto,
         * para que cada «Aplicar» empiece de cero: `guards.json` **y** la base de
         * directorio donde se cachean los descriptores de puente.
         *
         * ## Por que hay que borrar `guards.json`
         *
         * arti anota ahi sus guardias **y sus puentes, con la direccion en claro**.
         * Comprobado en un dispositivo: tras configurar un puente aparece en
         * `$.bridges.guards[0].orports[0]`, y —esto es lo grave— **sigue ahi despues
         * de que el usuario borre el puente de la aplicacion**. Alguien que quita un
         * puente porque ya no quiere que le relacionen con el se queda con la prueba
         * intacta en el disco, creyendo lo contrario (fallo 44). Ademas, un puente
         * marcado como caido queda en espera de reintento y reaplicarlo no hacia
         * nada (fallo 54).
         *
         * ## Por que ademas hay que borrar la base de directorio
         *
         * `guards.json` no basta. Un puente PT roto —o un lote grande donde arti no
         * llega a obtener los descriptores— deja la cache de directorio
         * (`cache/tor_cache/dir.sqlite3`) en un estado del que arti **ni siquiera
         * lanza el transporte** en arranques posteriores: `No usable guards ...
         * 10/10 as unsuitable to purpose` y cero lineas de `tor_ptmgr`. Es el
         * arti#878, que sigue abierto. Comprobado en emulador: con `guards.json`
         * borrado seguia fallando; borrando ademas `dir.sqlite3`, el transporte se
         * lanza al instante y los guardias obfs4 vuelven a ser usables. Esa base
         * tambien guarda la direccion del puente en claro, asi que borrarla refuerza
         * el fallo 44.
         *
         * ## Lo que cuesta
         *
         * Dos cosas, y solo al pulsar «Aplicar» (accion rara: se toca cuando Tor no
         * conecta). Una, los guardias persistentes son una defensa de anonimato:
         * rotarlos aumenta algo la probabilidad de topar con uno hostil. Otra, sin
         * la cache de directorio arti vuelve a descargar el consenso —~1 min y unos
         * MB—. Se paga a proposito: es el precio de que «Aplicar» signifique de
         * verdad "intentalo otra vez, de cero".
         */
        private fun limpiarEstadoDePuentes(context: Context) {
            val estado = File(File(context.filesDir, TOR_STATE_DIR), "state")
            borrar(File(estado, "guards.json"))
            // `vanguards.json` (2.3.0, vanguards en modo Full) NO se toca: los
            // vanguards, como los guardias, tienen que durar; cambiar de puente no
            // es motivo para muestrear otra vez los segundos saltos.

            // La base de directorio y sus ficheros auxiliares de SQLite. arti la
            // regenera vacia en el siguiente arranque.
            val cache = File(context.cacheDir, TOR_CACHE_DIR)
            for (sufijo in listOf("", "-wal", "-shm", "-journal")) {
                borrar(File(cache, "dir.sqlite3$sufijo"))
            }
        }

        private fun borrar(f: File) {
            if (f.exists() && !f.delete()) {
                Log.w("PrivChatServices", "No se pudo borrar ${f.name} al cambiar de puentes")
            }
        }

        /**
         * Lo que «Aplicar» dejo apuntado, hecho en el unico momento en que
         * sirve: el transporte lo llama antes de cada `nativeStart`, cuando no
         * hay ningun arti vivo que pueda reescribir lo que se borra.
         *
         * Se consume: una vez hecho, deja de estar pedido. Rotar guardianes es
         * un coste de anonimato (ver arriba) y no puede pasar en cada arranque.
         *
         * En modo buzon el almacen esta cerrado y esto no corre: el buzon monta
         * su propio transporte sin gancho. Lo pedido se hara en el primer
         * arranque con el almacen abierto, que es el que le importa a quien
         * acaba de tocar los puentes.
         */
        private fun limpiarSiSePidio(context: Context, storage: SecureStorage) {
            val pedido = runCatching { storage.getSetting(AJUSTE_LIMPIAR_ARTI) == "1" }
                .getOrElse {
                    Log.w("PrivChatServices", "No se pudo leer el apunte de limpieza", it)
                    false
                }
            if (!pedido) return
            Log.i("PrivChatServices", "Aplicar puentes: se tiran guardianes y cache de directorio")
            limpiarEstadoDePuentes(context)
            runCatching { storage.setSetting(AJUSTE_LIMPIAR_ARTI, "0") }
                .onFailure { Log.w("PrivChatServices", "No se pudo consumir el apunte de limpieza", it) }
        }

        /**
         * La migracion a 2.0 (docs/diseno-firmas-postcuanticas.md §6): con el
         * almacen de 1.x abierto, se despide de cada contacto, archiva lo que
         * ya no vale, recrea los canales propios y borra identidad, prekeys y
         * semilla del onion. El arranque normal, justo despues, crea los tres
         * nuevos: direccion onion nueva incluida (§6.3).
         */
        private fun migrarA2(
            app: Context,
            keys: DatabaseKey.Keys,
            identityStore: IdentityStore,
            peerIdViejo: String,
        ): Migracion2.Resultado {
            val storage = abrirSecureStorage(app, "privchat.db", keys.databasePassphrase)
            val resultado = try {
                val canales = Canales(File(app.filesDir, "canales"), storage, tor = null, contentKey = keys.contentKey)
                Migracion2.migrar(storage, canales, peerIdViejo, app.getString(R.string.migracion2_despedida))
            } finally {
                storage.close()
            }
            identityStore.borrar()
            PrekeyStore(app.filesDir, KeystoreVault, contentKey = keys.contentKey).borrar()
            // La direccion onion se regenera con la identidad: conservarla solo
            // daria a quien tenga una invitacion de 1.x una direccion viva que
            // sondear y con la que enlazar la identidad vieja con la nueva.
            SecureDelete.wipe(File(app.filesDir, TOR_HSID_FILE))
            RecepcionBloqueada.borrarTodo(app)
            Log.i("PrivChatServices", "Migrado a 2.0: ${resultado.despedidas} despedidas, ${resultado.canalesRecreados.size} canales")
            return resultado
        }

        /**
         * @param pin obligatorio si el almacén está protegido; si falta, lanza
         *   [es.secureaudit.p2pmsg.storage.PinRequiredException].
         */
        /**
         * @param alConfirmarPin (2.24.1, §2.5 del diagnóstico de la
         *   calculadora) se llama, con [pin], en cuanto la identidad abre con
         *   él: a partir de ahí el PIN es el bueno y lo que queda (la base, el
         *   motor) va a abrir o a decir por qué no. La puerta de la
         *   calculadora pasa entonces a la pantalla de carga normal sin una
         *   segunda derivación. Desde un hilo de IO; no debe bloquear.
         */
        fun create(context: Context, pin: String? = null, alConfirmarPin: (() -> Unit)? = null): PrivChatServices {
            val app = context.applicationContext
            val keys = clavesDe(app).derive(pin)
            // ANTES de abrir nada (fallo 124): si un cambio de PIN se quedo a
            // medias, el diario dice que hacer y con que claves; se termina o
            // se deshace aqui, sin tocar nada vivo todavia.
            runCatching { recuperarCambioDePin(app, pin) }
                .onFailure { Log.w("PrivChatServices", "No se pudo recuperar un cambio de PIN a medias", it) }
            // ANTES de abrir nada: si este dispositivo viene de la 2.3 o
            // anterior, sus bases siguen cifradas con el secreto de
            // dispositivo en crudo y hay que recifrarlas con la derivada
            // (auditoria 2026-09, B-6; docs/diseno-clave-base-derivada.md).
            // Sin PIN es donde hacia falta; con PIN no hace nada.
            OperacionDeClaves.ejecutarEsperando(OperacionDeClaves.Tipo.MIGRAR_B6) { _ ->
                migrarBasesALaClaveDerivada(app, clavesDe(app), keys.databasePassphrase)
            }
            val identityStore = IdentityStore(app.filesDir, KeystoreVault, contentKey = keys.contentKey)
            val existed = identityStore.exists()
            var migrado: Migracion2.Resultado? = null
            val identity = try {
                identityStore.loadOrCreate()
            } catch (e: IdentidadDeVersionAnterior) {
                // Una identidad de 1.x. Primero la pantalla; solo con su
                // confirmacion se migra, y la migracion corre AQUI, con el
                // almacen abierto y antes de crear nada nuevo, porque la
                // despedida necesita las sesiones viejas todavia vivas.
                if (!Preferences.migracion2Confirmada(app)) throw MigracionPendienteException()
                migrado = migrarA2(app, keys, identityStore, e.peerIdViejo)
                identityStore.loadOrCreate()
            }
            // La identidad abrio con este PIN: es el bueno (2.24.1).
            if (pin != null) runCatching { alConfirmarPin?.invoke() }
            val prekeys = PrekeyStore(app.filesDir, KeystoreVault, contentKey = keys.contentKey).cargar(identity)
            val storage = abrirBaseOEstadoRoto(app, keys, pin)
            // El peer de prueba vive dentro del dispositivo y solo se alcanza
            // por el bus local; un contacto real, por su .onion. Conviven.
            // La semilla del onion pasa a la clave de DIRECCION, que no
            // depende del PIN (docs/diseno-buzon-bloqueado.md §2.1). Antes de
            // construir el transporte, o lo abriria con la clave equivocada.
            // Esto es lo que permite que el telefono siga siendo alcanzable
            // cuando Android mata el proceso de un usuario con PIN.
            runCatching { RecepcionBloqueada.migrarSemilla(app, keys.contentKey) }
                .onFailure { Log.w("PrivChatServices", "No se pudo migrar la semilla del onion", it) }
            val claveDireccion = runCatching { clavesDe(app).claveDireccion() }.getOrNull()
            val tor = TorTransport(
                stateDir = File(app.filesDir, TOR_STATE_DIR),
                cacheDir = File(app.cacheDir, TOR_CACHE_DIR),
                onionKeyVault = File(app.filesDir, TOR_HSID_FILE),
                contentKey = claveDireccion,
                logFilter = artiLogFilter(app),
                // Se lee en cada arranque del transporte, no aqui: ver el
                // parametro `bridges` de TorTransport.
                bridges = { Puentes.leer(storage) },
                ptBinary = Puentes.binarioTransportes(app),
                // Lo que «Aplicar» en los puentes dejo apuntado: tirar
                // guardianes y cache de directorio. Aqui y no al pulsar el
                // boton, porque aqui es donde no hay ningun arti vivo.
                antesDeArrancar = { limpiarSiSePidio(app, storage) },
            )
            // El espejo de puentes, en CADA arranque con el almacen abierto y
            // no solo al cambiarlos: quien ya los tenia configurados antes de
            // la 1.25.0 no habria tenido espejo nunca, y el modo buzon —justo
            // el de quien esta tras censura— arrancaria sin poder conectarse.
            runCatching { RecepcionBloqueada.espejarPuentes(app, storage) }
                .onFailure { Log.w("PrivChatServices", "No se pudo espejar los puentes", it) }
            val cerca = TransporteCerca(identity.peerId)
            val malla = es.secureaudit.privchat.malla.TransporteMalla(identity.peerId)
            val transport = RoutingTransport(LoopbackTransport(loopbackAddress(identity.peerId)), tor, cerca, malla)

            val engine = ChatEngine(
                identity = identity,
                prekeys = prekeys,
                storage = storage,
                transport = transport,
                // Vacio a proposito: la invitacion no anuncia un nombre.
                //
                // Antes iba "Yo", que es lo que veia quien escaneaba — y si
                // anadia a tres personas, las tres se llamaban "Yo". Poner ahi
                // el nombre de verdad tampoco vale: nadie firma ese campo, asi
                // que una invitacion podria decir que es de quien quisiera, y
                // ademas contradice lo que la app ya hace con la etiqueta de la
                // invitacion, que se queda en local. Quien escanea es el unico
                // que sabe a quien acaba de conocer, y es quien pone el nombre.
                displayName = "",
                attachmentsDir = File(app.filesDir, "attachments"),
                contentKey = keys.contentKey,
            )
            // El motor no sabe si es una build de debug; el bus local solo vale
            // para presentaciones en depuracion (peer de prueba, arnes).
            engine.direccionesLocalesPermitidas = BuildConfig.DEBUG
            // «En persona» (docs/diseno-sin-internet.md §6.4): el primer sobre de
            // un contacto nuevo pudo llegar por el enlace de la invitacion; en
            // cuanto se sabe su direccion, ese enlace responde por ella.
            engine.onContactoNuevo = { peerId, inviteId ->
                if (inviteId != null) storage.getOnionAddress(peerId)?.let { cerca.reasignarInvitacion(inviteId, it) }
            }
            // Aviso de mensaje nuevo. Con la interfaz **detras**, notificacion
            // del sistema; con la interfaz **delante**, un sonido corto y
            // distinto (SonidoDentro). Antes, estando dentro, no sonaba nada:
            // te entraba un mensaje en la lista, o incluso en la conversacion
            // que estabas escribiendo, y no te enterabas.
            Notificaciones.crearCanal(app)
            // El silenciado de un chat vive en `PrivChatServices.estadoChats`,
            // que todavia no existe cuando se ponen estos enganches. La lambda
            // se ejecuta mucho despues, asi que basta con una referencia que se
            // rellena al final.
            var serviciosListos: PrivChatServices? = null
            // Recordatorio sobre un mensaje (1.14.0): lo dispara el tick del
            // servicio o el de la app al abrirse; si el servicio en segundo
            // plano esta apagado, salta al volver a la app.
            engine.onRecordatorio = { chatId, texto ->
                val estado = engine.state.value
                val nombre = estado.contacts.firstOrNull { it.peerId == chatId }?.name
                    ?: estado.grupo(chatId)?.nombre
                Notificaciones.avisarRecordatorio(app, nombre, texto)
            }
            // La agenda de Mis notas (docs/diseno-calendario-notas.md): los
            // avisos de un tick llegan juntos, con el id de su mensaje, y cada
            // uno tiene su notificacion. Silenciar un chat **no** los calla
            // (fallo 75): es una cita que uno mismo se puso, no ruido del chat.
            engine.onAvisos = { avisos ->
                val estado = engine.state.value
                Notificaciones.avisarAgenda(app, avisos) { chatId ->
                    estado.contacts.firstOrNull { it.peerId == chatId }?.name ?: estado.grupo(chatId)?.nombre
                }
                // Con la app delante y sin bloquear, ademas el sonido corto de
                // dentro. Con la pantalla de PIN delante no: diria «tienes
                // algo ahora» a quien tenga el telefono en la mano.
                if (AppLock.enPrimerPlano() && !AppLock.bloqueada()) {
                    es.secureaudit.privchat.service.SonidoDentro.sonar(app)
                }
            }
            // Cada cambio de la agenda mueve la alarma que despierta al
            // proceso; con PIN, tambien el fichero de horas.
            engine.onAgendaCambia = { es.secureaudit.privchat.service.AvisosAgenda.reprogramar(app, engine) }
            engine.onIncomingText = { peerId, texto ->
                if (!AppLock.enPrimerPlano() && !silenciado(serviciosListos, peerId)) {
                    // El primer argumento puede ser un contacto o un grupo:
                    // los mensajes de grupo llegan con su group_id. El nombre
                    // es siempre el local; por el cable no viaja ninguno.
                    val estado = engine.state.value
                    val nombre = estado.contacts.firstOrNull { it.peerId == peerId }?.name
                        ?: estado.grupo(peerId)?.nombre
                    Notificaciones.avisar(app, nombre, texto)
                } else if (AppLock.enPrimerPlano() &&
                    !AppLock.bloqueada() &&
                    !silenciado(serviciosListos, peerId)
                ) {
                    es.secureaudit.privchat.service.SonidoDentro.sonar(app)
                }
            }
            // Me mencionan en un grupo (1.19.0): el aviso lo dice; el texto
            // sigue sujeto a los mismos ajustes de la notificacion.
            engine.onMencion = { groupId, texto ->
                // Silenciar un grupo silencia **tambien** sus menciones. La
                // palabra dice «Silenciar», sin letra pequena, y una excepcion
                // que nadie ha pedido es otra promesa rota.
                if (!AppLock.enPrimerPlano() && !silenciado(serviciosListos, groupId)) {
                    val nombre = engine.state.value.grupo(groupId)?.nombre
                    Notificaciones.avisar(app, nombre, app.getString(es.secureaudit.privchat.R.string.notif_mencion, texto))
                }
                else if (AppLock.enPrimerPlano() &&
                    !AppLock.bloqueada() &&
                    !silenciado(serviciosListos, groupId)
                ) {
                    // Suena **aqui**, no en `onIncomingText`: el motor reparte
                    // con `onMencion.takeIf { meMenciona } ?: onIncomingText`,
                    // que es excluyente. Sin esta rama, una mencion --lo mas
                    // importante que te puede llegar de un grupo-- era lo unico
                    // que no sonaba con la aplicacion abierta.
                    es.secureaudit.privchat.service.SonidoDentro.sonar(app)
                }
            }
            // Como se vuelve a abrir un documento del sistema para continuar
            // una transferencia larga (1.20.0). El motor no sabe de Android;
            // esto es todo lo que necesita de la app.
            // Envuelto por el escaner de documentos (docs/diseno-escaner-pdf.md):
            // un PDF que se genera al vuelo se manda con un origen `escaner:`
            // que solo existe mientras dura el envio.
            engine.abridorDocumento = es.secureaudit.p2pmsg.escaner.OrigenesEscaner.envolver(
                es.secureaudit.privchat.chat.AbridorDocumento { origen, desde ->
                    runCatching {
                        es.secureaudit.privchat.Attachments.abrirDesde(app, android.net.Uri.parse(origen), desde)
                    }.getOrNull()
                },
            )
            // Lo que dejara un escaneo interrumpido: cifrado con una clave que
            // ya no existe, pero no tiene por que quedarse.
            runCatching { es.secureaudit.p2pmsg.escaner.PaginasEscaneadas.limpiarRestos(java.io.File(app.cacheDir, "escaner")) }
            // Historias «solo con Wi-Fi» (2.9.0): el motor pregunta si la red
            // de ahora es de pago; Android lo sabe, el motor no.
            engine.redMedida = {
                runCatching {
                    app.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == true
                }.getOrDefault(false)
            }
            // 2.24.0 (docs/diseno-recuperacion-invisible.md §4.8 regla 5): lo
            // que la recepcion bloqueada guardo con el almacen cerrado entra
            // por el motor ANTES del mantenimiento de prekeys, no despues por
            // el servicio: la OTP que gasto un apreton retenido sigue viva. El
            // `vaciar` del servicio queda como red: encuentra el buzon vacio.
            val retenidos = runCatching { RecepcionBloqueada.sacar(app) }
                .onFailure { Log.w("PrivChatServices", "No se pudo leer el buzon retenido", it) }
                .getOrDefault(emptyList())
            engine.start(retenidos)
            // Al abrir el almacen: lo que dejo una version anterior, la zona
            // de ahora y la alarma en su sitio. Tambien es lo que devuelve los
            // avisos a un telefono recien mudado (§10.3).
            runCatching { engine.recalcularAgenda() }
                .onFailure { Log.w("PrivChatServices", "No se pudo poner al dia la agenda", it) }

            val services = PrivChatServices(
                engine = engine,
                identityWasJustCreated = !existed,
                tor = tor,
                cerca = cerca,
                transporteMalla = malla,
                storage = storage,
                prekeys = prekeys,
                keys = keys,
                context = app,
                migradoA2 = migrado,
            )
            // El monedero: el motor sabe desde ya si lo anuncia y quién atiende un PAGO.
            runCatching { services.monedero }
                .onFailure { Log.w("PrivChatServices", "Monedero no preparado", it) }
            // Restaurado de una copia: los canales propios cortan (§2.5), una vez.
            runCatching { services.cortarCanalesSiRestaurado() }
                .onFailure { Log.w("PrivChatServices", "Restauracion de canales fallida", it) }
            // Si el peer de prueba ya existía de una sesión anterior hay que
            // volver a levantarlo: si no, sigue en la lista de contactos pero
            // no hay nadie escuchando en su dirección y todo queda sin entregar.
            if (BuildConfig.DEBUG && TestPeer.exists(app)) {
                services.testPeer = TestPeer.create(app, keys)
            }
            serviciosListos = services
            return services
        }

        /**
         * Si este chat esta silenciado.
         *
         * **Fallo 75**: hasta el 2026-09-11 el campo `silenciado` solo lo leia
         * la interfaz --para pintar la marca y no contar los no leidos-- y el
         * camino de la notificacion no lo consultaba en ningun sitio. O sea que
         * silenciar un chat no silenciaba nada: seguia sonando la notificacion
         * igual. Una palabra que promete algo y no lo hace es motivo para
         * desinstalar, y con razon.
         *
         * Cubre 1:1, grupos y **canales**: el camino de los canales no pasa por
         * aqui sino por el tick del servicio y por `RetryWorker`, que consultan
         * el mismo campo con `sondearTodosDetallado`, porque un total agregado
         * no deja saber de que canal venia la novedad.
         *
         * Devuelve `false` si todavia no hay servicios: es preferible un aviso
         * de mas en el primer segundo de vida que tragarse mensajes por una
         * carrera de arranque.
         */
        private fun silenciado(servicios: PrivChatServices?, chatId: String): Boolean =
            servicios?.estadoChats?.de(chatId)?.silenciado == true

        fun loopbackAddress(peerId: String): String = "loopback://$peerId"

        /**
         * Borra TODO el estado local: identidad, prekeys, contactos,
         * conversaciones, adjuntos, peer de prueba y las claves del Keystore
         * que los protegían. Sin esas claves los ficheros que quedasen serían
         * ruido, pero se borran igualmente.
         *
         * El llamante debe haber cerrado los servicios antes.
         */
        /**
         * Borra todo. Hace E/S sobre varios MB: fuera del hilo principal.
         *
         * **Las claves primero.** No es cosmético: la clave del Keystore no es
         * exportable y vive en el TEE o en StrongBox, así que destruirla
         * convierte en ruido, en ese mismo instante, todo lo que queda en
         * disco: la base, la identidad, las prekeys y la semilla del servicio
         * onion. Si el proceso muere a mitad del borrado —el usuario cierra la
         * app, el sistema la mata—, lo que sobreviva ya no se puede descifrar.
         * Al revés, borrando ficheros primero, una interrupción deja la clave
         * viva junto a lo que no haya dado tiempo a borrar.
         *
         * Después se sobrescribe el contenedor. Ya es ruido, pero su tamaño y
         * su existencia siguen contando algo, y hay una cosa que **nunca**
         * estuvo cifrada y a la que el borrado de claves no le hace nada: la
         * copia en claro que se le deja a otra app para abrir un adjunto.
         *
         * Lo que esto no puede hacer es garantizar que las celdas físicas
         * queden limpias; ver [SecureDelete].
         */
        fun factoryReset(context: Context, trasLasClaves: () -> Unit = {}) {
            val app = context.applicationContext

            for (alias in KEY_ALIASES) KeystoreVault.deleteKey(alias)
            // Con las claves ya destruidas y antes del triturado, que con
            // muchos adjuntos tarda: lo que no debe quedar a medias si el
            // proceso muere (la apariencia y el color del icono, 21-11-2026).
            trasLasClaves()

            for (name in FILES + "pin_cambio.bin") {
                SecureDelete.wipe(File(app.filesDir, name))
                SecureDelete.wipe(File(app.filesDir, "$name.tmp"))
            }
            for (name in DIRECTORIES) SecureDelete.wipeDirectory(File(app.filesDir, name))
            // El temporal de una importación de mapa (y los apartados para
            // triturar): dice qué ciudad se importó (2.24.2).
            runCatching { MapasApp.borrarTemporales(app) }
            SecureDelete.wipeDirectory(File(app.cacheDir, TOR_CACHE_DIR))
            // Lo único en claro de todo el reset.
            Attachments.clearOutbox(app)
            // Y el buzon, que puede tener sobres sin abrir (1.25.0). Van
            // cifrados, pero el borrado total borra, no deja rastros cifrados.
            runCatching { RecepcionBloqueada.borrarTodo(app) }
            // La agenda (docs/diseno-calendario-notas.md §10.2): la alarma,
            // el fichero de horas y los avisos pintados. Nada que diga que
            // hubo una agenda.
            runCatching { es.secureaudit.privchat.service.AvisosAgenda.borrarTodo(app) }
            for (name in DATABASES) wipeDatabase(app, name)
            LoopbackNetwork.unregisterAll()
        }

        /**
         * El `-wal` y el `-shm` importan tanto como el `.db`: el write-ahead
         * log lleva las últimas páginas escritas, que son justo los mensajes
         * más recientes. `deleteDatabase` los borra, pero desenlazando; aquí se
         * sobrescriben antes y se le deja a él la limpieza de lo que quede.
         */
        private fun wipeDatabase(app: Context, name: String) {
            val db = app.getDatabasePath(name)
            for (sufijo in listOf("", "-wal", "-shm", "-journal", ".antes", ".antes.tmp")) {
                SecureDelete.wipe(File(db.parentFile, db.name + sufijo))
            }
            app.deleteDatabase(name)
        }

        private val FILES = listOf(
            "identity.bin",
            "prekeys.bin",
            "db_key.bin",
            "test_peer_identity.bin",
            "test_peer_prekeys.bin",
            TOR_HSID_FILE,
        )

        const val TOR_STATE_DIR = "tor_state"
        const val TOR_HSID_FILE = "tor_hsid.bin"
        const val TOR_CACHE_DIR = "tor_cache"

        // `monero`: el monedero entero (docs/diseno-monedero-monero.md §3.4). Tras
        // el pánico o el borrado, el dinero solo vuelve con la semilla.
        // `directos` va el primero (O298): es lo único de la lista que no queda inservible al destruir la clave del
        // aparato (va cifrado con la clave de lectura del canal), y `attachments` puede pesar gigas.
        // `modelos` (docs/diseno-traduccion-chats.md §11.3): los idiomas descargados. Los últimos: sin la clave no dicen
        // nada, pero pesan cientos de MB y sobrescribirlos no debe retrasar lo importante.
        private val DIRECTORIES = listOf(DIRECTOS_DIR, "attachments", "attachments_test_peer", TOR_STATE_DIR, "canales", MAPAS_DIR, es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA, MODELOS_DIR)

        /** Lo guardado de los directos de canal (fase 5): los segmentos cifrados que se sirven 24 h. El borrado de fábrica y el PIN de pánico los barren. */
        const val DIRECTOS_DIR = "directos"

        /** Los paquetes de idioma cifrados (docs/diseno-traduccion-chats.md §11.1); el borrado de fábrica y el PIN de pánico los barren. */
        const val MODELOS_DIR = es.secureaudit.p2pmsg.traduccion.GestorModelos.CARPETA

        /** Las teselas cifradas del mapa (docs/diseno-lugar-en-mapa.md §7.3); el borrado de fábrica y el PIN de pánico las barren. */
        const val MAPAS_DIR = "mapas"

        /** Ficheros que la capa de contenido reescribe al cambiar el PIN. */
        /**
         * Los logs internos de arti solo se encienden en una build depurable.
         *
         * No es prudencia de mas: cuentan a que repetidores se conecta el
         * usuario y a que direcciones onion resuelve. En un movil normal eso
         * acabaria en cualquier captura de logs o informe de errores.
         */
        private fun artiLogFilter(app: Context): String {
            val depurable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            return if (depurable) "info" else ""
        }

        /** Los ficheros criticos del cambio de PIN (los que existan). */
        internal fun ficherosCriticos(app: Context): List<File> = CONTENT_FILES.map { File(app.filesDir, it) }.filter { it.exists() }

        /** Adjuntos, canales y cada fuente de mapas: fichero a fichero. */
        internal fun directoriosCifrados(app: Context): List<File> {
            val out = ATTACHMENT_DIRS.map { File(app.filesDir, it) }.filter { it.isDirectory }.toMutableList()
            // Las teselas: la misma lista que usa el escritorio (2.24.1, un solo camino).
            out.addAll(es.secureaudit.p2pmsg.mapa.GestorMapas.directoriosDeTeselas(File(app.filesDir, MAPAS_DIR)))
            // Los paquetes de idioma, con la misma clave (docs/diseno-traduccion-chats.md §11.1).
            File(app.filesDir, MODELOS_DIR).takeIf { it.isDirectory }?.let { out.add(it) }
            return out
        }

        private fun rutasBases(app: Context): List<Pair<File, (CharArray) -> es.secureaudit.p2pmsg.storage.Almacen>> =
            DATABASES.map { nombre ->
                val ruta = app.getDatabasePath(nombre)
                ruta to { pass: CharArray -> AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, pass) }
            }

        /** La recuperacion del arranque (fallo 124): termina o deshace un cambio de PIN a medias. */
        internal fun recuperarCambioDePin(app: Context, pin: String?): Boolean {
            // Temporales de una escritura atomica cortada (el material, el
            // diario, los `.rewrap` de identidad, prekeys y monedero): material sellado
            // o recifrado huerfano que nadie va a leer. Se trituran, como en
            // el escritorio (2.24.1). Los `.rewrap` de los directorios los
            // tira la recuperacion del nucleo.
            for (n in TEMPORALES_ATOMICOS) {
                val f = File(app.filesDir, n)
                if (f.exists()) {
                    Log.i("PrivChatServices", "Temporal huerfano de una escritura cortada: $n")
                    SecureDelete.wipe(f)
                }
            }
            return CambioDePin.recuperar(clavesDe(app), ficherosCriticos(app), directoriosCifrados(app), rutasBases(app), pin) {
                Log.i("PrivChatServices", it)
            }
        }

        private val TEMPORALES_ATOMICOS = listOf("db_key.bin.tmp", "pin_cambio.bin.tmp") +
            listOf(
                "identity.bin", "prekeys.bin", "test_peer_identity.bin", "test_peer_prekeys.bin",
                "${es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA}/${es.secureaudit.p2pmsg.monero.AlmacenMonedero.CLAVE}",
            ).flatMap { listOf("$it.rewrap", "$it.tmp.rewrap") }

        private fun abreBase(ruta: File, passphrase: CharArray): Boolean = try {
            val a = AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, passphrase)
            try {
                SecureStorage.tocarEsquema(a)
                true
            } finally {
                runCatching { a.cerrar() }
            }
        } catch (e: Exception) {
            if (ClaveBaseDerivada.esClaveQueNoAbre(e)) false else throw e
        }

        /**
         * Abre la base o dice la verdad (fallo 124, §1.5.f y §7.9 del
         * diagnostico). Si la base no descifra con la clave del material:
         * primero se prueba la derivada sin PIN (un `disablePin` de la
         * 2.23.1 o anterior cortado tras el `rekey`: base sin PIN, material
         * con PIN), y si abre se recifra a la del material; si no,
         * [BaseIlegibleException], que la interfaz pinta como lo que es,
         * nunca como «PIN incorrecto».
         */
        private fun abrirBaseOEstadoRoto(app: Context, keys: DatabaseKey.Keys, pin: String?): SecureStorage {
            try {
                return abrirSecureStorage(app, "privchat.db", keys.databasePassphrase)
            } catch (e: Exception) {
                if (!ClaveBaseDerivada.esClaveQueNoAbre(e)) throw e
                val ruta = app.getDatabasePath("privchat.db")
                if (pin != null) {
                    val sinPin = runCatching { clavesDe(app).prepareWithoutPin() }.getOrNull()
                    if (sinPin != null) {
                        try {
                            if (abreBase(ruta, sinPin.databasePassphrase)) {
                                Log.w("PrivChatServices", "La base estaba con la derivada sin PIN y el material con PIN: se termina aquel quitar PIN al reves")
                                SecureStorage.borrarAuxiliares(ruta)
                                val a = AlmacenSqlcipherAndroid.abrir(ruta.absolutePath, sinPin.databasePassphrase)
                                try {
                                    a.cambiarPassphrase(keys.databasePassphrase)
                                } finally {
                                    a.cerrar()
                                }
                                return abrirSecureStorage(app, "privchat.db", keys.databasePassphrase)
                            }
                        } finally {
                            sinPin.borrar()
                        }
                    }
                }
                Log.e("PrivChatServices", "La identidad abre y la base no: estado roto (fallo 124)", e)
                throw BaseIlegibleException(conPin = pin != null, cause = e)
            }
        }

        private fun sello(): String {
            val c = java.util.Calendar.getInstance()
            return String.format(
                java.util.Locale.ROOT, "%04d%02d%02d-%02d%02d%02d",
                c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH),
                c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND),
            )
        }

        /**
         * Aparta la base ilegible (no la borra: §7.9): `privchat.db` y sus
         * auxiliares pasan a `privchat.db.ilegible-<fecha>`. La identidad,
         * las prekeys, la direccion, el material y los adjuntos se quedan.
         * Devuelve el nombre al que se aparto, o null si no habia base.
         */
        fun apartarBase(context: Context): String? {
            val app = context.applicationContext
            val ruta = app.getDatabasePath("privchat.db")
            if (!ruta.exists()) return null
            val destino = File(ruta.parentFile, ruta.name + ".ilegible-" + sello())
            for (sufijo in listOf("-wal", "-shm", "-journal")) {
                val f = File(ruta.parentFile, ruta.name + sufijo)
                if (f.exists()) f.renameTo(File(destino.path + sufijo))
            }
            if (!ruta.renameTo(destino)) throw java.io.IOException("No se pudo apartar la base")
            Log.w("PrivChatServices", "Base apartada a ${destino.name}")
            return destino.name
        }

        /**
         * Para restaurar una copia hace falta un telefono «sin identidad»:
         * se aparta TODO (base, identidad, prekeys, material, semilla del
         * onion y los del peer de prueba) a `ilegible-<fecha>/` en `filesDir`,
         * sin borrar nada. La copia trae su propia identidad y su material.
         */
        fun apartarParaRestaurar(context: Context): String {
            val app = context.applicationContext
            apartarBase(app)
            val carpeta = File(app.filesDir, "ilegible-" + sello()).also { it.mkdirs() }
            for (nombre in FILES + "pin_cambio.bin") {
                val f = File(app.filesDir, nombre)
                if (f.exists() && !f.renameTo(File(carpeta, nombre))) throw java.io.IOException("No se pudo apartar $nombre")
            }
            Log.w("PrivChatServices", "Identidad y material apartados a ${carpeta.name}")
            return carpeta.name
        }

        private val CONTENT_FILES = listOf(
            "identity.bin",
            "prekeys.bin",
            "test_peer_identity.bin",
            "test_peer_prekeys.bin",
            // TOR_HSID_FILE ya NO va aqui (1.25.0): su clave sale del secreto
            // de dispositivo, no del PIN, para que el telefono siga publicando
            // su direccion aunque el almacen este cerrado. Recifrarlo con la
            // clave de contenido lo dejaria ilegible en modo buzon.
            // La contraseña de los ficheros de wallet2, con la capa de contenido
            // (docs/diseno-monedero-monero.md §3.1). La carpeta `monero` NO va en
            // los directorios cifrados: wallet2 cifra sus ficheros con esa
            // contraseña y no llevan la capa; ponérsela los dejaría ilegibles.
            "${es.secureaudit.p2pmsg.monero.AlmacenMonedero.CARPETA}/${es.secureaudit.p2pmsg.monero.AlmacenMonedero.CLAVE}",
        )

        // "canales" guarda los ficheros sellados de cada canal propio (semilla
        // onion, privada de firma, clave de lectura): se recifran con el PIN
        // como los adjuntos, o cambiar el PIN dejaria los canales ilegibles.
        private val ATTACHMENT_DIRS = listOf("attachments", "attachments_test_peer", "canales")

        private val DATABASES = listOf("privchat.db", "test_peer.db")

        private val KEY_ALIASES = listOf(
            "privchat_identity_master_v1",
            "privchat_prekeys_master_v1",
            "privchat_db_master_v1",
            "privchat_test_peer_identity_v1",
            "privchat_test_peer_prekeys_v1",
        )
    }
}
