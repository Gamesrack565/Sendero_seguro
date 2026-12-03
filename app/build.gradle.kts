import java.net.URI
import java.util.Properties
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.escom.sendero_seguro"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.escom.sendero_seguro"
        minSdk = 26 // Android 8.0 (RNF14, dispositivo.android_api >= 26)
        targetSdk = 37
        versionCode = 3
        versionName = "0.3.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SMS_GATEWAY_NUMBER", "\"\"")

        // Push (RF-9, A-13): los mismos recursos que generaría el plugin de Google Services, leídos de
        // google-services.json. Con ellos Firebase se inicializa solo al abrir la app.
        val googleServices = rootProject.file("app/google-services.json")
        if (googleServices.isFile) {
            @Suppress("UNCHECKED_CAST")
            val gs = groovy.json.JsonSlurper().parse(googleServices) as Map<String, Any?>
            val proyecto = gs["project_info"] as Map<String, Any?>
            val cliente = (gs["client"] as List<Map<String, Any?>>).first {
                ((it["client_info"] as Map<String, Any?>)["android_client_info"] as Map<String, Any?>)["package_name"] == applicationId
            }
            val appId = (cliente["client_info"] as Map<String, Any?>)["mobilesdk_app_id"] as String
            val apiKey = ((cliente["api_key"] as List<Map<String, Any?>>).first())["current_key"] as String
            resValue("string", "google_app_id", appId)
            resValue("string", "google_api_key", apiKey)
            resValue("string", "gcm_defaultSenderId", proyecto["project_number"] as String)
            resValue("string", "project_id", proyecto["project_id"] as String)
            (proyecto["storage_bucket"] as String?)?.let { resValue("string", "google_storage_bucket", it) }
        }
    }

    // URL del backend (Ktor, Módulo 4):
    // - debug: 10.0.2.2 funciona en emuladores; en teléfono físico senderoApiUrl se lee de local.properties.
    // - release: el servidor en la nube (Azure).
    // Para un teléfono físico: .\gradlew.bat :app:installDebug -PsenderoApiUrl=http://<IP-PC>:8080/api/v1/
    val urlLocal = "http://10.0.2.2:8080/api/v1/"
    val propiedadesLocales = Properties().apply {
        val archivo = rootProject.file("local.properties")
        if (archivo.isFile) archivo.inputStream().use { load(it) }
    }
    val urlLocalTelefono = propiedadesLocales.getProperty("senderoApiUrl")
    val urlNube = "https://sendero-seguro-bse3efh5ddexczcx.mexicocentral-01.azurewebsites.net/api/v1/"
    val urlForzada = providers.gradleProperty("senderoApiUrl").orNull

    // Firma del APK release. La llave y su contraseña viven fuera del repo y se leen de local.properties
    // (senderoFirmaArchivo, senderoFirmaAlias, senderoFirmaClave). Sin ellas el release sale sin firmar.
    val firmaArchivo = propiedadesLocales.getProperty("senderoFirmaArchivo")?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        if (firmaArchivo != null) {
            create("release") {
                storeFile = firmaArchivo
                storePassword = propiedadesLocales.getProperty("senderoFirmaClave")
                keyAlias = propiedadesLocales.getProperty("senderoFirmaAlias")
                keyPassword = propiedadesLocales.getProperty("senderoFirmaClave")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"${urlForzada ?: urlLocalTelefono ?: urlLocal}\"")
            val smsGatewayNumber = providers.gradleProperty("senderoSmsGatewayNumber").orNull.orEmpty()
            require(smsGatewayNumber.isBlank() || Regex("\\+?[0-9]{10,15}").matches(smsGatewayNumber)) {
                "senderoSmsGatewayNumber debe tener de 10 a 15 dígitos, opcionalmente con + inicial"
            }
            buildConfigField("String", "SMS_GATEWAY_NUMBER", "\"$smsGatewayNumber\"")
        }
        release {
            if (firmaArchivo != null) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "API_BASE_URL", "\"${urlForzada ?: urlNube}\"")
            // Teléfono con SMSGate que recibe las alertas por SMS cuando no hay internet ni malla y las pasa al
            // servidor de Azure. Se puede cambiar con -PsenderoSmsGatewayNumber=… sin tocar el código.
            val smsPasarela = providers.gradleProperty("senderoSmsGatewayNumber").orNull?.takeIf { it.isNotBlank() } ?: "+525670114154"
            require(Regex("\\+?[0-9]{10,15}").matches(smsPasarela)) { "senderoSmsGatewayNumber debe tener de 10 a 15 dígitos" }
            buildConfigField("String", "SMS_GATEWAY_NUMBER", "\"$smsPasarela\"")
            optimization {
                enable = false
            }
        }
    }
    // Un APK por tipo de procesador: cada teléfono baja solo sus bibliotecas nativas (MapLibre y Vosk pesan ~20 MB por
    // tipo). arm64-v8a es el de casi todos los teléfonos actuales; x86_64 es el del emulador. El universal se conserva
    // para quien no sepa cuál elegir, sin x86 de 32 bits ni MIPS, que ya no usa ningún teléfono.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    // Pruebas unitarias en la PC: las clases de Android (Log, Looper, Handler) responden vacío en vez de tronar.
    // Lo necesitan las pruebas del Módulo 2, que crean GestorMalla y GestorCaminataSegura fuera del teléfono.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // --- Push con Firebase Cloud Messaging (RF-9, A-13)
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    // --- Módulo 1 (identidad)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.maplibre.android)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    // --- Módulo 2 (emergencias): mapa
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // --- Módulo 2 (emergencias): voz a texto en el teléfono, sin internet (A-06). El modelo en español se descarga
    // en la primera compilación (tarea descargarModeloVoz) y viaja en los assets del APK.
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
// ---------------------------------------------------------------- Modelo de voz Vosk (español, ~40 MB)
// Se descarga una sola vez a .modelos/ (fuera de git) y se copia a los assets como model-es/.
// La app lo descomprime en el teléfono la primera vez que se usa el dictado sin internet.
abstract class DescargarModeloVoz : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val nombreModelo: Property<String>
    @get:Internal abstract val cache: RegularFileProperty
    @get:OutputDirectory abstract val salida: DirectoryProperty

    @TaskAction
    fun ejecutar() {
        val zip = cache.get().asFile
        if (!zip.isFile) {
            zip.parentFile.mkdirs()
            logger.lifecycle("Descargando modelo de voz ${nombreModelo.get()} (~40 MB)…")
            val parcial = File(zip.parentFile, zip.name + ".parcial")
            URI(url.get()).toURL().openStream().use { entrada -> parcial.outputStream().use { entrada.copyTo(it) } }
            parcial.renameTo(zip)
        }
        val destino = salida.get().asFile.resolve("model-es")
        destino.deleteRecursively()
        destino.mkdirs()
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            generateSequence { z.nextEntry }.forEach { e ->
                // Quita la carpeta raíz del zip (vosk-model-small-es-0.42/…).
                val relativa = e.name.substringAfter('/', "")
                if (relativa.isEmpty()) return@forEach
                val archivo = destino.resolve(relativa)
                require(archivo.canonicalPath.startsWith(destino.canonicalPath)) { "Ruta inválida en el zip: ${e.name}" }
                if (e.isDirectory) archivo.mkdirs() else {
                    archivo.parentFile.mkdirs()
                    archivo.outputStream().use { z.copyTo(it) }
                }
            }
        }
        // StorageService.unpack compara este archivo para saber si ya descomprimió esta versión en el teléfono.
        destino.resolve("uuid").writeText(nombreModelo.get())
    }
}

val descargarModeloVoz = tasks.register<DescargarModeloVoz>("descargarModeloVoz") {
    nombreModelo.set("vosk-model-small-es-0.42")
    url.set("https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip")
    cache.set(rootProject.layout.projectDirectory.file(".modelos/vosk-model-small-es-0.42.zip"))
    salida.set(layout.buildDirectory.dir("generated/modeloVoz"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(descargarModeloVoz, DescargarModeloVoz::salida)
    }
}
