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

/** L'ordre choisi pour « À tester » et pour « Testés », gardé sur ce téléphone d'une ouverture à l'autre (AJI-68). */
@Singleton
class ListSortStore @Inject constructor(@param:ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("lists", Context.MODE_PRIVATE)
    private val mutableSorts = MutableStateFlow(
        mapOf(false to read(false), true to read(true)),
    )

    /** L'ordre de chaque onglet : `false` pour « À tester », `true` pour « Testés ». */
    val sorts: StateFlow<Map<Boolean, RestaurantSort>> = mutableSorts.asStateFlow()

    fun set(tried: Boolean, sort: RestaurantSort) {
        prefs.edit { putString(key(tried), sort.wire) }
        mutableSorts.value += tried to sort
    }

    private fun read(tried: Boolean) = RestaurantSort.of(prefs.getString(key(tried), null), tried)

    private fun key(tried: Boolean) = if (tried) "sort_tried" else "sort_to_try"
}
