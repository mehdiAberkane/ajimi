package app.ajimi.domain.dish

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey

/**
 * Les envies de plats d'un resto (AJI-98) : « à goûter la prochaine fois ». Partagées par le carnet, elles s'en vont
 * seules dès que le plat est noté dans une visite de ce resto.
 */
object DishWishes {
    /** Le nom d'une envie, nettoyé ; `null` s'il est vide ou trop long. */
    fun clean(raw: String): String? = RestaurantForm.line(raw).takeIf { it.isNotEmpty() && it.length <= DishForm.NAME_MAX }

    /**
     * Une envie par plat et par resto, sur tous les téléphones : deux membres qui notent le même plat ont la même envie.
     * « Gyoza » et « gyozas » restent deux envies ; « Gyōza » et « gyoza », une seule.
     */
    fun idFor(restaurantId: String, name: String): String = "wish:$restaurantId|${TextKey.of(name)}"
}
