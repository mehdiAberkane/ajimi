package app.ajimi.data.journal

import androidx.room.Room
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.journal.applyAll
import app.ajimi.domain.journal.applyReceived
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * Mesure d'AJI-48 : appliquer un journal reçu, entrée par entrée puis par lots, sur la vraie base Room.
 * Lancée à la main, pas en CI :
 *   AJIMI_BENCH=50000 ./gradlew :app:testDebugUnitTest --tests '*JournalBatchBenchmarkTest' -i | grep AJI-48
 */
@RunWith(RobolectricTestRunner::class)
class JournalBatchBenchmarkTest {

    private val notebook = "0190f1a2-0000-7000-8000-000000000001"
    private val member = "0190f1a2-0000-7000-8000-00000000000a"

    private fun entries(count: Int) = List(count) { i ->
        JournalEntry(
            id = UuidV7.generate(),
            notebookId = notebook,
            authorId = member,
            hlc = Hlc(1_700_000_000_000L + i, 0, member).toString(),
            schemaVersion = JournalEntry.SCHEMA_VERSION,
            entityType = EntityType.RESTAURANT.wire,
            entityId = "r$i",
            fields = buildJsonObject {
                put("name", "Resto inventé $i")
                put("createdAt", 1_700_000_000_000L + i)
            },
        )
    }

    private suspend fun measure(label: String, count: Int, apply: suspend (JournalApplier, List<JournalEntry>) -> Unit) {
        // Sur disque, comme sur le téléphone : chaque transaction validée y coûte une écriture.
        val file = java.io.File.createTempFile("aji48", ".db").apply { delete() }
        val db = Room.databaseBuilder(RuntimeEnvironment.getApplication(), AjimiDatabase::class.java, file.absolutePath).build()
        try {
            val applier = JournalApplier(RoomJournalPersistence(db), notebook)
            val all = entries(count)
            val start = System.nanoTime()
            apply(applier, all)
            val ms = (System.nanoTime() - start) / 1_000_000
            println("AJI-48 $label : $count entrées en $ms ms")
            val saved = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM journal").use {
                it.moveToFirst()
                it.getInt(0)
            }
            assertEquals(count, saved)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test
    fun `one entry at a time against batches of 500`() = runTest(timeout = 30.minutes) {
        val count = System.getenv("AJIMI_BENCH")?.toIntOrNull()
        assumeTrue("mesure lancée à la main (AJIMI_BENCH)", count != null)
        measure("une transaction par entrée", count!!) { applier, all ->
            all.forEach { assertEquals(ApplyOutcome.APPLIED, applier.applyReceived(it, fromRemote = true)) }
        }
        measure("par lots de 500", count) { applier, all ->
            all.chunked(500).forEach { batch -> applier.applyAll(batch, fromRemote = true) }
        }
    }
}
