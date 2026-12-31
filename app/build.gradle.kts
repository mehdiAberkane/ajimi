plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
}

// La version vient du tag de release (-Pajimi.version=X.Y.Z) ; versionCode = X*10000 + Y*100 + Z,
// la même formule que latest.json, pour que le bouton de mise à jour compare les bonnes valeurs.
val appVersionName: String = providers.gradleProperty("ajimi.version").orElse("0.1.0").get()
val appVersionCode: Int = appVersionName.split(".").map(String::toInt).let { (major, minor, patch) ->
    require(minor < 100 && patch < 100) { "Version $appVersionName : mineure et correctif doivent rester < 100" }
    major * 10_000 + minor * 100 + patch
}

android {
    namespace = "app.ajimi"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.ajimi"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        // Une version construite sans numéro (PC, CI) ne cherche pas de mise à jour d'elle-même (AJI-176).
        buildConfigField("boolean", "PUBLISHED", providers.gradleProperty("ajimi.version").isPresent.toString())
        // La carte (MapLibre) et la lecture de texte (ML Kit) embarquent du code natif : seulement les téléphones
        // 64 bits (arm64, tous ceux d'Android 10 et après en pratique). Les anciens 32 bits ne l'installent plus,
        // au profit d'un APK bien plus léger (AJI-95).
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    androidResources {
        // Les langues traduites, et elles seules : sinon celles des bibliothèques feraient croire à Android que l'app les parle
        // toutes. L'app a ainsi son choix de langue dans les réglages d'Android 13 et après (AJI-137).
        localeFilters += listOf("fr", "en")
        generateLocaleConfig = true
    }

    packaging {
        // Bibliothèques natives compressées dans l'APK : téléchargement (mise à jour depuis l'app) bien plus léger.
        jniLibs.useLegacyPackaging = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            // Pour l'émulateur d'un PC : ni la carte ni la lecture de ticket n'y ont de bibliothèque sinon (AJI-148).
            ndk { abiFilters += "x86_64" }
            enableUnitTestCoverage = true
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            // Les schémas exportés : MigrationTest part de chacun d'eux.
            it.inputs.dir("schemas")
            // NetworkGuardTest y cherche chaque adresse appelée par le code.
            it.inputs.file("../docs/SECURITY.md")
            // FirebaseSwitchTest ne tourne que si l'émulateur Firestore est là.
            it.inputs.property("firestore", providers.environmentVariable("FIRESTORE_EMULATOR_HOST").orElse(""))
            it.systemProperty("ajimi.schemas", "$projectDir/schemas/app.ajimi.data.local.AjimiDatabase")
            // Sans cela, la couverture ignore le code exécuté sous Robolectric.
            it.extensions.configure<JacocoTaskExtension> {
                isIncludeNoLocationClasses = true
                excludes = listOf("jdk.internal.*")
            }
        }
    }

    testCoverage {
        jacocoVersion = libs.versions.jacoco.get()
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        checkDependencies = true
        // Choix assumé : l'app vise les téléphones (ARM), pas les Chromebooks x86 (voir abiFilters).
        disable += "ChromeOsAbiSupport"
        // Défauts de sécurité Android : des erreurs qui bloquent la CI, plus de simples avertissements (AJI-76).
        error += listOf(
            // TLS : certificats ou noms d'hôte acceptés sans vérification.
            "TrustAllX509TrustManager",
            "CustomX509TrustManager",
            "BadHostnameVerifier",
            "AllowAllHostnameVerifier",
            "SSLCertificateSocketFactoryCreateSocket",
            "SSLCertificateSocketFactoryGetInsecure",
            "InsecureBaseConfiguration",
            // Fichiers lisibles ou modifiables par les autres applis.
            "WorldReadableFiles",
            "WorldWriteableFiles",
            // Composants ouverts aux autres applis sans permission, intents relancés sans contrôle.
            "ExportedReceiver",
            "ExportedService",
            "ExportedContentProvider",
            "ExportedPreferenceActivity",
            "UnsafeIntentLaunch",
            "UnsafeProtectedBroadcastReceiver",
            "MutableImplicitPendingIntent",
            // WebView et JavaScript.
            "SetJavaScriptEnabled",
            "AddJavascriptInterface",
            // Cryptographie et aléa faibles.
            "GetInstance",
            "SecureRandom",
            "TrulyRandom",
            "PackageManagerGetSignatures",
            // Mode debug forcé dans le manifeste.
            "HardcodedDebugMode",
        )
    }
}

// Ajimi n'envoie aucune mesure d'usage : le build échoue si une bibliothèque (ML Kit…) en ramène le moyen
// dans le manifeste final, par exemple après une montée de version.
abstract class VerifyNoTelemetry : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val found = manifest.get().asFile.readLines()
            .filter { line -> listOf("datatransport", "MlKitInitProvider", "firebase.analytics", "measurement").any { it in line } }
        check(found.isEmpty()) { "Composants de télémétrie dans le manifeste :\n" + found.joinToString("\n") { it.trim() } }
        report.get().asFile.writeText("ok")
    }
}

// L'APK publié ne doit être ni débogable ni autorisé au HTTP en clair (AJI-76) : Lint ne voit pas le second,
// et une bibliothèque peut les ramener dans le manifeste final.
abstract class VerifyReleaseManifest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val found = manifest.get().asFile.readLines()
            .filter { line -> listOf("android:debuggable=\"true\"", "android:usesCleartextTraffic=\"true\"").any { it in line } }
        check(found.isEmpty()) { "Manifeste de release non sûr :\n" + found.joinToString("\n") { it.trim() } }
        report.get().asFile.writeText("ok")
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val verify = tasks.register<VerifyNoTelemetry>("verifyNoTelemetry$name") {
            manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
            report.set(layout.buildDirectory.file("reports/no-telemetry/${variant.name}.txt"))
        }
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(verify) }
        if (variant.buildType == "release") {
            val safe = tasks.register<VerifyReleaseManifest>("verifyReleaseManifest$name") {
                manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
                report.set(layout.buildDirectory.file("reports/release-manifest/${variant.name}.txt"))
            }
            tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(safe) }
        }
    }
}

room {
    // Schémas versionnés dans le dépôt : chaque migration se teste contre eux.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":sync"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.maplibre.android)
    // Lecture du ticket de caisse : modèle embarqué, rien à télécharger. Ses mesures d'usage sont coupées
    // dans le manifeste (voir docs/SECURITY.md).
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.work.runtime)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    // Activité vide où les tests d'écran posent leurs composables ; absente de l'APK de release.
    debugImplementation(libs.compose.ui.test.manifest)

    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    implementation(libs.hilt.android)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)

    testImplementation(testFixtures(project(":domain")))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.work.testing)
}

// Versions exactes des bibliothèques livrées dans l'application (AJI-38) : la CI les note dans un verrou
// Gradle (-Pajimi.lock --write-locks) et y cherche les vulnérabilités connues (OSV-Scanner). Le verrou
// n'est pas commité : les PR de Dependabot n'ont pas à le régénérer.
if (providers.gradleProperty("ajimi.lock").isPresent) {
    configurations.matching { it.name == "releaseRuntimeClasspath" }
        .configureEach { resolutionStrategy.activateDependencyLocking() }
}
