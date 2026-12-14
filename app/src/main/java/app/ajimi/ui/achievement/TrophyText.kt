package app.ajimi.ui.achievement

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import app.ajimi.R
import app.ajimi.domain.achievement.Achievements
import app.ajimi.domain.achievement.Trophy

/** Le titre, l'objectif et l'icône de chaque famille de succès. */
private data class TrophyLook(@param:StringRes val title: Int, @param:PluralsRes val goal: Int, val icon: String)

private val Trophy.look: TrophyLook
    get() = when (this) {
        Trophy.VISITS -> TrophyLook(R.string.trophy_visits, R.plurals.goal_visits, "🍽️")
        Trophy.PLACES -> TrophyLook(R.string.trophy_places, R.plurals.goal_places, "🧭")
        Trophy.CUISINES -> TrophyLook(R.string.trophy_cuisines, R.plurals.goal_cuisines, "🌍")
        Trophy.DISTRICTS -> TrophyLook(R.string.trophy_districts, R.plurals.goal_districts, "🏙️")
        Trophy.SPECIALTY -> TrophyLook(R.string.trophy_specialty, R.plurals.goal_specialty, "🎓")
        Trophy.RAMEN -> TrophyLook(R.string.trophy_ramen, R.plurals.goal_ramen, "🍜")
        Trophy.REGULAR -> TrophyLook(R.string.trophy_regular, R.plurals.goal_regular, "🏠")
        Trophy.DISHES -> TrophyLook(R.string.trophy_dishes, R.plurals.goal_dishes, "🍱")
        Trophy.DISAGREEMENT -> TrophyLook(R.string.trophy_disagreement, R.plurals.goal_disagreement, "⚔️")
        Trophy.AGREEMENT -> TrophyLook(R.string.trophy_agreement, R.plurals.goal_agreement, "🤝")
        Trophy.RATINGS -> TrophyLook(R.string.trophy_ratings, R.plurals.goal_ratings, "📝")
        Trophy.DISH_RATINGS -> TrophyLook(R.string.trophy_dish_ratings, R.plurals.goal_dish_ratings, "👅")
        Trophy.PERFECT -> TrophyLook(R.string.trophy_perfect, R.plurals.goal_perfect, "😍")
        Trophy.HARSH -> TrophyLook(R.string.trophy_harsh, R.plurals.goal_harsh, "😤")
        Trophy.DETAILED -> TrophyLook(R.string.trophy_detailed, R.plurals.goal_detailed, "🔍")
    }

internal val Trophy.titleRes: Int get() = look.title
internal val Trophy.icon: String get() = look.icon

/** « 10 visites dans le même resto ». */
internal fun Trophy.goal(resources: Resources, level: Int): String =
    resources.getQuantityString(look.goal, level, level, Achievements.HARSH_MAX)
