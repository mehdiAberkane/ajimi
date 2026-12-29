package app.ajimi.domain.person

import app.ajimi.domain.text.TextKey

/**
 * Un régime ou une contrainte (AJI-163) : ce qu'une personne demande, et ce qu'un resto sait servir.
 * [wire] est écrit dans le carnet et ne change jamais ; [label] est le nom écrit dans le tableur de la sauvegarde.
 */
enum class Diet(val wire: String, val label: String) {
    VEGETARIAN("vegetarian", "Végétarien"),
    VEGAN("vegan", "Végan"),
    GLUTEN_FREE("gluten_free", "Sans gluten"),
    LACTOSE_FREE("lactose_free", "Sans lactose"),
    NUT_FREE("nut_free", "Sans fruits à coque"),
    SEAFOOD_FREE("seafood_free", "Sans fruits de mer"),
    HALAL("halal", "Halal"),
    KOSHER("kosher", "Casher"),
}

/** Les listes de codes [Diet.wire], celle d'une personne et celle d'un resto. */
object Diets {
    const val MAX_COUNT = 20
    const val CODE_MAX = 30

    /** Un code inconnu, écrit par une version plus récente, est accepté et gardé. */
    val codePattern = Regex("^[a-z_]+$")

    fun known(codes: Collection<String>): List<Diet> = Diet.entries.filter { it.wire in codes }

    /** Bornée, sans doublon, toujours dans le même ordre : le même choix donne la même valeur sur tous les téléphones. */
    fun clean(codes: Collection<String>): List<String> =
        codes.filter { it.length <= CODE_MAX && codePattern.matches(it) }.toSortedSet().take(MAX_COUNT)

    fun toggle(codes: List<String>, diet: Diet): List<String> = clean(if (diet.wire in codes) codes - diet.wire else codes + diet.wire)

    /**
     * Le resto marqué [offered] convient-il à tous les régimes de [needs] ? Il faut chaque marque : sans elle, on ne sait pas,
     * et on ne propose pas. Seule déduction : ce qui est végan est végétarien. Un régime inconnu de cette version compte aussi.
     */
    fun suits(needs: Collection<String>, offered: Collection<String>): Boolean = needs.all { need ->
        need in offered || (need == Diet.VEGETARIAN.wire && Diet.VEGAN.wire in offered)
    }

    /** « Végétarien, Sans gluten » : pour le tableur de la sauvegarde. */
    fun format(codes: List<String>): String =
        codes.joinToString(", ") { code -> Diet.entries.firstOrNull { it.wire == code }?.label ?: code }

    /** L'inverse de [format] ; ce qui n'est pas reconnu est laissé de côté. */
    fun parse(text: String): List<String> {
        val names = text.split(',').map(TextKey::of)
        return clean(Diet.entries.filter { TextKey.of(it.label) in names || it.wire in names }.map { it.wire })
    }
}
