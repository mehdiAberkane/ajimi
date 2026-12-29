package app.ajimi.data.backup

import android.net.Uri
import app.ajimi.data.NoTransports
import app.ajimi.data.TestNotebook
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.sync.KnownEntries
import app.ajimi.data.sync.OnlineRestore
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.backup.BackupManifest
import app.ajimi.domain.backup.RestoreChanges
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.Sha256
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** De l'export à la restauration, avec de vraies bases et de vrais fichiers. */
@RunWith(RobolectricTestRunner::class)
class BackupRestoreTest {
    private val notebook = UuidV7.generate()
    private val memberA = UuidV7.generate()
    private val memberB = UuidV7.generate()
    private val a = TestNotebook(notebook, memberA)
    private val file = File.createTempFile("sauvegarde", ".zip")
    private val phrase = "tomate cheval orage"
    private val photo = "une photo".encodeToByteArray()
    private val sha = Sha256.of(photo)

    @AfterTest
    fun close() {
        a.close()
        file.delete()
    }

    private suspend fun TestNotebook.put(type: EntityType, id: String, vararg fields: Pair<String, Any?>) = session.patch(
        type,
        id,
        fields.associate { (name, value) ->
            name to when (value) {
                null -> JsonNull
                is Number -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        },
    )

    private suspend fun fill() {
        a.start()
        a.put(EntityType.MEMBER, memberA, "name" to "Aki")
        a.put(EntityType.RESTAURANT, "r1", "name" to "Chez Lu", "cuisine" to "Vietnamien", "priceLevel" to 2)
        a.put(EntityType.RESTAURANT, "r1", "note" to "Goûter le « phở »\nprès de la fenêtre")
        a.put(EntityType.RESTAURANT, "r2", "name" to "Supprimé")
        a.put(EntityType.RESTAURANT, "r2", "deletedAt" to 5)
        a.put(EntityType.VISIT, "v1", "restaurantId" to "r1", "dateEpochDay" to 20_000, "pricePaidCents" to 2_350)
        a.put(EntityType.RATING, "visit:v1:$memberA", "targetType" to "visit", "targetId" to "v1", "memberId" to memberA, "score" to 8)
        a.put(EntityType.DISH, "d1", "visitId" to "v1", "name" to "Phở")
        a.photos.write(sha, photo)
        a.put(EntityType.PHOTO, "p1", "visitId" to "v1", "sha256" to sha, "width" to 10, "height" to 10)
    }

    private suspend fun export(passphrase: String? = null) = a.exporter.export(Uri.fromFile(file), passphrase)

    private suspend fun TestNotebook.restore(passphrase: String? = null) = importer.restore(Uri.fromFile(file), passphrase) {}

    /** Tout ce que le carnet montre, plus ses suppressions. */
    private suspend fun AjimiDatabase.content(): List<Any?> = with(backupDao()) {
        listOf(members(), restaurants(), visits(), dishes(), ratings(), entityDao().restaurant("r2"), entityDao().photo("p1"))
    }

    private suspend fun otherPhone(check: suspend (TestNotebook) -> Unit) = TestNotebook(notebook, memberB).use { check(it.start()) }

    @Test
    fun `a notebook comes back whole on another phone`() = runTest {
        fill()
        for (passphrase in listOf(null, phrase)) {
            assertEquals(BackupExport(entries = 9, photos = 1, restaurants = 1, visits = 1), export(passphrase))
            otherPhone { b ->
                assertEquals(
                    BackupRestore.Done(applied = 9, duplicates = 0, rejected = 0, photos = 1, badPhotos = 0),
                    b.restore(passphrase),
                )
                assertEquals(a.db.content(), b.db.content())
                assertContentEquals(photo, b.photos.read(sha))
                // À renvoyer à la synchro, en une seule demande.
                assertEquals(9, b.db.journalDao().pending(100).size)
                assertEquals(1, b.syncRequests)

                // Une deuxième fois ne change rien.
                assertEquals(
                    BackupRestore.Done(applied = 0, duplicates = 9, rejected = 0, photos = 1, badPhotos = 0),
                    b.restore(passphrase),
                )
                assertEquals(a.db.content(), b.db.content())
            }
        }
    }

    /** AJI-124 */
    @Test
    fun `photos not received yet are counted, not passed over`() = runTest {
        fill()
        a.put(EntityType.PHOTO, "p2", "visitId" to "v1", "sha256" to Sha256.of("pas encore là".encodeToByteArray()))
        assertEquals(BackupExport(entries = 10, photos = 1, restaurants = 1, visits = 1, missingPhotos = 1), export())
        otherPhone { b -> assertTrue((b.restore() as BackupRestore.Done).complete, "le fichier contient bien ce qu'il annonce") }
    }

    @Test
    fun `an export that cannot be made leaves the older backup chosen as target alone, and no draft`() = runTest {
        fill()
        val drafts = File(RuntimeEnvironment.getApplication().cacheDir, "backup")
        export()
        assertEquals(emptyList(), drafts.list().orEmpty().toList())
        val old = file.readBytes()
        drafts.deleteRecursively()
        // Plus moyen de préparer la nouvelle.
        drafts.writeText("")
        assertFailsWith<IOException> { export() }
        assertContentEquals(old, file.readBytes())
        drafts.delete()
    }

    @Test
    fun `a backup that holds less than it says, or too much to read, is not restored whole`() = runTest {
        fill()
        export()
        val whole = file.readBytes()
        val lines = journalLines()
        val announced = Backup.MANIFEST to
            Backup.encodeManifest(BackupManifest(notebookId = notebook, createdAt = 0, entries = 9, photos = 1, memberId = memberA))
        file.writeBytes(zip(announced, Backup.JOURNAL to lines.dropLast(2).joinToString("\n")))
        otherPhone { b ->
            val done = b.restore() as BackupRestore.Done
            assertEquals(listOf(7, 2, 1), listOf(done.applied, done.missingEntries, done.missingPhotos))
            assertFalse(done.complete)
        }
        file.writeBytes(whole)
        for (small in listOf<
            (
                TestNotebook,
            ) -> BackupImporter,
            >({ it.boundedImporter(maxFiles = 2) }, { it.boundedImporter(maxJournalBytes = 50) })) {
            otherPhone { b ->
                val done = small(b).restore(Uri.fromFile(file), null) {} as BackupRestore.Done
                assertTrue(done.cutShort)
                assertFalse(done.complete)
            }
        }
        otherPhone { b -> assertTrue((b.restore() as BackupRestore.Done).complete) }
    }

    @Test
    fun `what changed since the backup wins over it`() = runTest {
        fill()
        export()
        a.put(EntityType.RESTAURANT, "r1", "name" to "Chez Lu, rouvert")
        assertEquals(0, (a.restore() as BackupRestore.Done).applied)
        assertEquals("Chez Lu, rouvert", a.db.entityDao().restaurant("r1")!!.name)
    }

    @Test
    fun `writing goes on after a restore made by a phone ahead of time`() = runTest {
        fill()
        export()
        otherPhone { b ->
            b.restore()
            val entry = b.put(EntityType.RESTAURANT, "r1", "name" to "Après")
            assertEquals(entry.hlc, b.db.journalDao().maxHlc(HlcClock.ceiling(System.currentTimeMillis())))
            assertEquals("Après", b.db.entityDao().restaurant("r1")!!.name)
        }
    }

    @Test
    fun `a sealed backup needs its phrase, and damage changes nothing`() = runTest {
        fill()
        // Plus de deux blocs, pour abîmer le fichier loin de son début.
        val big = ByteArray(200_000) { (it * 31 % 251).toByte() }.also { kotlin.random.Random(1).nextBytes(it) }
        a.photos.write(Sha256.of(big), big)
        a.put(EntityType.PHOTO, "p2", "visitId" to "v1", "sha256" to Sha256.of(big))
        export(phrase)
        val sealed = file.readBytes()
        assertFalse("manifest.json" in sealed.decodeToString())
        otherPhone { b ->
            assertEquals(BackupRestore.NeedsPassphrase(wrong = false), b.restore())
            assertEquals(BackupRestore.NeedsPassphrase(wrong = true), b.restore("une autre phrase"))
            file.writeBytes(sealed.copyOf().also { it[it.size - 100] = (it[it.size - 100] + 1).toByte() })
            assertEquals(BackupRestore.Damaged, b.restore(phrase))
            file.writeBytes(sealed.copyOf(sealed.size - 100))
            assertEquals(BackupRestore.Damaged, b.restore(phrase))
            file.writeBytes(sealed.copyOf().also { it[5] = 9 })
            assertEquals(BackupRestore.NewerVersion, b.restore(phrase))
            assertEquals(0, b.db.backupDao().journalCount())
        }
    }

    @Test
    fun `other files and other notebooks are refused`() = runTest {
        a.start()
        for (bytes in listOf(ByteArray(0), "bonjour".encodeToByteArray(), zip("journal.jsonl" to ""), zip(Backup.MANIFEST to "{}"))) {
            file.writeBytes(bytes)
            assertEquals(BackupRestore.NotABackup, a.restore())
        }
        file.writeBytes(zip(manifest(UuidV7.generate()), Backup.JOURNAL to ""))
        assertEquals(BackupRestore.OtherNotebook, a.restore())
    }

    /** AJI-125 */
    @Test
    fun `photos the journal does not know are not written`() = runTest {
        fill()
        export()
        val strangers = List(20) { "inconnue $it" }
        val whole = listOf(manifest(notebook), Backup.JOURNAL to journalLines().joinToString("\n"), "photos/$sha.webp" to "une photo")
        file.writeBytes(zip(*(whole + strangers.map { "photos/${Sha256.of(it.encodeToByteArray())}.webp" to it }).toTypedArray()))
        otherPhone { b ->
            val done = b.restore() as BackupRestore.Done
            assertEquals(listOf(1, 0, 20), listOf(done.photos, done.badPhotos, done.unusedPhotos))
            assertEquals(listOf(sha), b.photos.all())
        }
    }

    /** AJI-125 */
    @Test
    fun `a restore stops writing photos past the limit, or when the phone is almost full, and says so`() = runTest {
        fill()
        val more = "une autre photo".encodeToByteArray()
        a.photos.write(Sha256.of(more), more)
        a.put(EntityType.PHOTO, "p2", "visitId" to "v1", "sha256" to Sha256.of(more))
        export()
        otherPhone { b ->
            val done = b.boundedImporter(maxPhotosBytes = more.size.toLong()).restore(Uri.fromFile(file), null) {} as BackupRestore.Done
            assertEquals(listOf(true, false, false), listOf(done.cutShort, done.lowSpace, done.complete))
            assertEquals(listOf(1, 1), listOf(done.photos, done.missingPhotos))
            assertEquals(1, b.photos.all().size)
        }
        otherPhone { b ->
            val done = b.boundedImporter(freeBytes = Backup.MIN_FREE_BYTES).restore(Uri.fromFile(file), null) {} as BackupRestore.Done
            assertEquals(listOf(false, true, false), listOf(done.cutShort, done.lowSpace, done.complete))
            assertEquals(10, done.applied, "le journal, lui, revient en entier")
            assertEquals(emptyList(), b.photos.all())
            // La place revenue, la relancer remet les photos.
            assertTrue((b.restore() as BackupRestore.Done).complete)
            assertEquals(2, b.photos.all().size)
        }
    }

    @Test
    fun `bad lines and bad photos are counted, the rest comes back`() = runTest {
        fill()
        export()
        val lines = journalLines()
        val foreign = Backup.encodeEntry(Backup.decodeEntry(lines.first())!!.copy(id = UuidV7.generate(), notebookId = UuidV7.generate()))
        val tooLong = "x".repeat(Backup.MAX_LINE_CHARS * 4 + 10)
        file.writeBytes(
            zip(
                manifest(notebook),
                Backup.JOURNAL to (listOf("pas du json", foreign, tooLong) + lines).joinToString("\n"),
                "photos/$sha.webp" to "pas la bonne photo",
                "photos/../../evil.webp" to "x",
                "/photos/${"b".repeat(64)}.webp" to "x",
                "photos/$sha.webp/../../../evil.webp" to "x",
                "autre.txt" to "ignoré",
            ),
        )
        otherPhone { b ->
            assertEquals(BackupRestore.Done(applied = 9, duplicates = 0, rejected = 3, photos = 0, badPhotos = 1), b.restore())
            assertEquals(a.db.content(), b.db.content())
            assertEquals(emptyList(), b.photos.all())
        }
    }

    @Test
    fun `a phone without a notebook takes the one of the backup, as its member`() = runTest {
        assertFailsWith<IllegalStateException> { export() }
        fill()
        export()
        TestNotebook("", "").use { empty ->
            assertEquals(9, (empty.restore() as BackupRestore.Done).applied)
            assertEquals(a.db.content(), empty.db.content())
            assertEquals(notebook, empty.meta.observe(MetaKey.NOTEBOOK_ID).first())
            assertEquals(memberA, empty.meta.observe(MetaKey.MEMBER_ID).first())
            empty.put(EntityType.RESTAURANT, "r1", "name" to "Après")
        }
        TestNotebook("", "").use { empty ->
            file.writeBytes(zip(manifest(notebook), Backup.JOURNAL to ""))
            assertEquals(BackupRestore.UnknownMember, empty.restore())
            file.writeBytes(zip(manifest(notebook, member = "moi"), Backup.JOURNAL to ""))
            assertEquals(BackupRestore.NotABackup, empty.restore())
            assertNull(empty.meta.observe(MetaKey.NOTEBOOK_ID).first())
        }
    }

    @Test
    fun `a cut or foreign backup leaves an empty phone without a notebook, and a good one then works`() = runTest {
        fill()
        export()
        val good = file.readBytes()
        val lines = journalLines()
        val stranger = manifest(notebook, member = UuidV7.generate()) to lines
        val withoutMember = manifest(notebook, memberA) to lines.filterNot { "\"member\"" in it }
        val otherName = manifest(UuidV7.generate(), memberA) to lines
        val bad = listOf(stranger, withoutMember, otherName).map { (first, journal) ->
            zip(first, Backup.JOURNAL to journal.joinToString("\n"))
        }
        // Dans les données : l'index du zip, à la fin, peut manquer sans que rien ne soit perdu.
        val data = good.toString(Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
        val cuts = listOf(0.3, 0.6, 0.9).map { good.copyOf((data * it).toInt()) }
        TestNotebook("", "").use { empty ->
            for (bytes in cuts + bad) {
                file.writeBytes(bytes)
                assertEquals(BackupRestore.Damaged, empty.restore())
                assertEquals(NotebookStatus.NotConfigured, ObserveNotebookStatus(empty.meta)().first())
                assertEquals(0, empty.db.backupDao().journalCount())
            }
            file.writeBytes(good)
            assertEquals(BackupRestore.Done(applied = 9, duplicates = 0, rejected = 0, photos = 1, badPhotos = 0), empty.restore())
            assertEquals(a.db.content(), empty.db.content())
        }
    }

    @Test
    fun `a plain backup that changes or deletes asks first, with the counts, and a sealed one does not`() = runTest {
        fill()
        val before = a.db.content()
        val hlc = HlcClock(memberB)
        fun forged(type: EntityType, id: String, vararg fields: Pair<String, JsonPrimitive>) = Backup.encodeEntry(
            JournalEntry(
                UuidV7.generate(),
                notebook,
                memberB,
                hlc.now().encode(),
                JournalEntry.SCHEMA_VERSION,
                type.wire,
                id,
                JsonObject(fields.toMap()),
            ),
        )
        val add = forged(EntityType.RESTAURANT, "r9", "name" to JsonPrimitive("Ajouté"))
        val lines = listOf(
            add,
            forged(EntityType.RESTAURANT, "r1", "deletedAt" to JsonPrimitive(9)),
            forged(EntityType.VISIT, "v1", "deletedAt" to JsonPrimitive(9)),
            forged(EntityType.DISH, "d1", "name" to JsonPrimitive("Autre")),
        )
        file.writeBytes(zip(manifest(notebook, memberB), Backup.JOURNAL to lines.joinToString("\n")))
        val changes = RestoreChanges(added = 1, changed = 1, deleted = 2, deletedRestaurants = 1, later = 0)
        assertEquals(BackupRestore.NeedsConfirmation(changes), a.restore())
        assertEquals(before, a.db.content())
        assertNull(a.db.entityDao().restaurant("r9"))

        val done = a.importer.restore(Uri.fromFile(file), null, confirmed = true) {}
        assertEquals(4, (done as BackupRestore.Done).applied)
        assertEquals(9, a.db.entityDao().restaurant("r1")!!.deletedAt)

        file.writeBytes(
            zip(
                manifest(notebook, memberB),
                Backup.JOURNAL to forged(EntityType.RESTAURANT, "r8", "name" to JsonPrimitive("Seul")),
            ),
        )
        assertEquals(1, (a.restore() as BackupRestore.Done).applied, "un simple ajout passe sans question")

        // Chiffrée : seul quelqu'un qui a la phrase a pu l'écrire.
        a.put(EntityType.RESTAURANT, "r8", "deletedAt" to 7)
        export(phrase)
        otherPhone { b ->
            b.put(EntityType.RESTAURANT, "r8", "name" to "Ici")
            assertTrue(b.restore(phrase) is BackupRestore.Done)
        }
    }

    @Test
    fun `the way back online is only in a sealed backup, and only read from one`() = runTest {
        val online = object : NoTransports() {
            val received = mutableListOf<String>()
            override suspend fun firebaseAccess(notebookId: String) = "accès secret"
            override suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) {
                received += access
            }
        }
        fill()
        a.syncRunner(online)
        export()
        val names = ZipInputStream(file.inputStream()).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertFalse(Backup.ONLINE in names)
        assertFalse("accès secret" in file.readBytes().decodeToString())

        export(phrase)
        TestNotebook("", "").use { empty ->
            empty.syncRunner(online)
            assertEquals(OnlineRestore.Back, (empty.restore(phrase) as BackupRestore.Done).online)
        }
        assertEquals(listOf("accès secret"), online.received)

        export()
        // Un zip en clair, que n'importe qui a pu écrire.
        file.writeBytes(
            zip(
                manifest(notebook, memberA),
                Backup.ONLINE to "piège",
                Backup.JOURNAL to journalLines().first { "\"member\"" in it },
            ),
        )
        TestNotebook("", "").use { empty ->
            empty.syncRunner(online)
            assertNull((empty.restore() as BackupRestore.Done).online)
        }
        assertEquals(1, online.received.size)
    }

    private fun journalLines(): List<String> = ZipInputStream(file.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }.first { it.name == Backup.JOURNAL }
        zip.readBytes().decodeToString().trim().lines()
    }

    private fun manifest(notebookId: String, member: String? = null) = Backup.MANIFEST to
        Backup.encodeManifest(BackupManifest(notebookId = notebookId, createdAt = 0, entries = 0, photos = 0, memberId = member))

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.encodeToByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()
}
