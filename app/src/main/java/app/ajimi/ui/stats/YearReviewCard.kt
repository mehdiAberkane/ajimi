package app.ajimi.ui.stats

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.stats.YearReview
import app.ajimi.ui.booklet.rememberBookletExport
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.touchRow
import app.ajimi.ui.restaurant.ShareColors
import app.ajimi.ui.restaurant.ShareRestaurant
import kotlinx.coroutines.launch
import java.time.format.TextStyle

/** Les lignes du bilan, les mêmes à l'écran et sur l'image partagée. */
internal object YearReviewText {
    fun title(context: Context, review: YearReview) = context.getString(R.string.year_title, review.year)

    fun figures(context: Context, review: YearReview): List<String> = buildList {
        val res = context.resources
        add(
            context.getString(
                R.string.year_summary,
                res.getQuantityString(R.plurals.visit_count, review.visits, review.visits),
                res.getQuantityString(R.plurals.year_restaurants, review.restaurants, review.restaurants),
                res.getQuantityString(R.plurals.year_discoveries, review.discoveries, review.discoveries),
            ),
        )
        review.busiestMonth?.let { month ->
            val name = month.getDisplayName(TextStyle.FULL_STANDALONE, AppLanguage.locale)
            val visits = res.getQuantityString(R.plurals.visit_count, review.busiestMonthVisits, review.busiestMonthVisits)
            add(context.getString(R.string.year_busiest, name, visits))
        }
        review.topCuisine?.let { add(context.getString(R.string.year_cuisine, it)) }
        review.averageSpendCents?.let {
            add(context.getString(R.string.year_budget, Shown.money(review.totalSpentCents), Shown.money(it)))
        }
    }

    fun top(context: Context, review: YearReview): List<String> = review.top.mapIndexed { index, r ->
        context.getString(R.string.year_top_line, index + 1, r.name, Shown.score(r.average))
    }

    fun dish(context: Context, review: YearReview): String? =
        review.dish?.let { context.getString(R.string.year_dish_line, it.name, it.restaurantName, Shown.score(it.average)) }

    fun render(context: Context, review: YearReview, colors: ShareColors): Bitmap = ShareRestaurant.card(context, colors) {
        add(ShareRestaurant.Line(title(context, review), 76f, colors.text, bold = true))
        figures(context, review).forEachIndexed { i, line ->
            add(ShareRestaurant.Line(line, 40f, if (i == 0) colors.accent else colors.text, bold = i == 0, gap = if (i == 0) 28f else 12f))
        }
        val top = top(context, review)
        if (top.isNotEmpty()) {
            add(ShareRestaurant.Line(context.getString(R.string.year_top), 36f, colors.muted, bold = true, gap = 44f))
            top.forEach { add(ShareRestaurant.Line(it, 44f, colors.text, gap = 12f)) }
        }
        dish(context, review)?.let {
            add(ShareRestaurant.Line(context.getString(R.string.year_dish), 36f, colors.muted, bold = true, gap = 44f))
            add(ShareRestaurant.Line(it, 44f, colors.text, gap = 12f))
        }
    }
}

/** « Notre année » (AJI-101) : le bilan de l'année choisie, et son partage en image. */
@Composable
internal fun YearReviewCard(state: YearReviewState, onSelect: (Int) -> Unit, onOpen: (String) -> Unit) {
    val review = state.review ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val booklet = rememberBookletExport()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(YearReviewText.title(context, review), style = MaterialTheme.typography.titleLarge)
            if (state.years.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.years.forEach { year ->
                        FilterChip(selected = year == review.year, onClick = { onSelect(year) }, label = { Text(year.toString()) })
                    }
                }
            }
            YearReviewText.figures(context, review).forEach { Text(it) }
            if (review.top.isNotEmpty()) {
                Text(
                    stringResource(R.string.year_top),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                YearReviewText.top(context, review).zip(review.top).forEach { (line, r) ->
                    Text(line, Modifier.touchRow().clickable { onOpen(r.restaurantId) }.wrapContentHeight(Alignment.CenterVertically))
                }
            }
            YearReviewText.dish(context, review)?.let {
                Text(
                    stringResource(R.string.year_dish),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(it)
            }
            OutlinedButton(
                onClick = {
                    val share = ShareColors(
                        colors.background.toArgb(),
                        colors.surfaceContainer.toArgb(),
                        colors.onSurface.toArgb(),
                        colors.onSurfaceVariant.toArgb(),
                        colors.primary.toArgb(),
                    )
                    val title = YearReviewText.title(context, review)
                    scope.launch { ShareRestaurant.sendPng(context, title, title) { YearReviewText.render(context, review, share) } }
                },
                modifier = Modifier.padding(top = 6.dp),
            ) { Text(stringResource(R.string.year_share)) }
            OutlinedButton(onClick = { booklet.ofYear(review.year, YearReviewText.title(context, review)) }) {
                Text(stringResource(R.string.booklet_year))
            }
        }
    }
}
