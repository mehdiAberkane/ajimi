package app.ajimi.domain.text

import app.ajimi.domain.restaurant.RestaurantForm
import java.text.Normalizer

/**
 * Une clé de comparaison : « Zoé  Martin » et « zoe martin » donnent la même.
 *
 * Seuls partent les signes qui ne changent pas le mot : accents latins, grecs et cyrilliques, voyelles facultatives de
 * l'arabe et de l'hébreu, variantes d'emoji. Ailleurs, un signe fait une autre lettre (AJI-141) : か et が, ou les voyelles
 * du thaï. Le texte reste décomposé : ces clés servent d'identifiants, et ceux déjà écrits ne doivent pas changer.
 */
object TextKey {
    private val marks = Regex(
        "[\\u0300-\\u036F\\u0483-\\u0489\\u0591-\\u05BD\\u05BF\\u05C1\\u05C2\\u05C4\\u05C5\\u05C7\\u0610-\\u061A\\u064B-\\u065F\\u0670" +
            "\\u1AB0-\\u1AFF\\u1DC0-\\u1DFF\\u20D0-\\u20FF\\uFE00-\\uFE0F\\uFE20-\\uFE2F]+",
    )

    fun of(text: String): String = Normalizer.normalize(RestaurantForm.line(text), Normalizer.Form.NFD).replace(marks, "").lowercase()
}
