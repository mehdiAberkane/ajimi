package app.ajimi.domain.journal

/**
 * Horloge logique hybride (HLC) : l'heure du téléphone, un compteur pour départager deux changements
 * de la même milliseconde, et le nœud (le membre) pour départager deux téléphones.
 *
 * Sa forme texte ([encode]) se trie comme l'horloge elle-même : le serveur pourra comparer les
 * changements sans rien savoir de leur contenu.
 */
data class Hlc(val wallMillis: Long, val counter: Int, val node: String) : Comparable<Hlc> {
    init {
        require(wallMillis in 0..MAX_WALL) { "Heure hors limites" }
        require(counter in 0..MAX_COUNTER) { "Compteur hors limites" }
        require(NODE.matches(node)) { "Nœud invalide" }
    }

    fun encode(): String = "%015d-%05d-%s".format(wallMillis, counter, node)

    override fun compareTo(other: Hlc): Int = compareValuesBy(this, other, Hlc::wallMillis, Hlc::counter, Hlc::node)

    override fun toString(): String = encode()

    companion object {
        const val MAX_WALL = 999_999_999_999_999L
        const val MAX_COUNTER = 99_999
        private val NODE = Regex("^[0-9a-zA-Z-]{1,64}$")
        private val ENCODED = Regex("^(\\d{15})-(\\d{5})-([0-9a-zA-Z-]{1,64})$")

        fun parse(text: String): Hlc? {
            val match = ENCODED.matchEntire(text) ?: return null
            val (wall, counter, node) = match.destructured
            return Hlc(wall.toLong(), counter.toInt(), node)
        }
    }
}

/**
 * Distribue des [Hlc] toujours croissantes pour ce téléphone, même si son heure recule,
 * et avance après chaque changement reçu de l'autre membre.
 *
 * @param maxDriftMillis un changement reçu daté de plus loin dans le futur est refusé par [receive],
 *   pour qu'un téléphone mal réglé ne bloque pas l'horloge des autres.
 */
class HlcClock(
    private val node: String,
    private val wallClock: () -> Long = System::currentTimeMillis,
    initial: Hlc? = null,
    private val maxDriftMillis: Long = 24 * 60 * 60 * 1000L,
) {
    private var last: Hlc = initial ?: Hlc(0, 0, node)

    @Synchronized
    fun now(): Hlc {
        val wall = wallClock()
        last = if (wall > last.wallMillis) Hlc(wall, 0, node) else Hlc(last.wallMillis, last.counter + 1, node)
        return last
    }

    /** Fait avancer l'horloge après un changement reçu. Faux si [remote] est trop loin dans le futur. */
    @Synchronized
    fun receive(remote: Hlc): Boolean {
        val wall = wallClock()
        if (remote.wallMillis - wall > maxDriftMillis) return false
        val maxWall = maxOf(wall, last.wallMillis, remote.wallMillis)
        val counter = when {
            maxWall == last.wallMillis && maxWall == remote.wallMillis -> maxOf(last.counter, remote.counter) + 1
            maxWall == last.wallMillis -> last.counter + 1
            maxWall == remote.wallMillis -> remote.counter + 1
            else -> 0
        }
        last = Hlc(maxWall, counter, node)
        return true
    }

    @Synchronized
    fun last(): Hlc = last
}
