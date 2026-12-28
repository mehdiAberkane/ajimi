package app.ajimi.sync.folder

import app.ajimi.sync.Sha256

/**
 * Les lots déjà lus dans le dossier partagé (AJI-120), par auteur. Un lot peut arriver très en retard : retenir le dernier
 * nom lu ne suffirait pas. Tous les retenir grossirait sans fin.
 *
 * Les lots sont donc rangés par tranches de onze jours et demi (le début de l'heure qui ouvre leur nom). Les deux
 * dernières tranches d'un auteur gardent le nom de chaque lot. Une plus ancienne, lue en entier, ne garde que l'empreinte
 * de ses noms : si elle change, elle est relue en entier, et le journal ignore ce qu'il a déjà.
 *
 * ```
 * <membre>/<lot>.json          un lot lu
 * #<membre>/<tranche> <empreinte>    une tranche lue en entier
 * ```
 */
internal class FolderPosition private constructor(private val lines: Map<String, List<String>>) {

    /** Parmi [files], les lots de [author] déjà lus. */
    fun read(author: String, files: List<String>): Set<String> {
        val (slices, names) = lines[author].orEmpty().partition { it.startsWith(SLICE) }
        val known = slices.toSet()
        val listed = names.map { it.substringAfter('/') }.toSet()
        return files.groupBy(::sliceOf)
            .flatMap { (slice, inSlice) -> if (line(author, slice, inSlice) in known) inSlice else inSlice.filter { it in listed } }
            .toSet()
    }

    /** La même, où [author] a [files] dans le dossier et a été lu jusqu'à [read]. */
    fun with(author: String, files: List<String>, read: Set<String>): FolderPosition {
        val slices = files.groupBy(::sliceOf).toSortedMap()
        val recent = slices.keys.toList().takeLast(RECENT_SLICES).toSet()
        val updated = slices.flatMap { (slice, inSlice) ->
            if (slice !in recent && read.containsAll(inSlice)) {
                listOf(line(author, slice, inSlice))
            } else {
                inSlice.filter { it in read }.sorted().map { "$author/$it" }
            }
        }
        return FolderPosition(lines + (author to updated))
    }

    /** Sans les auteurs qui ne sont plus dans le dossier. */
    fun only(authors: Set<String>) = FolderPosition(lines.filterKeys { it in authors })

    fun encode(): String = lines.toSortedMap().values.flatten().joinToString("\n")

    companion object {
        private const val SLICE = "#"

        /** Six chiffres sur les quinze d'une heure en millisecondes : 10^9 ms. */
        private const val SLICE_DIGITS = 6
        private const val RECENT_SLICES = 2

        /** Lit aussi les positions d'avant AJI-120, qui n'ont que des noms de lots. */
        fun parse(text: String?): FolderPosition = FolderPosition(
            text.orEmpty().split('\n').filter { '/' in it }.groupBy { it.removePrefix(SLICE).substringBefore('/') },
        )

        private fun sliceOf(file: String) = file.take(SLICE_DIGITS)

        private fun line(author: String, slice: String, files: List<String>) =
            "$SLICE$author/$slice ${Sha256.of(files.sorted().joinToString("\n").encodeToByteArray()).take(32)}"
    }
}
