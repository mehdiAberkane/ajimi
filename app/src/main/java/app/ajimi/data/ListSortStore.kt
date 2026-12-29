package app.ajimi.data

import android.content.Context
import androidx.core.content.edit
import app.ajimi.domain.restaurant.RestaurantSort
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** L'ordre choisi pour tout le carnet, pour « À tester » et pour « Testés », gardé sur ce téléphone d'une ouverture à l'autre (AJI-68). */
@Singleton
class ListSortStore @Inject constructor(@param:ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("lists", Context.MODE_PRIVATE)
    private val mutableSorts = MutableStateFlow(
        listOf(null, false, true).associateWith(::read),
    )

    /** L'ordre de chaque liste : `false` pour « À tester », `true` pour « Testés », `null` sans ce filtre. */
    val sorts: StateFlow<Map<Boolean?, RestaurantSort>> = mutableSorts.asStateFlow()

    fun set(tried: Boolean?, sort: RestaurantSort) {
        prefs.edit { putString(key(tried), sort.wire) }
        mutableSorts.value += tried to sort
    }

    private fun read(tried: Boolean?) = RestaurantSort.of(prefs.getString(key(tried), null), tried)

    private fun key(tried: Boolean?) = when (tried) {
        null -> "sort_all"
        true -> "sort_tried"
        false -> "sort_to_try"
    }
}
