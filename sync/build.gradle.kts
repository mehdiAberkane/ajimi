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

// Règles d'accès (AJI-70) et transport Firebase (AJI-71) : ces tests parlent à l'émulateur Firestore, que lance
//   tools/firestore-emulator.sh ./gradlew :sync:firestoreTest
val firestoreTests = listOf("FirestoreRulesTest", "FirebaseSyncBackendTest", "FirebaseNotebookTest").map { "app/ajimi/sync/firebase/$it*" }

tasks.test { exclude(firestoreTests) }

tasks.register<Test>("firestoreTest") {
    group = "verification"
    description = "Teste les règles d'accès et la synchro Firebase sur l'émulateur Firestore."
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    include(firestoreTests)
    // Le résultat dépend de l'émulateur et de ses règles : jamais repris d'une exécution précédente.
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}

// La couverture compte aussi ces tests s'ils ont tourné avant (AJI-71) : c'est l'émulateur qui éprouve le transport Firebase.
tasks.jacocoTestReport {
    mustRunAfter("firestoreTest")
    executionData.setFrom(fileTree(layout.buildDirectory.dir("jacoco")) { include("*.exec") })
}
