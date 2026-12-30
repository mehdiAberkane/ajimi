package app.ajimi.ui.restaurant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.visit.Criterion
import app.ajimi.ui.components.CriteriaAverages
import app.ajimi.ui.components.CriteriaScores
import app.ajimi.ui.components.PhotoThumbnail
import app.ajimi.ui.components.ScoreRow
import app.ajimi.ui.components.Shown

@Composable
internal fun VisitCard(
    visit: VisitUi,
    onRate: (Int?) -> Unit,
    onCriterion: (Criterion, Int?) -> Unit,
    onEdit: () -> Unit,
    onDish: (String?) -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onPhoto: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Commencée à table, à compléter (AJI-99) : bien visible, pour n'importe quel membre.
            if (visit.visit.inProgress) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = onEdit,
                        label = { Text(stringResource(R.string.visit_in_progress)) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            labelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    )
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = onEdit) { Text(stringResource(R.string.visit_complete)) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val price = visit.visit.pricePaidCents?.let { cents ->
                    val euros = Shown.money(cents)
                    " · " + (visit.visit.foreign?.let { stringResource(R.string.visit_price_abroad, Shown.local(it), euros) } ?: euros)
                }.orEmpty()
                Text(
                    visitDay(visit.visit.dateEpochDay, visit.visit.visitYear) + price,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                visit.average?.let {
                    Text(stringResource(R.string.average_out_of_ten, Shown.score(it)), color = MaterialTheme.colorScheme.primary)
                }
            }
            val bill = visit.inviter?.let {
                if (it.mine) {
                    stringResource(R.string.visit_invited_by_me)
                } else {
                    stringResource(R.string.visit_invited_by, it.name.ifEmpty { stringResource(R.string.someone) })
                }
            } ?: visit.share?.let { stringResource(R.string.visit_share, Shown.money(it), visit.visit.partySize ?: 0) }
            if (bill != null) {
                Text(bill, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (visit.people.isNotEmpty()) {
                Text(
                    stringResource(R.string.visit_with, visit.people.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (visit.visit.comment.isNotEmpty()) Text(visit.visit.comment)
            if (visit.myOpinion.isNotEmpty()) Opinion(stringResource(R.string.opinion_you), visit.myOpinion)
            val someone = stringResource(R.string.someone)
            visit.opinions.forEach { Opinion(it.name.ifEmpty { someone }, it.text) }

            val scores = scoresText(visit.myScore, visit.others)
            if (scores.isNotEmpty()) Text(scores, style = MaterialTheme.typography.bodyMedium)
            CriteriaAverages(visit.criteria)

            Text(stringResource(R.string.your_score), style = MaterialTheme.typography.labelMedium)
            ScoreRow(stringResource(R.string.your_score), selected = visit.myScore, onSelect = onRate)
            CriteriaScores(mine = visit.myCriteria, onScore = onCriterion)

            if (visit.dishes.isNotEmpty()) {
                Text(stringResource(R.string.dishes), style = MaterialTheme.typography.labelMedium)
                visit.dishes.forEach { dish -> DishRow(dish, onClick = { onDish(dish.dish.id) }) }
            }

            if (visit.photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visit.photos, key = { it.id }) { photo ->
                        PhotoThumbnail(photo.sha256, 88.dp, Modifier.clickable { onPhoto(photo.id) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onGallery) { Text(stringResource(R.string.photo_gallery)) }
                TextButton(onClick = onCamera) { Text(stringResource(R.string.photo_camera)) }
            }
            if (visit.myOpinion.isEmpty()) TextButton(onClick = onEdit) { Text(stringResource(R.string.opinion_give)) }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDish(null) }) { Text(stringResource(R.string.dish_add)) }
                TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
    }
}

@Composable
private fun Opinion(author: String, text: String) {
    Column {
        Text(author, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text)
    }
}

@Composable
private fun scoresText(myScore: Int?, others: List<MemberScore>): String = buildList {
    myScore?.let { add(stringResource(R.string.score_you, it)) }
    val someone = stringResource(R.string.someone)
    others.forEach { add(stringResource(R.string.score_member, it.name.ifEmpty { someone }, it.score)) }
}.joinToString(", ")

@Composable
private fun DishRow(dish: DishUi, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(dish.dish.name) },
        supportingContent = {
            val line = listOf(scoresText(dish.myScore, dish.others), dish.dish.comment).filter { it.isNotEmpty() }.joinToString(" — ")
            if (line.isNotEmpty()) Text(line)
        },
        trailingContent = {
            dish.average?.let {
                Text(stringResource(R.string.average_out_of_ten, Shown.score(it)), color = MaterialTheme.colorScheme.primary)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
