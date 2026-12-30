package app.ajimi.domain.journal

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JournalApplierTest {

    private fun phone(member: String, store: InMemoryJournalPersistence, wall: () -> Long): JournalWriter {
        val applier = JournalApplier(store, "nb")
        return JournalWriter(applier, HlcClock(member, wall), "nb", member)
    }

    @Test
    fun `two phones replaying each other's journal end with the same notebook`() = runTest {
        val storeA = InMemoryJournalPersistence()
        val storeB = InMemoryJournalPersistence()
        var wall = 1_000L
        val a = phone("member-a", storeA) { wall }
        val b = phone("member-b", storeB) { wall }

        val e1 = a.write(
            EntityType.RESTAURANT,
            "r1",
            buildJsonObject {
                put("name", "Chez Lu")
                put("cuisine", "Thaï")
            },
        )
        wall = 2_000
        val e2 = b.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("cuisine", "Laotien") })
        wall = 3_000
        val e3 = a.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Lulu") })

        val applierA = JournalApplier(storeA, "nb")
        val applierB = JournalApplier(storeB, "nb")
        assertEquals(ApplyOutcome.APPLIED, applierA.apply(e2, fromRemote = true))
        listOf(e3, e1).forEach { assertEquals(ApplyOutcome.APPLIED, applierB.apply(it, fromRemote = true)) }

        assertEquals(storeA.states, storeB.states)
        val r1 = storeA.states[EntityType.RESTAURANT to "r1"]!!
        assertEquals(JsonPrimitive("Lulu"), r1["name"])
        assertEquals(JsonPrimitive("Laotien"), r1["cuisine"])
    }

    /** AJI-121 : le nœud de l'horloge est le membre, que ses deux téléphones partagent. */
    @Test
    fun `two changes with the same clock end the same way in every order`() = runTest {
        fun change(id: Int, vararg fields: Pair<String, String>) = JournalEntry(
            "01890000-0000-7000-8000-00000000000$id",
            "nb",
            "member-a",
            Hlc(1_000, 0, "member-a").encode(),
            JournalEntry.SCHEMA_VERSION,
            EntityType.RESTAURANT.wire,
            "r1",
            JsonObject(
                fields.associate {
                    it.first to
                        JsonPrimitive(it.second)
                },
            ),
        )
        val first = change(1, "name" to "Chez Lu", "cuisine" to "Thaï")
        val second = change(2, "name" to "Lulu", "district" to "Croix-Rousse")
        val third = change(3, "district" to "Ainay")
        val expected = mapOf("id" to "r1", "name" to "Lulu", "cuisine" to "Thaï", "district" to "Ainay").mapValues {
            JsonPrimitive(it.value)
        }

        val orders = listOf(first, second, third).let { (a, b, c) ->
            listOf(listOf(a, b, c), listOf(a, c, b), listOf(b, a, c), listOf(b, c, a), listOf(c, a, b), listOf(c, b, a))
        }
        for (order in orders) {
            val store = InMemoryJournalPersistence()
            val applier = JournalApplier(store, "nb")
            order.forEach { assertEquals(ApplyOutcome.APPLIED, applier.apply(it, fromRemote = true)) }
            assertEquals<Map<String, Any>>(
                expected,
                store.states.getValue(EntityType.RESTAURANT to "r1"),
                order.joinToString {
                    it.id.takeLast(1)
                },
            )
            // La réparation d'AJI-112 ne remet pas la valeur qui a perdu.
            order.forEach { applier.repair(it) }
            assertEquals<Map<String, Any>>(expected, store.states.getValue(EntityType.RESTAURANT to "r1"), "après réparation")
        }
    }

    private suspend fun restaurants(vararg names: String): List<JournalEntry> {
        val writer = phone("member-a", InMemoryJournalPersistence()) { 1_000L }
        return names.map { writer.write(EntityType.RESTAURANT, "r-$it", buildJsonObject { put("name", it) }) }
    }

    @Test
    fun `a batch is applied in a single transaction`() = runTest {
        val entries = restaurants(*Array(10) { "Resto $it" })
        val store = InMemoryJournalPersistence()

        val outcomes = JournalApplier(store, "nb").applyAll(entries, fromRemote = true)

        assertEquals(List(10) { ApplyOutcome.APPLIED }, outcomes)
        assertEquals(1, store.transactions)
        assertEquals(ApplyOutcome.DUPLICATE, JournalApplier(store, "nb").applyAll(entries.take(1), fromRemote = true).single())
    }

    @Test
    fun `an entry that makes the code throw is rejected alone, and the rest of its batch is kept`() = runTest {
        val entries = restaurants("Avant", "Boum", "Après")
        val store = InMemoryJournalPersistence()
        store.rejectState = { state -> require(state["name"] != JsonPrimitive("Boum")) { "valeur imprévue" }.let { false } }

        val outcomes = JournalApplier(store, "nb").applyAll(entries, fromRemote = true)

        assertEquals(listOf(ApplyOutcome.APPLIED, ApplyOutcome.REJECTED, ApplyOutcome.APPLIED), outcomes)
        assertEquals(setOf("r-Avant", "r-Après"), store.states.keys.map { it.second }.toSet())
        assertEquals(setOf(entries[0].id, entries[2].id), store.entries.keys)
    }

    @Test
    fun `a database error stops the batch and keeps none of it`() = runTest {
        val entries = restaurants("Avant", "Disque plein")
        val store = InMemoryJournalPersistence()
        store.rejectState =
            { state -> if (state["name"] == JsonPrimitive("Disque plein")) throw UnsupportedOperationException("disque") else false }

        assertFailsWith<UnsupportedOperationException> { JournalApplier(store, "nb").applyAll(entries, fromRemote = true) }
        assertTrue(store.states.isEmpty() && store.entries.isEmpty())
    }

    @Test
    fun `an entry dated more than a day ahead is kept aside, and applies only once that day comes`() = runTest {
        val day = JournalApplier.MAX_AHEAD_MILLIS
        var now = 1_000_000_000L
        val future = phone("member-a", InMemoryJournalPersistence()) { now + 10 * day }
            .write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Gelé") })
        val nearly = phone("member-b", InMemoryJournalPersistence()) { now + day / 2 }
            .write(EntityType.RESTAURANT, "r2", buildJsonObject { put("name", "Un peu en avance") })

        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb", now = { now })
        assertEquals(listOf(ApplyOutcome.DEFERRED, ApplyOutcome.APPLIED), applier.applyAll(listOf(future, nearly), fromRemote = true))
        assertEquals(null, store.states[EntityType.RESTAURANT to "r1"], "pas appliquée")
        assertFalse(store.entries.getValue(future.id).third)
        assertEquals(ApplyOutcome.DUPLICATE, applier.apply(future, fromRemote = true), "ni appliquée en la recevant de nouveau")

        // Rejouée à chaque synchro : rien tant que ce jour n'est pas venu.
        assertEquals(ApplyOutcome.DEFERRED, applier.replay(future))
        now += 10 * day
        assertEquals(ApplyOutcome.APPLIED, applier.replay(future))
        assertEquals(JsonPrimitive("Gelé"), store.states.getValue(EntityType.RESTAURANT to "r1")["name"])
    }

    @Test
    fun `local entries wait to be pushed, remote ones do not`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = phone("member-a", store) { 1_000L }.write(EntityType.PERSON, "p1", buildJsonObject { put("name", "Sarah") })
        assertFalse(store.entries.getValue(entry.id).second)

        val other = InMemoryJournalPersistence()
        JournalApplier(other, "nb").apply(entry, fromRemote = true)
        assertTrue(other.entries.getValue(entry.id).second)
    }

    @Test
    fun `an entry received twice is ignored the second time`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = phone("member-a", InMemoryJournalPersistence()) { 1_000L }
            .write(EntityType.PERSON, "p1", buildJsonObject { put("name", "Sarah") })
        val applier = JournalApplier(store, "nb")
        assertEquals(ApplyOutcome.APPLIED, applier.apply(entry, fromRemote = true))
        assertEquals(ApplyOutcome.DUPLICATE, applier.apply(entry, fromRemote = true))
    }

    @Test
    fun `entries from a newer app version are kept for later`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        val base = JournalEntry(
            id = UuidV7.generate(),
            notebookId = "nb",
            authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(),
            schemaVersion = 1,
            entityType = "restaurant",
            entityId = "r1",
            fields = buildJsonObject { put("name", "X") },
        )
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(base.copy(schemaVersion = 2), fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(base.copy(id = UuidV7.generate(), entityType = "wine"), true))
        assertTrue(store.states.isEmpty())
        assertTrue(store.entries.values.none { it.third })
    }

    @Test
    fun `an entry kept for later is applied once the app knows its type`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = JournalEntry(
            id = UuidV7.generate(),
            notebookId = "nb",
            authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(),
            schemaVersion = 1,
            entityType = "person",
            entityId = "p1",
            fields = buildJsonObject { put("name", "Sarah") },
        )
        // Une ancienne version qui ne connaît pas encore les personnes la garde pour plus tard…
        val old = JournalApplier(store, "nb", knownType = { wire -> EntityType.fromWire(wire)?.takeIf { it != EntityType.PERSON } })
        assertEquals(ApplyOutcome.DEFERRED, old.apply(entry, fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, old.replay(entry))
        assertTrue(store.states.isEmpty())

        // …la version à jour l'applique, une seule fois.
        val updated = JournalApplier(store, "nb")
        assertEquals(ApplyOutcome.APPLIED, updated.replay(entry))
        assertEquals(JsonPrimitive("Sarah"), store.states[EntityType.PERSON to "p1"]!!["name"])
        assertTrue(store.entries.getValue(entry.id).third)
        assertEquals(ApplyOutcome.DUPLICATE, updated.apply(entry, fromRemote = true))
    }

    @Test
    fun `malformed or foreign entries are rejected`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        val good = JournalEntry(
            id = UuidV7.generate(),
            notebookId = "nb",
            authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(),
            schemaVersion = 1,
            entityType = "restaurant",
            entityId = "r1",
            fields = buildJsonObject { put("name", "X") },
        )
        val bad = listOf(
            good.copy(notebookId = "autre-carnet"),
            good.copy(id = "pas-un-uuid"),
            good.copy(hlc = "n'importe quoi"),
            good.copy(authorId = "member-a"),
            good.copy(entityId = ""),
            good.copy(fields = JsonObject(emptyMap())),
        )
        bad.forEach { assertEquals(ApplyOutcome.REJECTED, applier.apply(it, fromRemote = true), it.toString()) }
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `a state that does not fit the model is rejected and nothing is recorded`() = runTest {
        val store = InMemoryJournalPersistence().apply { rejectState = { true } }
        val writer = phone("member-a", store) { 1_000L }
        assertFailsWith<IllegalStateException> {
            writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("priceLevel", "cher") })
        }
        assertTrue(store.entries.isEmpty())
    }

    /** Une entrée reçue de [author], comme si elle venait du dossier de synchro. */
    private fun remote(author: String, type: EntityType, entityId: String, fields: JsonObject) = JournalEntry(
        id = UuidV7.generate(),
        notebookId = "nb",
        authorId = author,
        hlc = Hlc(1_000, 0, author).encode(),
        schemaVersion = JournalEntry.SCHEMA_VERSION,
        entityType = type.wire,
        entityId = entityId,
        fields = fields,
    )

    @Test
    fun `fields of an unexpected shape or size are rejected`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        fun outcome(fields: JsonObject) = remote("member-b", EntityType.RESTAURANT, "r1", fields)
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("name", "x".repeat(10_001)) }), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("name", buildJsonObject { put("a", 1) }) }), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("../name", "x") }), true))
        val tooManyTags = buildJsonObject { put("tags", kotlinx.serialization.json.JsonArray(List(101) { JsonPrimitive("t") })) }
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(tooManyTags), true))
        val tags = buildJsonObject { put("tags", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("terrasse")))) }
        assertEquals(ApplyOutcome.APPLIED, applier.apply(outcome(tags), true))
    }

    @Test
    fun `a member cannot vote for tonight in the other member's name`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        fun vote(author: String, id: String, member: String) = remote(
            author,
            EntityType.TONIGHT_VOTE,
            id,
            buildJsonObject {
                put("memberId", member)
                put("evening", 20_000)
                put("restaurantIds", JsonArray(listOf(JsonPrimitive("r1"))))
            },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(vote("member-b", "vote:20000:member-a", "member-a"), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(vote("member-b", "vote:20000:member-b", "member-a"), true))
        assertEquals(ApplyOutcome.APPLIED, applier.apply(vote("member-b", "vote:20000:member-b", "member-b"), true))
        val tooMany = remote(
            "member-b",
            EntityType.TONIGHT_VOTE,
            "vote:20001:member-b",
            buildJsonObject { put("restaurantIds", JsonArray((1..4).map { JsonPrimitive("r$it") })) },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(tooMany, true))
    }

    @Test
    fun `a member cannot write the other member's opinion`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        fun opinion(id: String, member: String) = remote(
            "member-b",
            EntityType.VISIT_OPINION,
            id,
            buildJsonObject {
                put("visitId", "v1")
                put("memberId", member)
                put("text", "Bof")
            },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(opinion("opinion:v1:member-a", "member-a"), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(opinion("opinion:v1:member-a", "member-b"), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(opinion("opinion:v1:member-b", "member-a"), true))
        assertEquals(ApplyOutcome.APPLIED, applier.apply(opinion("opinion:v1:member-b", "member-b"), true))
    }

    @Test
    fun `a member cannot change the other member's name or scores`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        val renameOther = remote("member-b", EntityType.MEMBER, "member-a", buildJsonObject { put("name", "Pirate") })
        assertEquals(ApplyOutcome.REJECTED, applier.apply(renameOther, true))
        val rateForOther = remote("member-b", EntityType.RATING, "visit:v1:member-a", buildJsonObject { put("score", 1) })
        assertEquals(ApplyOutcome.REJECTED, applier.apply(rateForOther, true))
        val disguised = remote(
            "member-b",
            EntityType.RATING,
            "visit:v1:member-b",
            buildJsonObject {
                put("memberId", "member-a")
                put("score", 1)
            },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(disguised, true))

        val own =
            remote(
                "member-b",
                EntityType.RATING,
                "visit:v1:member-b",
                buildJsonObject {
                    put("memberId", "member-b")
                    put("score", 9)
                },
            )
        assertEquals(ApplyOutcome.APPLIED, applier.apply(own, true))
        assertEquals(
            ApplyOutcome.APPLIED,
            applier.apply(
                remote(
                    "member-b",
                    EntityType.MEMBER,
                    "member-b",
                    buildJsonObject {
                        put("name", "Sarah")
                    },
                ),
                true,
            ),
        )
    }

    @Test
    fun `values out of the range the app can write are rejected, for every type`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        val huge = Long.MAX_VALUE
        val bad: List<Pair<EntityType, JsonObject>> = listOf(
            EntityType.MEMBER to buildJsonObject { put("name", "x".repeat(41)) },
            EntityType.RESTAURANT to buildJsonObject { put("name", "x".repeat(101)) },
            EntityType.RESTAURANT to buildJsonObject { put("priceLevel", 9) },
            EntityType.RESTAURANT to buildJsonObject { put("latitude", 91.0) },
            EntityType.RESTAURANT to buildJsonObject { put("longitude", "nord") },
            EntityType.RESTAURANT to buildJsonObject { put("createdAt", huge) },
            EntityType.RESTAURANT to buildJsonObject { put("deletedAt", -1) },
            EntityType.RESTAURANT to buildJsonObject { put("tags", JsonArray(listOf(JsonPrimitive("x".repeat(31))))) },
            EntityType.RESTAURANT to buildJsonObject { put("closures", "2027-08-01/2027-08-15") },
            EntityType.RESTAURANT to buildJsonObject { put("closures", JsonArray(listOf(JsonPrimitive("tout le mois d'août")))) },
            EntityType.RESTAURANT to buildJsonObject { put("closures", JsonArray(List(21) { JsonPrimitive("2027-08-01/2027-08-15") })) },
            EntityType.RESTAURANT to buildJsonObject { put("diets", "vegan") },
            EntityType.RESTAURANT to buildJsonObject { put("diets", JsonArray(listOf(JsonPrimitive("Végan !")))) },
            EntityType.PERSON to buildJsonObject { put("diets", JsonArray(List(21) { JsonPrimitive("vegan") })) },
            EntityType.PERSON to buildJsonObject { put("diets", JsonArray(listOf(JsonPrimitive("x".repeat(31))))) },
            EntityType.VISIT to buildJsonObject { put("dateEpochDay", huge) },
            EntityType.VISIT to buildJsonObject { put("dateEpochDay", FieldBounds.FIRST_DAY - 1) },
            EntityType.VISIT to buildJsonObject { put("pricePaidCents", -5) },
            EntityType.VISIT to buildJsonObject { put("comment", "x".repeat(2001)) },
            EntityType.VISIT to buildJsonObject { put("inProgress", "oui") },
            EntityType.VISIT to buildJsonObject { put("inProgress", 1) },
            EntityType.VISIT to buildJsonObject { put("currency", "yen") },
            EntityType.VISIT to buildJsonObject { put("localPriceCents", -1) },
            EntityType.VISIT to buildJsonObject { put("perEuro", 0.0) },
            EntityType.VISIT to buildJsonObject { put("visitYear", 1899) },
            EntityType.VISIT to buildJsonObject { put("visitYear", 2101) },
            EntityType.VISIT to buildJsonObject { put("visitYear", "2026") },
            EntityType.VISIT to buildJsonObject { put("partySize", 0) },
            EntityType.VISIT to buildJsonObject { put("partySize", 51) },
            EntityType.VISIT to buildJsonObject { put("invitedBy", "x".repeat(201)) },
            EntityType.VISIT to buildJsonObject { put("invitedBy", 3) },
            EntityType.DISH to buildJsonObject { put("name", "x".repeat(81)) },
            EntityType.PERSON to buildJsonObject { put("name", "x".repeat(41)) },
            EntityType.VISIT_PERSON to buildJsonObject { put("visitId", "x".repeat(201)) },
            EntityType.PHOTO to buildJsonObject { put("sha256", "../../etc/passwd") },
            EntityType.PHOTO to buildJsonObject { put("width", huge) },
            EntityType.PHOTO to buildJsonObject { put("kind", "x".repeat(21)) },
            EntityType.PHOTO to buildJsonObject { put("restaurantId", 3) },
            EntityType.OUTING to buildJsonObject { put("dateEpochDay", huge) },
            EntityType.OUTING to buildJsonObject { put("minuteOfDay", 1440) },
            EntityType.OUTING to buildJsonObject { put("reminderMinutes", -60) },
            EntityType.OUTING to buildJsonObject { put("reminderMinutes", 10_081) },
            EntityType.OUTING to buildJsonObject { put("title", "x".repeat(101)) },
            EntityType.CUISINE to buildJsonObject { put("name", "x".repeat(61)) },
            EntityType.THEME_LIST to buildJsonObject { put("name", "x".repeat(41)) },
            EntityType.THEME_LIST_ITEM to buildJsonObject { put("restaurantId", "x".repeat(201)) },
            EntityType.DISH_WISH to buildJsonObject { put("name", "x".repeat(81)) },
            EntityType.NOTEBOOK_SETTINGS to buildJsonObject { put("monthlyCapCents", 0) },
            EntityType.NOTEBOOK_SETTINGS to buildJsonObject { put("monthlyCapCents", huge) },
            EntityType.DISH_WISH to buildJsonObject { put("restaurantId", 3) },
            EntityType.RESTAURANT_VERDICT to buildJsonObject { put("secondId", "x".repeat(201)) },
            EntityType.RESTAURANT_VERDICT to buildJsonObject { put("same", "oui") },
        )
        bad.forEach { (type, fields) ->
            assertEquals(ApplyOutcome.REJECTED, applier.apply(remote("member-b", type, "e1", fields), true), "$type $fields")
        }
        val opinion = buildJsonObject { put("text", "x".repeat(2001)) }
        val opinionId = "opinion:v1:member-b"
        assertEquals(ApplyOutcome.REJECTED, applier.apply(remote("member-b", EntityType.VISIT_OPINION, opinionId, opinion), true))
        val rating = buildJsonObject { put("score", 11) }
        assertEquals(ApplyOutcome.REJECTED, applier.apply(remote("member-b", EntityType.RATING, "visit:v1:member-b", rating), true))
    }

    @Test
    fun `a field from a newer version waits for an update, and what is known applies at once`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        val both = remote(
            "member-b",
            EntityType.DISH,
            "d1",
            buildJsonObject {
                put("name", "Ramen")
                put("spiciness", 99_999)
            },
        )
        val only = remote("member-b", EntityType.DISH, "d1", buildJsonObject { put("spiciness", 3) })
        assertEquals(ApplyOutcome.APPLIED, applier.apply(both, true))
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(only, true))
        val dish = EntityType.DISH to "d1"
        assertEquals(setOf("id", "name"), store.states.getValue(dish).keys)
        assertEquals(setOf("name"), store.clocks.getValue(dish).keys)
        assertFalse(store.entries.getValue(both.id).third || store.entries.getValue(only.id).third)
        assertEquals(ApplyOutcome.DEFERRED, applier.replay(both))
        // Une valeur impossible dans un champ connu fait toujours refuser l'entrée.
        val bad = remote(
            "member-b",
            EntityType.DISH,
            "d1",
            buildJsonObject {
                put("name", 3)
                put("spiciness", 3)
            },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(bad, true))
    }

    @Test
    fun `an author cannot fill the phone with entries kept for later`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        fun unknown(author: String, id: String, text: String = "x") =
            remote(author, EntityType.DISH, id, buildJsonObject { put("text", text) }).copy(entityType = "zzz")

        val outcomes = applier.applyAll(List(JournalApplier.MAX_DEFERRED + 2) { unknown("member-b", "e$it") }, true)
        assertEquals(JournalApplier.MAX_DEFERRED, outcomes.count { it == ApplyOutcome.DEFERRED })
        assertEquals(2, outcomes.count { it == ApplyOutcome.REJECTED })
        assertEquals(ApplyOutcome.REJECTED, JournalApplier(store, "nb").apply(unknown("member-b", "e"), true), "après un redémarrage")
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(unknown("member-c", "e"), true), "un autre auteur a sa place")
        // Ce qui est connu passe toujours.
        val both = remote(
            "member-b",
            EntityType.DISH,
            "d1",
            buildJsonObject {
                put("name", "Ramen")
                put("spiciness", 3)
            },
        )
        assertEquals(ApplyOutcome.APPLIED, applier.apply(both, true))
        assertEquals(
            ApplyOutcome.REJECTED,
            applier.apply(both.copy(id = UuidV7.generate(), fields = JsonObject(both.fields - "name")), true),
        )

        val big = "x".repeat(JournalApplier.MAX_TEXT_LENGTH)
        val heavy = applier.applyAll(List(600) { unknown("member-d", "h$it", big) }, true).count { it == ApplyOutcome.DEFERRED }
        assertTrue(heavy in 400..500, "$heavy")
    }

    @Test
    fun `values at the edges of what the app writes are accepted`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        val good: List<Pair<EntityType, JsonObject>> = listOf(
            // Date inconnue d'une visite importée.
            EntityType.VISIT to buildJsonObject {
                put("dateEpochDay", 0)
                put("pricePaidCents", null as Long?)
                put("partySize", null as Int?)
                put("visitYear", null as Int?)
                put("currency", "")
                put("localPriceCents", null as Long?)
                put("perEuro", null as Double?)
                put("invitedBy", "")
            },
            EntityType.VISIT to buildJsonObject {
                put("dateEpochDay", FieldBounds.LAST_DAY)
                put("pricePaidCents", 100_000_00L)
                put("partySize", 50)
                put("visitYear", 2100)
                put("currency", "JPY")
                put("localPriceCents", 12_000_00L)
                put("perEuro", 160.5)
                put("invitedBy", "person:zoe")
            },
            EntityType.OUTING to buildJsonObject {
                put("dateEpochDay", FieldBounds.FIRST_DAY)
                put("minuteOfDay", 1439)
                put("reminderMinutes", null as Int?)
            },
            EntityType.OUTING to buildJsonObject {
                put("reminderMinutes", 24 * 60)
                put("deletedAt", null as Long?)
            },
            EntityType.RESTAURANT to buildJsonObject {
                put("latitude", -90.0)
                put("longitude", 180.0)
                put("priceLevel", 4)
                put("closures", JsonArray(List(20) { JsonPrimitive("2027-08-01/2027-08-15") }))
                put("diets", JsonArray(listOf(JsonPrimitive("vegan"))))
            },
            EntityType.NOTEBOOK_SETTINGS to buildJsonObject { put("monthlyCapCents", null as Long?) },
            EntityType.NOTEBOOK_SETTINGS to buildJsonObject { put("monthlyCapCents", 100_000_00L) },
            // Un régime ajouté par une version plus récente.
            EntityType.PERSON to buildJsonObject { put("diets", JsonArray(listOf(JsonPrimitive("low_salt")))) },
            EntityType.PHOTO to buildJsonObject {
                put("sha256", "a".repeat(64))
                put("width", 1600)
                put("height", 1200)
                put("restaurantId", "resto")
                put("kind", "menu")
            },
        )
        good.forEachIndexed { i, (type, fields) ->
            assertEquals(ApplyOutcome.APPLIED, applier.apply(remote("member-b", type, "e$i", fields), true), "$type $fields")
        }
    }
}
