package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.person.PersonName
import app.ajimi.domain.visit.Bill
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.SpokenText
import kotlinx.serialization.Serializable

/** Un membre du carnet, à proposer dans « Qui a invité ? ». */
data class TableMember(val id: String, val name: String, val mine: Boolean)

/** Qui a invité (AJI-102) : un membre par son id, ou une personne par son nom, créée seulement à l'enregistrement. */
@Serializable
data class Inviter(val id: String = "", val person: String = "")

/** Un choix de « Qui a invité ? ». Sans [name] : quelqu'un qui n'est plus dans le carnet. */
internal data class InviterChoice(val inviter: Inviter, val name: String, val mine: Boolean = false)

/** Moi, les autres membres, les personnes présentes ; et celui déjà choisi, même s'il a quitté le carnet. */
internal fun inviterChoices(members: List<TableMember>, people: List<String>, chosen: Inviter?): List<InviterChoice> {
    val known = members.sortedByDescending { it.mine }.map { InviterChoice(Inviter(id = it.id), it.name, it.mine) } +
        people.map { InviterChoice(Inviter(person = it), it) }
    return if (chosen == null || known.any { it.inviter == chosen }) known else known + InviterChoice(chosen, chosen.person)
}

/** Celui qu'on a enregistré, retrouvé par son nom s'il est parmi [people] (id → nom). */
internal fun inviterOf(id: String, people: Map<String, String>): Inviter? = when {
    id.isEmpty() -> null
    PersonName.isId(id) && id in people -> Inviter(person = people.getValue(id))
    else -> Inviter(id = id)
}

/** L'addition : quelqu'un a invité, sinon la part de chacun selon le nombre à table. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VisitBill(state: VisitEditState, onInviter: (Inviter?) -> Unit, onParty: (Int) -> Unit) {
    val price = Money.parse(state.draft.price)?.cents
    val choices = inviterChoices(state.members, state.people, state.inviter)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (choices.size > 1 || state.inviter != null) {
            Text(stringResource(R.string.visit_invite_title), style = MaterialTheme.typography.labelLarge)
            val me = stringResource(R.string.opinion_you)
            val someone = stringResource(R.string.someone)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.inviter == null,
                    onClick = { onInviter(null) },
                    label = { Text(stringResource(R.string.visit_invite_nobody)) },
                )
                choices.forEach { choice ->
                    FilterChip(
                        selected = state.inviter == choice.inviter,
                        onClick = { onInviter(choice.inviter) },
                        label = { Text(if (choice.mine) me else choice.name.ifEmpty { someone }) },
                    )
                }
            }
        }
        if (state.inviter == null && price != null && price > 0) PartySize(state.tableSize, price, onParty)
    }
}

@Composable
private fun PartySize(size: Int, price: Long, onParty: (Int) -> Unit) {
    val fewer = stringResource(R.string.visit_party_fewer)
    val more = stringResource(R.string.visit_party_more)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.visit_party), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = { onParty(size - 1) }, enabled = size > Bill.partySizes.first) {
            SpokenText("−", fewer)
        }
        Text(size.toString(), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { onParty(size + 1) }, enabled = size < Bill.partySizes.last) {
            SpokenText("+", more)
        }
    }
    Bill.share(price, size, invited = false)?.let {
        Text(stringResource(R.string.visit_share, Shown.money(it), size), color = MaterialTheme.colorScheme.primary)
    }
}
