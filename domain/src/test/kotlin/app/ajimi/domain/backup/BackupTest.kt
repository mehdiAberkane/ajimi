package app.ajimi.domain.backup

import app.ajimi.domain.journal.JournalEntry
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BackupTest {

    private val entry = JournalEntry(
        id = "e1",
        notebookId = "n1",
        authorId = "m1",
        hlc = "000001:0000:m1",
        schemaVersion = 1,
        entityType = "restaurant",
        entityId = "r1",
        fields = buildJsonObject { put("name", JsonPrimitive("Chez Lu")) },
    )

    @Test
    fun `journal entries round-trip, one per line`() {
        val line = Backup.encodeEntry(entry)
        assertEquals(false, '\n' in line)
        assertEquals(entry, Backup.decodeEntry(line))
    }

    @Test
    fun `bad lines are refused`() {
        assertNull(Backup.decodeEntry(""))
        assertNull(Backup.decodeEntry("{pas du json"))
        assertNull(Backup.decodeEntry("x".repeat(Backup.MAX_LINE_CHARS + 1)))
    }

    @Test
    fun `the manifest is checked`() {
        val manifest = BackupManifest(notebookId = "n1", createdAt = 1, entries = 2, photos = 0)
        assertEquals(manifest, Backup.decodeManifest(Backup.encodeManifest(manifest)))
        assertNull(Backup.decodeManifest("""{"format":"autre","version":1,"notebookId":"n1","createdAt":1,"entries":0,"photos":0}"""))
        assertNull(
            Backup.decodeManifest("""{"format":"ajimi-backup","version":99,"notebookId":"n1","createdAt":1,"entries":0,"photos":0}"""),
        )
    }

    @Test
    fun `only well-named photos are accepted`() {
        val hash = "a".repeat(64)
        assertEquals(hash, Backup.photoHash("photos/$hash.webp"))
        assertNull(Backup.photoHash("photos/../$hash.webp"))
        assertNull(Backup.photoHash("photos/${"A".repeat(64)}.webp"))
        assertNull(Backup.photoHash("$hash.webp"))
    }

    @Test
    fun `a trapped name never becomes a photo (zip slip)`() {
        val hash = "a".repeat(64)
        listOf(
            "/photos/$hash.webp",
            "/data/data/app.ajimi/files/photos/$hash.webp",
            "photos/$hash.webp/../../../x.webp",
            "photos/../../$hash.webp",
            "photos/./$hash.webp",
            "photos/sub/$hash.webp",
            "photos\\..\\$hash.webp",
            "photos/$hash.webp\u0000.png",
            "photos/$hash.webp.webp",
            "photos/${hash.dropLast(1)}.webp",
            "photos/${hash}a.webp",
            "PHOTOS/$hash.webp",
        ).forEach { assertNull(Backup.photoHash(it), it) }
    }

    @Test
    fun `CSV cells are quoted and formulas are neutralised`() {
        assertEquals("Chez Lu", CsvWriter.cell("Chez Lu"))
        assertEquals("\"a;b\"", CsvWriter.cell("a;b"))
        assertEquals("\"dit \"\"top\"\"\"", CsvWriter.cell("dit \"top\""))
        assertEquals("\"23,50\"", CsvWriter.cell("23,50"))
        assertEquals("'=HYPERLINK(\"x\")".let { "\"" + it.replace("\"", "\"\"") + "\"" }, CsvWriter.cell("=HYPERLINK(\"x\")"))
        assertEquals("'+33", CsvWriter.cell("+33"))
        assertEquals("'=1+1", CsvWriter.cell("=1+1"))
        for (number in listOf("-1.5536", "-33", "-1.0E-4")) assertEquals(number, CsvWriter.cell(number))
        for (formula in listOf(
            "-1+1",
            "-A1",
            "--1",
            "-1.5;=1",
            "-",
            "-1\n=1",
        )) {
            assertEquals('\'', CsvWriter.cell(formula).trimStart('"').first(), formula)
        }
        assertEquals("\uFEFFNom;Note\r\nA;8\r\n", CsvWriter.table(listOf("Nom", "Note"), listOf(listOf("A", "8"))))
    }
}
