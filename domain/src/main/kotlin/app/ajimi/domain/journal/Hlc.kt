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
 * et avance après chaque changement reçu d'un autre membre.
 *
 * Seule exception : une heure mémorisée à plus de [maxDriftMillis] dans le futur vient d'un téléphone qui a été mal
 * réglé. La garder ferait refuser tout ce qu'il écrit jusqu'à ce que ce jour vienne : on repart de l'heure réelle (AJI-111).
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
        forgetFuture(wall)
        last = if (wall > last.wallMillis) Hlc(wall, 0, node) else next(last.wallMillis, last.counter + 1)
        return last
    }

    /**
     * Fait avancer l'horloge après un changement reçu.
     * Faux si [remote] est trop loin dans le futur, ou porte un compteur au maximum : aucun téléphone
     * n'écrit 100 000 changements dans la même milliseconde, c'est une entrée forgée (AJI-40).
     */
    @Synchronized
    fun receive(remote: Hlc): Boolean {
        val wall = wallClock()
        if (remote.wallMillis - wall > maxDriftMillis || remote.counter >= Hlc.MAX_COUNTER) return false
        forgetFuture(wall)
        val maxWall = maxOf(wall, last.wallMillis, remote.wallMillis)
        val counter = when {
            maxWall == last.wallMillis && maxWall == remote.wallMillis -> maxOf(last.counter, remote.counter) + 1
            maxWall == last.wallMillis -> last.counter + 1
            maxWall == remote.wallMillis -> remote.counter + 1
            else -> 0
        }
        last = next(maxWall, counter)
        return true
    }

    private fun forgetFuture(wall: Long) {
        if (last.wallMillis - wall > maxDriftMillis) last = Hlc(0, 0, node)
    }

    /** Le compteur plein, on passe à la milliseconde suivante plutôt que de lever (AJI-40). */
    private fun next(wall: Long, counter: Int): Hlc = if (counter > Hlc.MAX_COUNTER) Hlc(wall + 1, 0, node) else Hlc(wall, counter, node)

    @Synchronized
    fun last(): Hlc = last

    companion object {
        /** La plus grande heure mémorisée qu'on puisse reprendre à [wall], sous la forme de [Hlc.encode]. */
        fun ceiling(wall: Long): String = Hlc(wall + JournalApplier.MAX_AHEAD_MILLIS, Hlc.MAX_COUNTER, "z".repeat(64)).encode()
    }
}
