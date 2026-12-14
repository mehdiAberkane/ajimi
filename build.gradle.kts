plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
}

// Couverture des tests unitaires (AJI-63) : ./gradlew coverage && python3 tools/coverage.py (voir ce script pour les seuils).
subprojects {
    plugins.withId("jacoco") {
        extensions.configure<JacocoPluginExtension> { toolVersion = rootProject.libs.versions.jacoco.get() }
        // Le module app a sa propre tâche, créée par le plugin Android.
        tasks.withType<JacocoReport>().matching { it.name == "jacocoTestReport" }.configureEach {
            dependsOn(tasks.named("test"))
            reports.xml.required = true
        }
    }
}

tasks.register("coverage") {
    group = "verification"
    description = "Écrit les rapports de couverture des tests unitaires de chaque module."
    dependsOn(":domain:jacocoTestReport", ":sync:jacocoTestReport", ":server:jacocoTestReport", ":app:createDebugUnitTestCoverageReport")
}

// Contrôle du formatage du Kotlin (AJI-63), par ktlint : le jar autonome de Maven Central. Réglages : .editorconfig.
//   ./gradlew ktlintCheck    signale le code mal formaté (la CI le lance)
//   ./gradlew ktlintFormat   le corrige
val ktlint: Configuration by configurations.creating { isTransitive = false }

dependencies {
    ktlint(variantOf(libs.ktlint.cli) { classifier("all") })
}

val ktlintFiles = listOf("*/src/**/*.kt", "*.kts", "*/*.kts", "!**/build/**")

tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Vérifie le formatage du code Kotlin avec ktlint."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(ktlintFiles)
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Corrige le formatage du code Kotlin avec ktlint."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    args(listOf("--format") + ktlintFiles)
}
