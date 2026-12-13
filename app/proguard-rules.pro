# Reglas de R8 para PrivChat.
#
# Todo lo que hay aquí protege código al que se llega **por nombre**, no por
# una referencia que R8 pueda seguir. Ese es el patrón peligroso: R8 renombra o
# borra la clase, la compilación sigue verde, y el fallo aparece al ejecutar.

# ---------------------------------------------------------------------------
# Frontera JNI con arti
# ---------------------------------------------------------------------------
# La parte nativa exporta símbolos con el nombre completo de la clase y del
# método (Java_es_secureaudit_p2pmsg_transport_ArtiNative_nativeStart). Si R8
# renombra cualquiera de los dos, el enlazado JNI no encuentra nada y la app se
# queda sin transporte Tor.
-keep class es.secureaudit.p2pmsg.transport.ArtiNative { *; }

# Monero (docs/diseno-monedero-monero.md §2.1): los `native` de MoneroNativo y
# el transporte, cuyo metodo `peticion(String,String,byte[],int,int)` la JNI
# busca POR NOMBRE (monero-jni/src/jni.cpp). Sin esto R8 lo renombraria y cada
# peticion al nodo fallaria en silencio.
-keep class es.secureaudit.p2pmsg.monero.MoneroNativo { *; }
-keep interface es.secureaudit.p2pmsg.monero.MoneroNativo$Transporte { *; }
-keep class * implements es.secureaudit.p2pmsg.monero.MoneroNativo$Transporte { *; }

# Rust llama de vuelta a estos métodos por nombre y firma (call_method con
# "onStatus" / "onMessage"). Renombrarlos rompe la recepción de mensajes.
-keep interface es.secureaudit.p2pmsg.transport.ArtiCallback { *; }
-keep class * implements es.secureaudit.p2pmsg.transport.ArtiCallback { *; }

# ---------------------------------------------------------------------------
# SQLCipher
# ---------------------------------------------------------------------------
# Tiene su propia capa JNI y registra métodos nativos por nombre; además
# instancia clases desde C. Sin esto la base de datos no abre.
-keep class net.zetetic.database.** { *; }
-keep class net.zetetic.** { *; }
-dontwarn net.zetetic.**

# ---------------------------------------------------------------------------
# BouncyCastle
# ---------------------------------------------------------------------------
# El proveedor JCA se resuelve por nombre de clase y los algoritmos se
# registran en tablas de cadenas: Argon2id, ChaCha20-Poly1305, Ed25519 y X25519
# dejan de existir si R8 los poda por "no usados".
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# ---------------------------------------------------------------------------
# WorkManager
# ---------------------------------------------------------------------------
# WorkManager guarda el nombre de la clase del Worker en su base y la
# instancia por reflexión al despertarse. Si R8 la renombra, la red de
# seguridad de los reintentos deja de existir en silencio.
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }

# Room, que WorkManager usa por dentro, genera clases `..._Impl` y las
# instancia por reflexion con su constructor sin argumentos. R8 lo borra por
# "no usado" y la app **no arranca**: revienta al crear el InitializationProvider
# de androidx.startup, antes de la primera pantalla.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.**

# ---------------------------------------------------------------------------
# Servicio en primer plano
# ---------------------------------------------------------------------------
# El sistema lo arranca por el nombre declarado en el manifiesto.
-keep class es.secureaudit.privchat.service.PrivChatService { *; }

# `Service.onTimeout(int, int)` solo existe en API 36; en compilaciones contra
# APIs anteriores R8 avisa de que sobrescribe algo que no ve.
-dontwarn android.app.Service

# ---------------------------------------------------------------------------
# ZXing
# ---------------------------------------------------------------------------
-dontwarn com.google.zxing.**

# ---------------------------------------------------------------------------
# Registro (auditoria 2026-09, M-2)
# Las llamadas a Log.v/d/i desaparecen del dex de release: SumideroLogcat ya
# las filtra en tiempo de ejecucion, y esto quita ademas las cadenas. Se
# comprueba sobre el APK (implementacion.md §9).
# ---------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
# Y las llamadas del nucleo, que pasan por Registro (un object de Kotlin:
# metodos de instancia sobre Registro.INSTANCE). Sin esta regla las cadenas
# «Entregado … B en … ms» seguian en el dex aunque SumideroLogcat no las
# escribiera. Comprobado sobre el APK: implementacion.md §9.
-assumenosideeffects class es.secureaudit.p2pmsg.Registro {
    public void d(...);
    public void i(...);
}

# La reserva del punto de acceso de «Crear red aquí» (fallo 86): si R8 quita el
# campo, nadie sujeta la reserva, el recolector se la lleva y su finalizador
# apaga la red a los pocos segundos. Se fija aunque hoy ya se lea.
-keepclassmembers class es.secureaudit.privchat.cerca.EnPersona {
    private android.net.wifi.WifiManager$LocalOnlyHotspotReservation reservaRed;
}

# Fallo 124 (docs/diagnostico-fluidez-calculadora.md §1.5.e): «Algo fallo
# (cr4)» no le dice nada a nadie. Los nombres de las excepciones propias
# sobreviven a R8; el resto del codigo se ofusca igual.
-keepnames class es.secureaudit.** extends java.lang.Throwable

# Traducción en el aparato (docs/diseno-traduccion-chats.md): los `native` de
# TraductorNativo los enlaza la JNI por nombre (traductor-jni/src/jni.cpp).
-keep class es.secureaudit.p2pmsg.traduccion.TraductorNativo { *; }
# Lo mismo para la transcripción de notas de voz (voz-jni/src/jni.cpp).
-keep class es.secureaudit.p2pmsg.traduccion.VozNativa { *; }
# Y para «Escuchar la traducción» (habla-jni/src/jni.cpp).
-keep class es.secureaudit.p2pmsg.traduccion.HablaNativa { *; }
