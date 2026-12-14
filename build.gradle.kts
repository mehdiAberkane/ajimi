plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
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
