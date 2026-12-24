import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** `-PsinMonedero`: el APK sin el monedero de Monero (implementacion.md §4.197). */
val sinMonedero = providers.gradleProperty("sinMonedero").isPresent

android {
    namespace = "es.secureaudit.privchat"
    // CameraX 1.6 exige compilar contra API 36+, de ahi compileSdk por encima
    // de targetSdk.
    compileSdk = 37

    defaultConfig {
        applicationId = "es.secureaudit.privchat"
        minSdk = 30
        // Subido a 36 (Android 16) el 30 ago 2026 para cumplir el plazo de
        // Play Console (actualizaciones rechazadas a partir del 31 ago sin
        // esto). Se usa a diario en un movil real con Android 16, asi que el
        // funcionamiento general esta comprobado — pero sin la verificacion
        // sistematica que si se hizo para el salto anterior (a 35: retroceso
        // predictivo comprobado con dumpsys y CoreBackPreview, ver
        // implementacion.md §7). Si algo especifico de Android 16 cambia
        // comportamiento en tiempo de ejecucion, no esta descartado.
        targetSdk = 36
        versionCode = 112
        versionName = "2.37.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // La variante sin el monedero de Monero (implementacion.md §4.197): solo
        // con `-PsinMonedero`, para los sitios que pasan el APK por antivirus y
        // rechazan cualquier aviso (Softonic). No lleva libprivchat_monero.so y
        // Ajustes no enseña el grupo. Sin la propiedad, todo sale como siempre.
        buildConfigField("boolean", "MONEDERO", (!sinMonedero).toString())
    }

    /**
     * Firma de release.
     *
     * Si existe `keystore.properties` en la raiz —fuera del control de
     * versiones— se usa esa clave. Si no, se firma con la de depuracion, que
     * permite **probar** un release en un dispositivo real. Un APK firmado asi
     * no vale para distribuir: esa clave la tiene cualquiera que instale el
     * SDK, y Play lo rechaza. Es justo lo que hace falta para probar y justo lo
     * que no se puede publicar.
     */
    val propiedadesFirma = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }

    signingConfigs {
        create("release") {
            if (propiedadesFirma != null) {
                storeFile = rootProject.file(propiedadesFirma.getProperty("storeFile"))
                storePassword = propiedadesFirma.getProperty("storePassword")
                keyAlias = propiedadesFirma.getProperty("keyAlias")
                keyPassword = propiedadesFirma.getProperty("keyPassword")
            } else {
                val depuracion = getByName("debug")
                storeFile = depuracion.storeFile
                storePassword = depuracion.storePassword
                keyAlias = depuracion.keyAlias
                keyPassword = depuracion.keyPassword
            }
        }
    }

    /**
     * Las librerias nativas se **extraen** al instalar.
     *
     * Es la unica forma de que Android permita **ejecutar** el transporte
     * conectable: desde API 29 una app no puede ejecutar nada de su directorio
     * de datos, y el unico sitio del que si puede es `nativeLibraryDir`, que
     * solo se rellena si las librerias se extraen. De ahi que `liblyrebird.so`
     * viaje en jniLibs aunque sea un ejecutable — el truco de Orbot.
     */
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // De onnxruntime solo hace falta el motor, y solo donde hay voz
            // sintetica (arm64 y x86_64): fuera su puente de Java y los 32 bits.
            excludes += listOf(
                "**/libonnxruntime4j_jni.so",
                "lib/armeabi-v7a/libonnxruntime.so",
                "lib/x86/libonnxruntime.so",
            )
            if (sinMonedero) excludes += "**/libprivchat_monero.so"
        }
    }

    // Fuera del APK el bloque con la lista de dependencias cifrada para Google:
    // nadie mas puede leerlo y F-Droid no lo admite (docs/diseno-fdroid.md, C2).
    // El paquete de Play (AAB) lo sigue llevando.
    dependenciesInfo {
        includeInApk = false
    }

    buildTypes {
        release {
            // R8 activado. Las reglas de `keep` estan en proguard-rules.pro y
            // no son opcionales: hay JNI que busca clases por nombre y un
            // Worker que WorkManager instancia por reflexion. Sin ellas la app
            // compila igual y **falla al ejecutarse**, que es el peor modo de
            // fallo posible.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
            // Sin el dato de git: cambiaria segun desde donde se construya
            // (docs/diseno-fdroid.md, C3).
            vcsInfo.include = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        // Necesario para BuildConfig.DEBUG: el peer de prueba se compila solo
        // en debug y R8 elimina su rama entera en release.
        buildConfig = true
        compose = true
    }
}

/**
 * Reconstruye la libreria nativa de arti y la deja en jniLibs.
 *
 * A proposito NO cuelga de assembleDebug: la .so se compila una vez y
 * quien no toque el transporte no necesita tener Rust y el NDK instalados.
 * Requiere ANDROID_NDK_HOME y cargo-ndk (ver arti-jni/README.md).
 */
tasks.register<Exec>("buildArti") {
    group = "build"
    description = "Compila arti-jni con cargo-ndk y actualiza app/src/main/jniLibs"
    workingDir = rootProject.file("arti-jni")
    commandLine(
        "cargo", "ndk",
        "-t", "x86_64",
        "-t", "arm64-v8a",
        // armeabi-v7a para los moviles de 32 bits que siguen en circulacion.
        "-t", "armeabi-v7a",
        "-P", "33",
        "-o", rootProject.file("app/src/main/jniLibs").absolutePath,
        "build", "--release",
    )
}

/**
 * Reconstruye la biblioteca Codec2 (docs/diseno-codec2-voip.md §2) y la deja en
 * jniLibs. Como `buildArti`, NO cuelga de assembleDebug, y requiere ANDROID_NDK_HOME y cargo-ndk. El códec es el puerto
 * Rust `codec2` bajo MIT (sin problema de licencia en ninguna tienda, §7).
 */
tasks.register<Exec>("buildCodec2") {
    group = "build"
    description = "Compila codec2-jni con cargo-ndk y actualiza app/src/main/jniLibs"
    workingDir = rootProject.file("codec2-jni")
    commandLine(
        "cargo", "ndk",
        "-t", "x86_64",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-P", "33",
        "-o", rootProject.file("app/src/main/jniLibs").absolutePath,
        "build", "--release",
    )
}

/**
 * Recompila el transporte conectable y lo deja en jniLibs.
 *
 * `liblyrebird.so` es el lyrebird del Tor Project compilado en Go: trae obfs4,
 * snowflake, meek_lite y webtunnel. No hay implementacion en Rust puro, asi que
 * arti lo lanza como proceso externo por el protocolo PT.
 *
 * Version fijada por commit. Con `-trimpath -buildvcs=false` el binario es
 * reproducible byte a byte: cualquiera puede rehacerlo y comprobar que sale de
 * ese commit.
 *
 * Como `buildArti`, NO cuelga de assembleDebug: el binario se compila una vez y quien
 * no toque los transportes no necesita Go.
 */
val lyrebirdCommit = "fc105a0"

tasks.register("buildLyrebird") {
    group = "build"
    description = "Compila lyrebird (Go) con CGO y actualiza app/src/main/jniLibs"
    doLast {
        val trabajo = layout.buildDirectory.dir("lyrebird-src").get().asFile
        if (!File(trabajo, ".git").exists()) {
            trabajo.mkdirs()
            ejec("git", "clone", "https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird.git", ".", cwd = trabajo)
        }
        ejec("git", "fetch", "--depth", "50", "origin", cwd = trabajo)
        ejec("git", "checkout", lyrebirdCommit, cwd = trabajo)

        // El compilador C del NDK, por el que pasa CGO.
        val ndk = System.getenv("ANDROID_NDK_HOME")
            ?: throw GradleException("Falta ANDROID_NDK_HOME para compilar lyrebird")
        val host = if (System.getProperty("os.name").startsWith("Windows", true)) "windows-x86_64" else "linux-x86_64"
        val bin = File("$ndk/toolchains/llvm/prebuilt/$host/bin")
        val ext = if (host.startsWith("windows")) ".cmd" else ""
        // Los compiladores del NDK de la API 33. No es la minSdk del proyecto,
        // que es 30 (arriba, en defaultConfig).
        val cc = mapOf(
            "arm64" to "aarch64-linux-android33-clang",
            "arm" to "armv7a-linux-androideabi33-clang",
            "amd64" to "x86_64-linux-android33-clang",
        )

        // CGO_ENABLED=1 y GOOS=android, NO el binario estatico de linux. Es lo
        // que hace que snowflake funcione: sin esto, el resolvedor de Go puro no
        // encuentra /etc/resolv.conf (que en Android no existe), cae a
        // 127.0.0.1:53 y toda resolucion DNS falla con "connection refused". Se
        // vio en el fallo 53: snowflake creaba la oferta y nunca alcanzaba el
        // broker. Con CGO, Go usa el resolvedor del sistema (bionic) y resuelve.
        //
        // -checklinkname=0: la dependencia `wlynxg/anet` de snowflake accede a un
        // simbolo interno de `net` con go:linkname, que Go 1.24+ bloquea por
        // defecto. Sin esto no enlaza.
        //
        // -extldflags con max-page-size=16384: los segmentos LOAD alineados a
        // 16 KB, que es lo que exige un dispositivo con paginas de 16 KB (los
        // Pixel recientes) para ejecutar el binario, y lo que Play Console
        // comprueba en todo ELF del APK (aviso de 2026-09). El clang del NDK
        // r27 solo lo pone por defecto cuando compila via CMake/ndk-build; Go
        // lo invoca directo, asi que hay que decirselo. libprivchat_arti.so no
        // lo necesita: cargo-ndk ya alinea a 0x4000.
        listOf(
            Triple("arm64", "arm64-v8a", cc["arm64"]!!),
            Triple("arm", "armeabi-v7a", cc["arm"]!!),
            Triple("amd64", "x86_64", cc["amd64"]!!),
        ).forEach { (goarch, abi, compiler) ->
            val salida = rootProject.file("app/src/main/jniLibs/$abi/liblyrebird.so")
            ejec(
                "go", "build", "-trimpath", "-buildvcs=false",
                "-ldflags=-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384",
                "-o", salida.absolutePath, "./cmd/lyrebird",
                cwd = trabajo,
                env = mapOf(
                    "CGO_ENABLED" to "1",
                    "GOOS" to "android",
                    "GOARCH" to goarch,
                    "CC" to File(bin, "$compiler$ext").absolutePath,
                ),
            )
            logger.lifecycle("lyrebird $abi: ${salida.length()} bytes")
        }
    }
}

fun ejec(vararg orden: String, cwd: File, env: Map<String, String> = emptyMap()) {
    val pb = ProcessBuilder(*orden).directory(cwd).redirectErrorStream(true)
    pb.environment().putAll(env)
    val proceso = pb.start()
    val salida = proceso.inputStream.bufferedReader().readText()
    if (proceso.waitFor() != 0) {
        val resumen = orden.joinToString(" ")
        throw GradleException("Fallo $resumen:" + System.lineSeparator() + salida)
    }
}

// Utilidad de desarrollo: reenvia -PqrFixtureDir=<ruta> al JVM de los tests
// para que QrFixtureDump pueda escribir un QR de invitacion con el que probar
// el escaner. Sin la propiedad, ese test no hace nada.
tasks.withType<Test>().configureEach {

    (project.findProperty("qrFixtureDir") as String?)?.let {
        systemProperty("privchat.qrFixtureDir", it)
    }
    // Igual, para la medicion de capacidad del QR (QrCapacityMeasurement):
    // -PqrCapacity=1. Imprime una tabla, asi que ahi si interesa ver el stdout
    // del JVM de los tests, que Gradle se traga por defecto.
    (project.findProperty("qrSizes") as String?)?.let {
        systemProperty("privchat.qrSizes", it)
        testLogging { showStandardStreams = true }
        outputs.upToDateWhen { false }
    }
    (project.findProperty("qrBytes") as String?)?.let {
        systemProperty("privchat.qrBytes", it)
        testLogging { showStandardStreams = true }
        outputs.upToDateWhen { false }
    }
    (project.findProperty("qrFixture") as String?)?.let {
        systemProperty("privchat.qrFixture", it)
        testLogging { showStandardStreams = true }
        outputs.upToDateWhen { false }
    }
    (project.findProperty("qrCapacity") as String?)?.let {
        systemProperty("privchat.qrCapacity", it)
        testLogging { showStandardStreams = true }
        outputs.upToDateWhen { false }
    }
    // Traza forense de la auditoria (WireForensics): -Pforensics=1. Vuelca los
    // bytes reales de una invitacion y de varios sobres para poder mirar que ve
    // un observador en cada punto de la cadena.
    (project.findProperty("forensics") as String?)?.let {
        systemProperty("privchat.forensics", it)
        testLogging { showStandardStreams = true }
        outputs.upToDateWhen { false }
    }
}

dependencies {
    // El protocolo y el motor, sin Android (docs/diseno-bots.md §4). La app
    // pone las implementaciones de Sellado (Keystore), Almacen (sqlcipher-
    // android) y Registro (logcat).
    implementation(project(":nucleo"))
    // Opus en Java puro para las llamadas (docs/diseno-videollamadas.md §15.4):
    // el mismo códec y los mismos bytes que el escritorio, sin depender del
    // codificador de cada fabricante. BSD-3.
    implementation("io.github.jaredmdobson:concentus:1.0.2")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // sqlcipher-android y no el viejo android-database-sqlcipher: aquel se
    // quedo en 4.5.4, con las .so alineadas a 4 KB, y en un dispositivo de
    // paginas de 16 KB —los Pixel recientes— la libreria no carga y la app se
    // queda sin base. Pide androidx.sqlite como dependencia propia.
    implementation(libs.sqlcipher)
    implementation(libs.androidx.sqlite)
    implementation(libs.bouncycastle)
    implementation(libs.androidx.work.runtime)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // Videomensajes (fase 3 multimedia): el caso de uso VideoCapture/Recorder
    // vive en su propio artefacto de CameraX.
    implementation(libs.androidx.camera.video)
    // Solo para forzar la resolucion: CameraX arrastra fragment 1.1.0
    // (obsoleta segun Play Console) via appcompat 1.1.0. Ver libs.versions.toml.
    implementation(libs.androidx.fragment)
    implementation(libs.onnxruntime.android)
    testImplementation(libs.junit)
    // org.json de verdad para los tests JVM. El android.jar de pruebas trae
    // stubs que lanzan al llamarlos, asi que sin esto no se puede probar nada
    // que serialice con JSONObject -- y ahi vive el estado del ratchet, que es
    // justo lo que mas falta hace probar.
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
