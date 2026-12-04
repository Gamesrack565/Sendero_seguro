plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
    // Arma el .jar único que se sube a Azure (buildFatJar). Va aquí y no en libs.versions.toml porque solo lo usa el servidor.
    id("io.ktor.plugin") version "3.6.0"
}

group = "com.senderoseguro"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("com.senderoseguro.server.ApplicationKt")
}

dependencies {
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.compression)
    implementation(libs.ktor.server.caching.headers)

    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.logback)
    // PDF de las estadísticas (P13). Va aquí y no en libs.versions.toml porque solo lo usa el servidor.
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    // Argon2id para las contraseñas (P1) y lectura de los hash bcrypt de las cuentas de prueba.
    implementation("org.bouncycastle:bcprov-jdk18on:1.84")

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(platform(libs.junit.bom))
    testRuntimeOnly(libs.junit.platform.launcher)
}

ktor {
    fatJar {
        archiveFileName.set("sendero-seguro-server.jar")
    }
}

// La consola web (W-01 a W-10) va dentro del jar y el servidor la entrega en «/». Se compila solo al armar el jar.
val consolaWeb by tasks.registering(Exec::class) {
    val web = rootProject.layout.projectDirectory.dir("web")
    workingDir = web.asFile
    // En Windows npm es npm.cmd.
    val npm = if (System.getProperty("os.name").lowercase().contains("windows")) "npm.cmd" else "npm"
    commandLine(npm, "run", "build:consola")
    inputs.dir(web.dir("src"))
    inputs.files(web.file("package.json"), web.file("vite.config.ts"), web.file(".env.consola"), web.file("index.html"))
    inputs.dir(web.dir("public"))
    outputs.dir(web.dir("dist-consola"))
}

tasks.named<Jar>("shadowJar") {
    dependsOn(consolaWeb)
    from(rootProject.layout.projectDirectory.dir("web/dist-consola")) { into("consola") }
}

tasks.test {
    useJUnitPlatform()
}
