// Serveur de synchro auto-hébergé (AJI-20) : une petite API Ktor + SQLite, lancée par le propriétaire
// du carnet sur sa machine. Il ne lit pas le contenu du journal : il le range, le rend, et vérifie
// que chaque membre n'écrit qu'en son nom, dans son carnet.
plugins {
    jacoco
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("app.ajimi.server.MainKt")
    applicationName = "ajimi-server"
}

dependencies {
    implementation(project(":sync"))
    implementation(project(":domain"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqlite.jdbc)
    runtimeOnly(libs.slf4j.simple)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
}

// Versions exactes livrées dans le serveur, notées par la CI pour OSV-Scanner (voir app/build.gradle.kts).
if (providers.gradleProperty("ajimi.lock").isPresent) {
    configurations.matching { it.name == "runtimeClasspath" }
        .configureEach { resolutionStrategy.activateDependencyLocking() }
}
