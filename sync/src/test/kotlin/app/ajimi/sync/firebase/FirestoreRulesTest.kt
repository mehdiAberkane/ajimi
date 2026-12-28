package app.ajimi.sync.firebase

import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NotebookCipher
import app.ajimi.sync.crypto.NotebookKey
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Les règles de `firebase/firestore.rules`, jouées sur l'émulateur : chaque test a son propre carnet. */
class FirestoreRulesTest {
    private val firestore = FirestoreEmulator()
    private val notebook = uuidV7()
    private val root = "notebooks/$notebook"

    /** Un téléphone : son compte anonyme et le membre qu'il représente. */
    private inner class Phone(val memberId: String = uuidV7(), val uid: String = "compte-" + UUID.randomUUID()) {
        val client = firestore.client(uid)
        val device = "$root/devices/$uid"

        fun found(id: String = notebook): Int = client.commit(
            Write("notebooks/$id", mapOf("ownerId" to memberId, "createdAt" to ServerTime)),
            Write("notebooks/$id/devices/$uid", device(memberId, invite = null)),
        )

        fun invite(
            memberId: String,
            code: String = newCode(),
            expiresAt: Instant = Instant.now().plusSeconds(3600),
            createdBy: String = uid,
        ): Pair<Int, String> = client.commit(Write("$root/invites/$code", invitation(memberId, createdBy, expiresAt))) to code

        fun join(code: String, memberId: String = this.memberId): Int = client.commit(
            Write(device, device(memberId, code)),
            Write("$root/invites/$code", mapOf("usedBy" to uid), merge = true),
        )

        fun revoke(other: Phone): Int = client.commit(Write(other.device, mapOf("revokedAt" to ServerTime), merge = true))

        fun write(id: String = uuidV7(), change: Map<String, Any?> = emptyMap()): Int =
            client.commit(Write("$root/journal/$id", entry(this) + change))
    }

    private fun device(memberId: String, invite: String?) =
        mapOf("memberId" to memberId, "invite" to invite, "joinedAt" to ServerTime, "revokedAt" to null)

    private fun invitation(memberId: String, createdBy: String?, expiresAt: Instant) =
        mapOf("memberId" to memberId, "createdBy" to createdBy, "expiresAt" to expiresAt, "usedBy" to null)

    private fun entry(phone: Phone) = mapOf(
        "authorId" to phone.memberId,
        "deviceId" to phone.uid,
        "hlc" to hlc(phone.memberId),
        "schemaVersion" to 1,
        "body" to byteArrayOf(1, 2, 3),
        "receivedAt" to ServerTime,
    )

    private fun hlc(memberId: String, at: Instant = Instant.now()) = "%015d-%05d-%s".format(at.toEpochMilli(), 0, memberId)

    private fun newCode() = UUID.randomUUID().toString().replace("-", "")

    private fun uuidV7() = UUID.randomUUID().toString().replaceRange(14, 15, "7")

    private fun open(id: String = notebook) = assertEquals(OK, firestore.console.commit(Write("openings/$id", mapOf("note" to "test"))))

    private fun owner(): Phone {
        open()
        return Phone().also { assertEquals(OK, it.found()) }
    }

    private fun Phone.welcomes(guest: Phone): Phone {
        val (status, code) = invite(guest.memberId)
        assertEquals(OK, status)
        assertEquals(OK, guest.join(code))
        return guest
    }

    // --- Étranger ---

    @Test
    fun `a stranger reads nothing and writes nothing`() {
        val owner = owner()
        val entry = uuidV7()
        assertEquals(OK, owner.write(entry))
        val (_, code) = owner.invite(uuidV7())
        val stranger = Phone()
        val paths = listOf(root, owner.device, "$root/invites/$code", "$root/journal/$entry", "openings/$notebook", "autre/document")
        for (client in listOf(stranger.client, firestore.client(null))) {
            paths.forEach { path ->
                assertEquals(DENIED, client.get(path), "lecture de $path")
                assertEquals(DENIED, client.commit(Write(path, mapOf("x" to "1"))), "écriture de $path")
                assertEquals(DENIED, client.commit(Write(path, null)), "effacement de $path")
            }
            listOf("notebooks", "openings", "$root/devices", "$root/invites", "$root/journal").forEach {
                assertEquals(DENIED, client.list(it), "liste de $it")
            }
        }
        assertEquals(DENIED, stranger.write())
        assertEquals(DENIED, stranger.revoke(owner))
        assertEquals(DENIED, stranger.invite(stranger.memberId).first)
    }

    @Test
    fun `a member of another notebook is a stranger here`() {
        val owner = owner()
        val entry = uuidV7()
        assertEquals(OK, owner.write(entry))
        val other = uuidV7()
        open(other)
        val neighbour = Phone()
        assertEquals(OK, neighbour.found(other))
        assertEquals(DENIED, neighbour.client.get("$root/journal/$entry"))
        assertEquals(DENIED, neighbour.client.list("$root/journal"))
        assertEquals(DENIED, neighbour.write())
    }

    // --- Création du carnet ---

    @Test
    fun `a notebook is only created when the console opened it, and only once`() {
        assertEquals(DENIED, Phone().found(), "carnet non ouvert")
        val owner = owner()
        assertEquals(DENIED, Phone().found(), "carnet déjà créé")
        assertEquals(DENIED, owner.client.commit(Write(root, mapOf("ownerId" to uuidV7()), merge = true)))
        assertEquals(DENIED, owner.client.commit(Write(root, null)))
    }

    @Test
    fun `a notebook and its first phone are created together`() {
        open()
        val phone = Phone()
        val notebookOnly = Write(root, mapOf("ownerId" to phone.memberId, "createdAt" to ServerTime))
        assertEquals(DENIED, phone.client.commit(notebookOnly))
        assertEquals(DENIED, phone.client.commit(Write(phone.device, device(phone.memberId, null))))
        assertEquals(
            DENIED,
            phone.client.commit(notebookOnly, Write(phone.device, device(uuidV7(), null))),
            "autre membre que le propriétaire",
        )
        assertEquals(OK, phone.found())
    }

    @Test
    fun `a stranger who knows the owner cannot register as them`() {
        val owner = owner()
        val intruder = Phone(owner.memberId)
        assertEquals(DENIED, intruder.client.commit(Write(intruder.device, device(owner.memberId, null))))
        assertEquals(DENIED, intruder.found())
        assertEquals(DENIED, intruder.client.get(root))
    }

    @Test
    fun `a new notebook is well formed and brings in one phone only`() {
        open()
        val phone = Phone()
        val goodNotebook = mapOf("ownerId" to phone.memberId, "createdAt" to ServerTime)
        val goodDevice = device(phone.memberId, null)
        fun create(notebook: Map<String, Any?> = goodNotebook, device: Map<String, Any?> = goodDevice, vararg more: Write) =
            phone.client.commit(Write(root, notebook), Write(phone.device, device), *more)

        val past = Instant.now().minusSeconds(60)
        assertEquals(DENIED, create(notebook = goodNotebook + ("extra" to "x")), "champ en plus")
        assertEquals(DENIED, create(notebook = goodNotebook + ("createdAt" to past)), "date choisie")
        assertEquals(DENIED, create(goodNotebook + ("ownerId" to "moi"), goodDevice + ("memberId" to "moi")), "membre mal formé")
        assertEquals(DENIED, create(device = goodDevice + ("extra" to "x")), "champ en plus au téléphone")
        assertEquals(DENIED, create(device = goodDevice + ("joinedAt" to past)), "date d'entrée choisie")
        assertEquals(DENIED, create(device = goodDevice + ("revokedAt" to past)), "téléphone déjà retiré")
        assertEquals(DENIED, create(more = arrayOf(Write("$root/devices/un-autre", goodDevice))), "un autre compte au passage")
        assertEquals(OK, create())
    }

    @Test
    fun `a notebook id is a UUID even when the console opened something else`() {
        open("carnet")
        assertEquals(DENIED, Phone().found("carnet"))
    }

    // --- Invitations ---

    @Test
    fun `an invited phone joins, reads and writes`() {
        val owner = owner()
        val entry = uuidV7()
        assertEquals(OK, owner.write(entry))
        val guest = owner.welcomes(Phone())
        assertEquals(OK, guest.client.get(root))
        assertEquals(OK, guest.client.get("$root/journal/$entry"))
        assertEquals(OK, guest.client.list("$root/journal"))
        assertEquals(OK, guest.client.list("$root/devices"))
        assertEquals(OK, guest.write())
        assertEquals(guest.memberId, owner.client.fields(guest.device).text("memberId"))
    }

    @Test
    fun `a used code is refused`() {
        val owner = owner()
        val first = Phone()
        val (_, code) = owner.invite(first.memberId)
        assertEquals(OK, first.join(code))
        assertEquals(DENIED, Phone(first.memberId).join(code))
    }

    @Test
    fun `two phones racing for the same code, only one enters`() {
        val owner = owner()
        val memberId = uuidV7()
        val (_, code) = owner.invite(memberId)
        val phones = List(6) { Phone(memberId) }
        val pool = Executors.newFixedThreadPool(phones.size)
        val results = try {
            pool.invokeAll(phones.map { Callable { it.join(code) } }).map { it.get() }
        } finally {
            pool.shutdown()
        }
        assertEquals(1, results.count { it == OK }, "réponses : $results")
        assertEquals(1, phones.count { it.write() == OK })
    }

    @Test
    fun `an expired code is refused`() {
        owner()
        val guest = Phone()
        val code = newCode()
        val expired = invitation(guest.memberId, createdBy = null, expiresAt = Instant.now().minusSeconds(1))
        assertEquals(OK, firestore.console.commit(Write("$root/invites/$code", expired)))
        assertEquals(DENIED, guest.join(code))
    }

    @Test
    fun `a code is spent by joining, and joining needs the code`() {
        val owner = owner()
        val guest = Phone()
        val (_, code) = owner.invite(guest.memberId)
        assertEquals(DENIED, guest.join(newCode()), "code inventé")
        assertEquals(DENIED, guest.client.commit(Write(guest.device, device(guest.memberId, code))), "sans consommer le code")
        assertEquals(
            DENIED,
            guest.client.commit(Write("$root/invites/$code", mapOf("usedBy" to guest.uid), merge = true)),
            "code brûlé sans entrer",
        )
        assertEquals(DENIED, guest.join(code, memberId = owner.memberId), "autre membre que l'invité")
        assertEquals(OK, guest.join(code))
    }

    @Test
    fun `an invitation lasts one day at most and names its author`() {
        val owner = owner()
        val day = 24 * 3600L
        assertEquals(DENIED, owner.invite(uuidV7(), expiresAt = Instant.now().plusSeconds(day + 60)).first)
        assertEquals(DENIED, owner.invite(uuidV7(), expiresAt = Instant.now().minusSeconds(1)).first)
        assertEquals(DENIED, owner.invite(uuidV7(), createdBy = "un-autre").first)
        assertEquals(DENIED, owner.invite(uuidV7(), code = "court").first)
        assertEquals(DENIED, owner.invite("pas-un-membre").first)
        assertEquals(OK, owner.invite(uuidV7(), expiresAt = Instant.now().plusSeconds(day - 60)).first)
    }

    @Test
    fun `an invitation is well formed and not altered on the way in`() {
        val owner = owner()
        val guest = Phone()
        val good = invitation(guest.memberId, owner.uid, Instant.now().plusSeconds(3600))
        assertEquals(DENIED, owner.client.commit(Write("$root/invites/${newCode()}", good + ("extra" to "x"))))
        assertEquals(DENIED, owner.client.commit(Write("$root/invites/${newCode()}", good + ("usedBy" to guest.uid))))

        val (_, code) = owner.invite(guest.memberId)
        val altered = mapOf("usedBy" to guest.uid, "memberId" to owner.memberId)
        assertEquals(
            DENIED,
            guest.client.commit(
                Write(guest.device, device(guest.memberId, code)),
                Write("$root/invites/$code", altered, merge = true),
            ),
        )
        assertEquals(OK, firestore.console.commit(Write("$root/invites/court", good)))
        assertEquals(DENIED, guest.join("court"), "un code trop court se devine")
        assertEquals(OK, guest.join(code))
    }

    @Test
    fun `a member invites a second phone of their own but nobody else`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        assertEquals(DENIED, guest.invite(uuidV7()).first, "une nouvelle personne")
        assertEquals(DENIED, guest.invite(owner.memberId).first, "se faire passer pour le propriétaire")
        val second = guest.welcomes(Phone(guest.memberId))
        assertEquals(OK, second.write())
    }

    @Test
    fun `an invitation is cancelled by the owner or its member, not by others`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val (_, code) = owner.invite(uuidV7())
        assertEquals(DENIED, guest.client.get("$root/invites/$code"))
        assertEquals(DENIED, guest.client.commit(Write("$root/invites/$code", null)))
        assertEquals(OK, owner.client.commit(Write("$root/invites/$code", null)))
        val (_, mine) = guest.invite(guest.memberId)
        assertEquals(OK, guest.client.commit(Write("$root/invites/$mine", null)))
        assertEquals(DENIED, Phone(guest.memberId).join(mine))
    }

    @Test
    fun `the console can bring back an owner who lost every phone`() {
        val owner = owner()
        val code = newCode()
        val rescue = invitation(owner.memberId, createdBy = null, expiresAt = Instant.now().plusSeconds(3600))
        assertEquals(OK, firestore.console.commit(Write("$root/invites/$code", rescue)))
        val replacement = Phone(owner.memberId)
        assertEquals(OK, replacement.join(code))
        assertEquals(OK, replacement.revoke(owner))
        assertEquals(DENIED, owner.write())
    }

    // --- Téléphone retiré ---

    @Test
    fun `a removed phone reads nothing, writes nothing and cannot come back alone`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val entry = uuidV7()
        assertEquals(OK, guest.write(entry))
        val (_, pending) = guest.invite(guest.memberId)
        assertEquals(OK, owner.revoke(guest))

        assertEquals(DENIED, guest.client.get("$root/journal/$entry"))
        assertEquals(DENIED, guest.client.list("$root/journal"))
        assertEquals(DENIED, guest.client.get(root))
        assertEquals(DENIED, guest.write())
        assertEquals(DENIED, guest.invite(guest.memberId).first)
        assertEquals(DENIED, guest.client.commit(Write(guest.device, mapOf("revokedAt" to null), merge = true)))
        assertEquals(DENIED, owner.client.commit(Write(guest.device, mapOf("revokedAt" to null), merge = true)), "retiré pour de bon")
        assertEquals(DENIED, Phone(guest.memberId).join(pending), "invitation faite avant d'être retiré")
        assertEquals(OK, owner.client.get("$root/journal/$entry"), "ses entrées restent")

        owner.welcomes(Phone(guest.memberId)).let { assertEquals(OK, it.write()) }
    }

    // --- Membre retiré (AJI-83) ---

    private fun Phone.removes(memberId: String) = client.commit(Write("$root/removed/$memberId", mapOf("removedAt" to ServerTime)))

    @Test
    fun `a removed member loses every phone at once, even those added in a chain`() {
        val owner = owner()
        val a = owner.welcomes(Phone())
        // Il inscrit B depuis A, puis C depuis B ; et prépare une invitation de plus, avant d'être retiré.
        val b = a.welcomes(Phone(a.memberId))
        val c = b.welcomes(Phone(a.memberId))
        val (_, ready) = c.invite(a.memberId)
        val entry = uuidV7()
        assertEquals(OK, c.write(entry))

        assertEquals(OK, owner.removes(a.memberId))

        for (phone in listOf(a, b, c)) {
            assertEquals(DENIED, phone.client.get(root))
            assertEquals(DENIED, phone.client.list("$root/journal"))
            assertEquals(DENIED, phone.client.list("$root/devices"))
            assertEquals(DENIED, phone.write())
            assertEquals(DENIED, phone.invite(a.memberId).first)
            assertEquals(DENIED, phone.client.commit(phone.photo(), part()))
        }
        assertEquals(DENIED, Phone(a.memberId).join(ready), "invitation faite juste avant")
        assertEquals(DENIED, owner.invite(a.memberId).first, "pas même par le propriétaire")
        assertEquals(DENIED, owner.removes(a.memberId), "une fois")
        assertEquals(DENIED, owner.client.commit(Write("$root/removed/${a.memberId}", null)), "ni annulé")
        assertEquals(OK, owner.client.get("$root/journal/$entry"), "ses entrées restent")
        assertEquals(OK, owner.client.get("$root/removed/${a.memberId}"))

        // Quelqu'un d'autre peut toujours venir.
        owner.welcomes(Phone()).let { assertEquals(OK, it.write()) }
    }

    @Test
    fun `only the owner removes a member, never themself, at the server's time`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val other = owner.welcomes(Phone())
        assertEquals(DENIED, guest.removes(other.memberId))
        assertEquals(DENIED, guest.removes(guest.memberId))
        assertEquals(DENIED, Phone().removes(guest.memberId), "inconnu")
        assertEquals(DENIED, firestore.client(null).commit(Write("$root/removed/${guest.memberId}", mapOf("removedAt" to ServerTime))))
        assertEquals(DENIED, owner.removes(owner.memberId))
        assertEquals(DENIED, owner.removes("pas-un-membre"))
        assertEquals(
            DENIED,
            owner.client.commit(Write("$root/removed/${guest.memberId}", mapOf("removedAt" to Instant.now().minusSeconds(60)))),
        )
        assertEquals(
            DENIED,
            owner.client.commit(Write("$root/removed/${guest.memberId}", mapOf("removedAt" to ServerTime, "note" to "x"))),
        )
        assertEquals(OK, guest.write(), "rien n'a changé")
        assertEquals(OK, owner.removes(guest.memberId))
        assertEquals(OK, other.client.get("$root/removed/${guest.memberId}"), "les membres le voient")
        assertEquals(DENIED, Phone().client.get("$root/removed/${guest.memberId}"))
    }

    @Test
    fun `a member removes their own phones but not those of others`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val lost = guest.welcomes(Phone(guest.memberId))
        assertEquals(DENIED, guest.revoke(owner))
        assertEquals(OK, guest.revoke(lost))
        assertEquals(DENIED, lost.write())
        assertEquals(DENIED, guest.client.commit(Write(guest.device, mapOf("memberId" to owner.memberId), merge = true)))
        assertEquals(DENIED, guest.client.commit(Write(lost.device, null)), "l'inscription ne s'efface pas")
    }

    @Test
    fun `removing a phone changes nothing else and happens once, at the server's time`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val withMore = mapOf("revokedAt" to ServerTime, "memberId" to owner.memberId)
        assertEquals(DENIED, owner.client.commit(Write(guest.device, withMore, merge = true)))
        val past = mapOf("revokedAt" to Instant.now().minusSeconds(60))
        assertEquals(DENIED, owner.client.commit(Write(guest.device, past, merge = true)))
        assertEquals(OK, owner.revoke(guest))
        assertEquals(DENIED, owner.revoke(guest), "la date de retrait ne bouge plus")
    }

    // --- Journal ---

    @Test
    fun `nobody writes in the name of someone else`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        assertEquals(DENIED, guest.write(change = mapOf("authorId" to owner.memberId, "hlc" to hlc(owner.memberId))))
        assertEquals(DENIED, guest.write(change = mapOf("hlc" to hlc(owner.memberId))))
        assertEquals(DENIED, guest.write(change = mapOf("deviceId" to owner.uid)))
        val third = owner.welcomes(Phone())
        assertEquals(DENIED, guest.write(change = mapOf("authorId" to third.memberId, "hlc" to hlc(third.memberId))))
    }

    @Test
    fun `the owner sends the entries of a member without a phone, but signs as the sender`() {
        val owner = owner()
        val absent = uuidV7()
        val theirs = mapOf("authorId" to absent, "hlc" to hlc(absent))
        assertEquals(OK, owner.write(change = theirs))

        assertEquals(DENIED, owner.write(change = theirs + ("deviceId" to "un-autre")), "l'envoi reste signé")
        assertEquals(DENIED, owner.write(change = mapOf("authorId" to absent)), "l'horloge est celle de l'auteur")
        assertEquals(DENIED, owner.write(change = mapOf("authorId" to "x", "hlc" to hlc("x"))), "un vrai membre")
        val second = Phone(memberId = owner.memberId)
        assertEquals(OK, second.join(owner.invite(owner.memberId).second))
        assertEquals(OK, second.revoke(owner))
        assertEquals(DENIED, owner.write(change = theirs), "un téléphone retiré, même du propriétaire")
    }

    @Test
    fun `an entry is never changed nor erased, not even by its author`() {
        val owner = owner()
        val entry = uuidV7()
        assertEquals(OK, owner.write(entry))
        assertEquals(DENIED, owner.write(entry))
        assertEquals(DENIED, owner.client.commit(Write("$root/journal/$entry", mapOf("body" to byteArrayOf(9)), merge = true)))
        assertEquals(DENIED, owner.client.commit(Write("$root/journal/$entry", null)))
    }

    @Test
    fun `a clock more than a day ahead is refused`() {
        val owner = owner()
        val now = Instant.now()
        assertEquals(DENIED, owner.write(change = mapOf("hlc" to hlc(owner.memberId, now.plusSeconds(25 * 3600)))))
        assertEquals(OK, owner.write(change = mapOf("hlc" to hlc(owner.memberId, now.plusSeconds(23 * 3600)))))
        assertEquals(OK, owner.write(change = mapOf("hlc" to hlc(owner.memberId, Instant.EPOCH))), "une vieille entrée passe")
    }

    @Test
    fun `entries are bounded and well formed`() {
        val owner = owner()
        val refused = mapOf(
            "corps trop gros" to mapOf("body" to ByteArray(MAX_BODY + 1)),
            "corps vide" to mapOf("body" to ByteArray(0)),
            "corps en texte" to mapOf("body" to "texte en clair"),
            "champ en plus" to mapOf("extra" to "x"),
            "version nulle" to mapOf("schemaVersion" to 0),
            "version démesurée" to mapOf("schemaVersion" to 1001),
            "version à virgule" to mapOf("schemaVersion" to 1.5),
            "version en texte" to mapOf("schemaVersion" to "1"),
            "horloge mal formée" to mapOf("hlc" to "hier"),
            "horloge suivie d'autre chose" to mapOf("hlc" to hlc(owner.memberId) + "-x"),
            "heure de réception choisie" to mapOf("receivedAt" to Instant.now().minusSeconds(60)),
        )
        refused.forEach { (reason, change) -> assertEquals(DENIED, owner.write(change = change), reason) }
        assertEquals(DENIED, owner.write(id = "pas-un-uuid"))
        assertEquals(DENIED, owner.client.commit(Write("$root/journal/${uuidV7()}", entry(owner) - "deviceId")), "champ absent")
        assertEquals(OK, owner.write(change = mapOf("body" to ByteArray(MAX_BODY))))
    }

    @Test
    fun `an encrypted entry is stored unreadable and opens again, even the longest one`() {
        val owner = owner()
        val cipher = NotebookCipher(NotebookKey.generate(), notebook)
        // Le plus long corps accepté par le téléphone, en caractères de 3 octets.
        for (body in listOf("""{"name":"Chez Test"}""", "味".repeat(64 * 1024))) {
            val envelope = SyncEnvelope(uuidV7(), notebook, owner.memberId, hlc(owner.memberId), 1, body)
            val sealed = cipher.sealEntry(envelope)
            assertEquals(OK, owner.write(envelope.id, mapOf("hlc" to envelope.hlc, "body" to sealed)))

            val stored = owner.client.fields("$root/journal/${envelope.id}")
            val bytes = Base64.getDecoder().decode(stored.value("body", "bytesValue"))
            assertFalse(body.take(9) in bytes.decodeToString())
            val header = SyncEnvelope(
                id = envelope.id,
                notebookId = notebook,
                authorId = checkNotNull(stored.text("authorId")),
                hlc = checkNotNull(stored.text("hlc")),
                schemaVersion = checkNotNull(stored.value("schemaVersion", "integerValue")).toInt(),
                body = "",
            )
            assertEquals(envelope, cipher.openEntry(header, bytes))
        }
    }

    @Test
    fun `a batch of 500 entries passes, and one bad entry refuses it all`() {
        val owner = owner()
        val ids = List(500) { uuidV7() }
        val good = ids.map { Write("$root/journal/$it", entry(owner)) }
        // 50 seulement : le refus cite chaque entrée, et l'émulateur ne sait pas renvoyer un message plus long.
        val mixed = good.take(50) + Write("$root/journal/${uuidV7()}", entry(owner) + ("authorId" to uuidV7()))
        assertEquals(DENIED, owner.client.commit(*mixed.toTypedArray()))
        assertEquals(NOT_FOUND, owner.client.get("$root/journal/${ids.first()}"))
        assertEquals(OK, owner.client.commit(*good.toTypedArray()))
        assertEquals(OK, owner.client.get("$root/journal/${ids.last()}"))
    }

// --- Photos ---

    private val photo = "ab".repeat(32)

    private fun Phone.photo(removed: Boolean = false, size: Int = 3, name: String = photo, change: Map<String, Any?> = emptyMap()) =
        Write("$root/photos/$name", mapOf("deviceId" to uid, "size" to size, "removed" to removed, "changedAt" to ServerTime) + change)

    private fun part(n: String = "0", data: Any? = byteArrayOf(1, 2, 3)) = Write("$root/photos/$photo/parts/$n", mapOf("data" to data))

    private fun erase(n: String = "0") = Write("$root/photos/$photo/parts/$n", null)

    @Test
    fun `a photo is put, read by members only, removed, then put back`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        assertEquals(OK, owner.client.commit(owner.photo(), part()))
        val paths = listOf("$root/photos/$photo", "$root/photos/$photo/parts/0")
        paths.forEach { assertEquals(OK, guest.client.get(it)) }
        assertEquals(OK, guest.client.list("$root/photos"))
        for (client in listOf(Phone().client, firestore.client(null))) {
            paths.forEach { assertEquals(DENIED, client.get(it)) }
            assertEquals(DENIED, client.list("$root/photos"))
        }
        assertEquals(DENIED, Phone().let { it.client.commit(it.photo(name = "cd".repeat(32))) })

        assertEquals(OK, guest.client.commit(guest.photo(removed = true), erase()))
        assertEquals(OK, owner.client.commit(owner.photo(), part()))

        assertEquals(OK, owner.revoke(guest))
        paths.forEach { assertEquals(DENIED, guest.client.get(it)) }
        assertEquals(DENIED, guest.client.commit(guest.photo(removed = true), erase()))
    }

    @Test
    fun `a photo in place is never replaced, nor are its parts`() {
        val owner = owner()
        assertEquals(OK, owner.client.commit(owner.photo(), part()))
        assertEquals(DENIED, owner.client.commit(owner.photo(), part(data = byteArrayOf(9))))
        assertEquals(DENIED, owner.client.commit(part(data = byteArrayOf(9))))
        assertEquals(DENIED, owner.client.commit(erase()))
        assertEquals(DENIED, owner.client.commit(Write("$root/photos/$photo", null)))
        assertEquals(DENIED, owner.client.commit(owner.photo(removed = true, size = 4), erase()))
    }

    @Test
    fun `photos are bounded and well formed`() {
        val owner = owner()
        val refused = mapOf(
            "nom" to arrayOf(owner.photo(name = "chez-lu")),
            "déjà effacée" to arrayOf(owner.photo(removed = true)),
            "vide" to arrayOf(owner.photo(size = 0)),
            "trop grosse" to arrayOf(owner.photo(size = 5_000_001)),
            "autre compte" to arrayOf(owner.photo(change = mapOf("deviceId" to "autre"))),
            "heure choisie" to arrayOf(owner.photo(change = mapOf("changedAt" to Instant.now()))),
            "champ en plus" to arrayOf(owner.photo(change = mapOf("nom" to "Chez Lu"))),
            "morceau seul" to arrayOf(part()),
            "morceau trop gros" to arrayOf(owner.photo(size = 1_000_001), part(data = ByteArray(1_000_001))),
            "morceau en trop" to arrayOf(owner.photo(size = 1_000_000), part(), part("1")),
            "morceau mal nommé" to arrayOf(owner.photo(), part("x")),
            "morceau en texte" to arrayOf(owner.photo(), part(data = "Chez Lu")),
        )
        refused.forEach { (why, writes) -> assertEquals(DENIED, owner.client.commit(*writes), why) }
        val parts = (0..4).map { part("$it", ByteArray(1_000_000)) }.toTypedArray()
        assertEquals(OK, owner.client.commit(owner.photo(size = 5_000_000), *parts), "la plus grosse")
    }

    // --- Effacement du carnet ---

    @Test
    fun `only the owner closes the notebook, once, and only then erases it`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val entry = uuidV7()
        assertEquals(OK, guest.write(entry))
        assertEquals(OK, owner.client.commit(owner.photo(), part()))
        val (_, code) = owner.invite(uuidV7())
        val everything = listOf(
            "$root/journal/$entry",
            "$root/photos/$photo/parts/0",
            "$root/photos/$photo",
            guest.device,
            owner.device,
            root,
            "openings/$notebook",
        )
        fun refuseAll(phone: Phone, why: String) = everything.forEach {
            assertEquals(DENIED, phone.client.commit(Write(it, null)), "$why : $it")
        }
        val close = Write(root, mapOf("closedAt" to ServerTime), merge = true)

        refuseAll(owner, "pas fermé")
        val stranger = Phone()
        for (other in listOf(guest, stranger)) assertEquals(DENIED, other.client.commit(close))
        assertEquals(
            DENIED,
            owner.client.commit(Write(root, mapOf("closedAt" to Instant.now().minusSeconds(60)), merge = true)),
            "date choisie",
        )
        assertEquals(DENIED, owner.client.commit(close.copy(fields = mapOf("closedAt" to ServerTime, "ownerId" to guest.memberId))))
        assertEquals(OK, owner.client.commit(close))
        assertEquals(DENIED, owner.client.commit(close), "déjà fermé")

        refuseAll(guest, "pas le propriétaire")
        refuseAll(stranger, "inconnu")
        everything.forEach { assertEquals(DENIED, firestore.client(null).commit(Write(it, null)), "sans compte : $it") }
        val neighbourNotebook = uuidV7()
        open(neighbourNotebook)
        assertEquals(DENIED, owner.client.commit(Write("openings/$neighbourNotebook", null)), "autorisation d'un autre carnet")

        assertEquals(OK, owner.client.commit(*(everything + "$root/invites/$code").map { Write(it, null) }.toTypedArray()))
        assertEquals(DENIED, guest.found(), "un ancien membre ne le recrée pas")
    }

    @Test
    fun `a removed phone of the owner erases nothing`() {
        val owner = owner()
        val second = owner.welcomes(Phone(owner.memberId))
        assertEquals(OK, owner.client.commit(Write(root, mapOf("closedAt" to ServerTime), merge = true)))
        assertEquals(OK, owner.revoke(second))
        assertEquals(DENIED, second.client.commit(Write(root, null)))
        assertEquals(DENIED, second.client.commit(Write("openings/$notebook", null)))
    }

    // --- Instantané du journal (AJI-110) ---

    private fun snapshotWrites(id: String, until: Instant, by: Phone, parts: Int = 1, extra: Map<String, Any?> = emptyMap()) = arrayOf(
        Write("$root/snapshots/$id", mapOf("deviceId" to by.uid, "parts" to parts, "coversUntil" to until, "madeAt" to ServerTime)),
        Write(root, mapOf("snapshot" to id, "compactedUntil" to until) + extra, merge = true),
    )

    private fun Phone.part(snapshot: String, n: String = "0", size: Int = 10): Int =
        client.commit(Write("$root/snapshots/$snapshot/parts/$n", mapOf("data" to ByteArray(size) { 7 })))

    @Test
    fun `only the owner publishes a snapshot, together with the notebook pointing at it`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val until = Instant.now().minusSeconds(7200)
        val first = uuidV7()

        assertEquals(DENIED, guest.part(first), "morceau d'un membre")
        assertEquals(DENIED, owner.part(first, n = "20"), "morceau de trop")
        assertEquals(DENIED, owner.part(first, size = 1_000_001), "morceau trop gros")
        assertEquals(DENIED, owner.part("pas-un-uuid"), "nom invalide")
        assertEquals(OK, owner.part(first))
        assertEquals(OK, owner.part(first, n = "19"))

        val (meta, pointer) = snapshotWrites(first, until, owner)
        assertEquals(DENIED, owner.client.commit(meta), "sans que le carnet pointe vers lui")
        assertEquals(DENIED, owner.client.commit(pointer), "un carnet qui pointe vers un instantané absent")
        assertEquals(DENIED, guest.client.commit(*snapshotWrites(first, until, guest)), "publié par un membre")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(first, Instant.now().plusSeconds(3600), owner)), "couvre l'avenir")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(first, Instant.now().minusSeconds(3500), owner)), "moins d'une heure")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(first, until, owner, parts = 21)), "trop de morceaux")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(first, until, guest)), "au nom d'un autre téléphone")
        assertEquals(
            DENIED,
            owner.client.commit(*snapshotWrites(first, until, owner, extra = mapOf("ownerId" to guest.memberId))),
            "avec un autre champ du carnet",
        )
        assertEquals(
            DENIED,
            owner.client.commit(meta, pointer.copy(fields = mapOf("snapshot" to first, "compactedUntil" to until.minusSeconds(1)))),
            "le carnet et l'instantané ne disent pas la même chose",
        )
        assertEquals(
            DENIED,
            owner.client.commit(meta.copy(fields = meta.fields!! + ("madeAt" to until)), pointer),
            "fait à une autre heure que maintenant",
        )
        assertEquals(OK, owner.client.commit(meta, pointer))

        assertEquals(OK, guest.client.get("$root/snapshots/$first"))
        assertEquals(OK, guest.client.get("$root/snapshots/$first/parts/0"))
        assertEquals(DENIED, Phone().client.get("$root/snapshots/$first"), "lu par un inconnu")
        assertEquals(DENIED, owner.part(first, n = "1"), "morceau ajouté après la publication")
        assertEquals(
            DENIED,
            owner.client.commit(Write("$root/snapshots/$first/parts/0", mapOf("data" to byteArrayOf(1)))),
            "morceau remplacé",
        )
        assertEquals(DENIED, owner.client.commit(Write("$root/snapshots/$first", mapOf("parts" to 2), merge = true)), "modifié")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(first, until.plusSeconds(1), owner)), "republié")
        assertEquals(DENIED, owner.client.commit(Write("$root/snapshots/$first", null)), "l'instantané en cours effacé")

        val second = uuidV7()
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(second, until, owner)), "ne va pas plus loin")
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(second, until.minusSeconds(30), owner)), "revient en arrière")
        assertEquals(OK, owner.client.commit(*snapshotWrites(second, until.plusSeconds(30), owner)))
        assertEquals(DENIED, guest.client.commit(Write("$root/snapshots/$first/parts/0", null)), "effacé par un membre")
        assertEquals(DENIED, guest.client.commit(Write("$root/snapshots/$first", null)), "effacé par un membre")
        assertEquals(OK, owner.client.commit(Write("$root/snapshots/$first/parts/0", null), Write("$root/snapshots/$first", null)))
        assertEquals(DENIED, owner.client.commit(Write("$root/snapshots/$second", null)), "l'instantané en cours effacé")

        assertEquals(OK, owner.client.commit(Write(root, mapOf("closedAt" to ServerTime), merge = true)))
        assertEquals(DENIED, owner.client.commit(*snapshotWrites(uuidV7(), until.plusSeconds(50), owner)), "carnet fermé")
    }

    @Test
    fun `a phone says how far it has read, for itself only and only forward`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        fun Phone.seen(at: Instant, of: Phone = this, extra: Map<String, Any?> = emptyMap()) =
            client.commit(Write(of.device, mapOf("seenUntil" to at) + extra, merge = true))
        val now = Instant.now()

        assertEquals(DENIED, guest.seen(now.plusSeconds(3600)), "dans l'avenir")
        assertEquals(DENIED, guest.seen(now.minusSeconds(60), extra = mapOf("revokedAt" to ServerTime)), "en se retirant en même temps")
        assertEquals(DENIED, guest.seen(now.minusSeconds(60), extra = mapOf("memberId" to owner.memberId)), "en changeant de membre")
        assertEquals(DENIED, owner.seen(now.minusSeconds(60), of = guest), "pour un autre téléphone, même du propriétaire")
        assertEquals(DENIED, guest.client.commit(Write(guest.device, mapOf("seenUntil" to "hier"), merge = true)), "pas une heure")
        assertEquals(OK, guest.seen(now.minusSeconds(60)))
        assertEquals(DENIED, guest.seen(now.minusSeconds(120)), "en arrière")
        assertEquals(DENIED, guest.seen(now.minusSeconds(60)), "sur place")
        assertEquals(OK, guest.seen(now.minusSeconds(30)))
        assertEquals(OK, owner.revoke(guest))
        assertEquals(DENIED, guest.seen(now.minusSeconds(10)), "téléphone retiré")
    }

    @Test
    fun `the owner erases only the entries a snapshot covers`() {
        val owner = owner()
        val guest = owner.welcomes(Phone())
        val old = uuidV7()
        val written = entry(guest) + ("receivedAt" to Instant.now().minusSeconds(7200))
        assertEquals(OK, firestore.console.commit(Write("$root/journal/$old", written)))
        assertEquals(DENIED, owner.client.commit(Write("$root/journal/$old", null)), "sans instantané")
        val snapshot = uuidV7()
        assertEquals(OK, owner.client.commit(*snapshotWrites(snapshot, Instant.now().minusSeconds(3700), owner)))
        val recent = uuidV7()
        assertEquals(OK, guest.write(recent))

        assertEquals(DENIED, guest.client.commit(Write("$root/journal/$old", null)), "par un membre, même son auteur")
        assertEquals(DENIED, owner.client.commit(Write("$root/journal/$recent", null)), "arrivée après l'instantané")
        assertEquals(OK, owner.client.commit(Write("$root/journal/$old", null)))
    }

    private companion object {
        const val OK = 200
        const val DENIED = 403
        const val NOT_FOUND = 404
        const val MAX_BODY = (64 * 3 + 1) * 1024
    }
}
