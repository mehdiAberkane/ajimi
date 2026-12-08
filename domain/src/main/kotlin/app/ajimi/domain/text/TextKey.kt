package app.ajimi.domain.text

import app.ajimi.domain.restaurant.RestaurantForm
import java.text.Normalizer

/** Une clé de comparaison : « Zoé  Martin » et « zoe martin » donnent la même. */
object TextKey {
    private val marks = Regex("\\p{M}+")

    fun of(text: String): String =
        Normalizer.normalize(RestaurantForm.line(text), Normalizer.Form.NFD).replace(marks, "").lowercase()
}
