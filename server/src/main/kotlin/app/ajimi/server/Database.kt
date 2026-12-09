package app.ajimi.server

import app.ajimi.sync.SyncEnvelope
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.DriverManager
import java.util.Base64

/** Un membre d'un carnet, tel que son jeton le désigne. */
data class Member(val notebookId: String, val memberId: String)

/**
 * La base SQLite du serveur : les jetons des membres (seulement leur empreinte) et le journal de chaque
 * carnet, dans l'ordre d'arrivée. Une seule connexion, protégée par un verrou : deux téléphones par
 * carnet, c'est largement suffisant.
 */
class Database(file: Path) : AutoCloseable {
    private val connection: Connection = DriverManager.getConnection("jdbc:sqlite:${file.toAbsolutePath()}")

    init {
        connection.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=WAL")
            st.execute("PRAGMA foreign_keys=ON")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS member (
                    token_hash TEXT PRIMARY KEY,
                    notebook_id TEXT NOT NULL,
                    member_id TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
                """,
            )
            st.execute("CREATE INDEX IF NOT EXISTS member_by_id ON member(notebook_id, member_id)")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS journal (
                    seq INTEGER PRIMARY KEY AUTOINCREMENT,
                    notebook_id TEXT NOT NULL,
                    id TEXT NOT NULL,
                    author_id TEXT NOT NULL,
                    hlc TEXT NOT NULL,
                    schema_version INTEGER NOT NULL,
                    body TEXT NOT NULL,
                    UNIQUE (notebook_id, id)
                )
                """,
            )
            st.execute("CREATE INDEX IF NOT EXISTS journal_by_notebook ON journal(notebook_id, seq)")
        }
    }

    /** Crée un jeton pour ce membre et le rend : il n'est montré qu'une fois, seule son empreinte est gardée. */
    @Synchronized
    fun createToken(member: Member, now: Long = System.currentTimeMillis()): String {
        val token = TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))
        connection.prepareStatement("INSERT INTO member(token_hash, notebook_id, member_id, created_at) VALUES (?, ?, ?, ?)").use {
            it.setString(1, hash(token))
            it.setString(2, member.notebookId)
            it.setString(3, member.memberId)
            it.setLong(4, now)
            it.executeUpdate()
        }
        return token
    }

    /** Retire tous les jetons de ce membre. @return combien. */
    @Synchronized
    fun revoke(member: Member): Int =
        connection.prepareStatement("DELETE FROM member WHERE notebook_id = ? AND member_id = ?").use {
            it.setString(1, member.notebookId)
            it.setString(2, member.memberId)
            it.executeUpdate()
        }

    @Synchronized
    fun memberFor(token: String): Member? {
        if (!token.startsWith(TOKEN_PREFIX) || token.length > MAX_TOKEN_LENGTH) return null
        return connection.prepareStatement("SELECT notebook_id, member_id FROM member WHERE token_hash = ?").use { st ->
            st.setString(1, hash(token))
            st.executeQuery().use { rs -> if (rs.next()) Member(rs.getString(1), rs.getString(2)) else null }
        }
    }

    /** Ajoute les entrées qui manquent ; une entrée déjà reçue (même carnet, même id) est ignorée. */
    @Synchronized
    fun append(envelopes: List<SyncEnvelope>) {
        connection.autoCommit = false
        try {
            connection.prepareStatement(
                "INSERT OR IGNORE INTO journal(notebook_id, id, author_id, hlc, schema_version, body) VALUES (?, ?, ?, ?, ?, ?)",
            ).use { st ->
                envelopes.forEach { e ->
                    st.setString(1, e.notebookId)
                    st.setString(2, e.id)
                    st.setString(3, e.authorId)
                    st.setString(4, e.hlc)
                    st.setInt(5, e.schemaVersion)
                    st.setString(6, e.body)
                    st.addBatch()
                }
                st.executeBatch()
            }
            connection.commit()
        } catch (e: Exception) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = true
        }
    }

    /** Les entrées du carnet arrivées après [since], au plus [limit], avec leur numéro d'arrivée. */
    @Synchronized
    fun page(notebookId: String, since: Long, limit: Int): List<Pair<Long, SyncEnvelope>> =
        connection.prepareStatement(
            "SELECT seq, id, author_id, hlc, schema_version, body FROM journal WHERE notebook_id = ? AND seq > ? ORDER BY seq LIMIT ?",
        ).use { st ->
            st.setString(1, notebookId)
            st.setLong(2, since)
            st.setInt(3, limit)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(rs.getLong(1) to SyncEnvelope(rs.getString(2), notebookId, rs.getString(3), rs.getString(4), rs.getInt(5), rs.getString(6)))
                    }
                }
            }
        }

    @Synchronized
    override fun close() = connection.close()

    companion object {
        const val TOKEN_PREFIX = "ajm_"
        private const val MAX_TOKEN_LENGTH = 128
        private val random = SecureRandom()

        fun hash(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }
}
