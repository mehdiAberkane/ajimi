// Synchro : Kotlin pur, sans Android. Le reste de l'app ne la voit qu'à travers SyncBackend.
// Le transport (dossier partagé en V1, serveur ensuite) est une implémentation de cette interface.
plugins {
    jacoco
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Règles d'accès Firebase (AJI-70) : ces tests parlent à l'émulateur Firestore, que lance
//   tools/firestore-emulator.sh ./gradlew :sync:firestoreTest
val firestoreTests = "app/ajimi/sync/firebase/**"

tasks.test { exclude(firestoreTests) }

tasks.register<Test>("firestoreTest") {
    group = "verification"
    description = "Teste les règles d'accès Firebase sur l'émulateur Firestore."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include(firestoreTests)
    // Le résultat dépend de l'émulateur et de ses règles : jamais repris d'une exécution précédente.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}
