package app.ajimi.domain.takeout

import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.text.TextKey
import java.net.URI
import java.net.URLDecoder

/** Un lieu d'une liste enregistrée de Google Maps, ou d'un tableur ([RestaurantTable]). */
data class SavedPlace(
    val name: String,
    val url: String,
    val note: String,
    /** Ce qui identifie le lieu d'un import à l'autre : voir [GoogleSavedLists.placeKey]. */
    val key: String,
    /** La fiche entière, quand elle vient d'un tableur ; une liste Google n'a que le nom, le lien et la note. */
    val fields: RestaurantFields? = null,
)

/** Une liste enregistrée de Google Maps, telle que l'exporte Google Takeout (« Enregistré »). */
data class SavedList(
    val name: String,
    val places: List<SavedPlace>,
    /** Lignes qui ne sont pas des lieux Google Maps (articles enregistrés, lignes sans nom…). */
    val skipped: Int,
    val isTable: Boolean = false,
)

/**
 * Les listes enregistrées de Google Maps exportées par Google Takeout : un fichier CSV par liste.
 *
 * Format constaté : une description facultative suivie d'une ligne vide, puis l'en-tête
 * `Titre,Note,URL,Tags,Commentaire` (`Title,Note,URL,Tags,Comment` en anglais) et une ligne par lieu.
 * Les liens ressemblent à `https://www.google.com/maps/place/<nom>/data=!4m2!3m1!1s0x…:0x<CID>` ;
 * le CID est l'identifiant stable du lieu chez Google. Il n'y a ni adresse ni coordonnées.
 */
object GoogleSavedLists {
    const val MAX_CHARS = 2 * 1024 * 1024
    const val MAX_ROWS = 5_000
    const val LIST_NAME_MAX = 100

    private val featureId = Regex("!1s0x[0-9a-fA-F]{1,16}:0x([0-9a-fA-F]{1,16})")
    private val cidParam = Regex("[?&]cid=(\\d{1,20})(?:&|$)")
    private val googleHost = Regex("^(www\\.|maps\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$")

    /**
     * La liste contenue dans [text], nommée d'après [fileName].
     * @return `null` si ce n'est pas une liste enregistrée (pas d'en-tête reconnu) ou si le fichier est trop gros.
     */
    fun parse(fileName: String, text: String): SavedList? {
        if (text.length > MAX_CHARS) return null
        val rows = Csv.parse(text.removePrefix("\uFEFF"), MAX_ROWS + 10) ?: return null
        val headerIndex = rows.indexOfFirst(::isHeader).takeIf { it >= 0 } ?: return null
        val header = rows[headerIndex].map { it.trim().lowercase() }
        val title = header.indexOfFirst { it == "titre" || it == "title" }
        val url = header.indexOf("url")
        val notes = header.indices.filter { header[it] == "note" || header[it] == "commentaire" || header[it] == "comment" }

        val data = rows.drop(headerIndex + 1).filter { row -> row.any { it.isNotBlank() } }
        if (data.size > MAX_ROWS) return null
        var skipped = 0
        val places = data.mapNotNull { row ->
            place(
                title = row.getOrNull(title).orEmpty(),
                url = row.getOrNull(url).orEmpty().trim(),
                note = notes.mapNotNull { row.getOrNull(it)?.trim()?.takeIf(String::isNotEmpty) }.joinToString("\n"),
            ) ?: run {
                skipped++
                null
            }
        }
        return SavedList(listName(fileName), places, skipped)
    }

    /**
     * Ce qui identifie un lieu : `cid:<nombre>` quand le lien Google Maps le contient,
     * sinon `name:<nom normalisé>`.
     */
    fun placeKey(url: String, name: String): String = cid(url)?.let { "cid:$it" } ?: "name:${TextKey.of(name)}"

    /** Le CID d'un lien Google Maps, en décimal, ou `null`. */
    fun cid(url: String): String? {
        featureId.find(url)?.let { match -> return match.groupValues[1].toULongOrNull(16)?.toString() }
        return cidParam.find(url)?.groupValues?.get(1)?.toULongOrNull()?.toString()
    }

    fun isGoogleMapsUrl(url: String): Boolean {
        if (!SharedLink.isSafeUrl(url)) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.scheme?.lowercase() !in setOf("http", "https") || !googleHost.matches(host)) return false
        return host.startsWith("maps.") || uri.rawPath.orEmpty().startsWith("/maps")
    }

    private fun isHeader(row: List<String>): Boolean {
        val cells = row.map { it.trim().lowercase() }
        return "url" in cells && ("titre" in cells || "title" in cells)
    }

    private fun place(title: String, url: String, note: String): SavedPlace? {
        if (!isGoogleMapsUrl(url)) return null
        val name = RestaurantForm.line(title).ifEmpty { nameFromUrl(url) }.take(RestaurantForm.NAME_MAX).trim()
        if (name.isEmpty()) return null
        return SavedPlace(
            name = name,
            url = url,
            note = RestaurantForm.text(note).take(RestaurantForm.NOTE_MAX),
            key = placeKey(url, name),
        )
    }

    /** `…/maps/place/Chez+Zo%C3%A9/data=…` → « Chez Zoé ». */
    private fun nameFromUrl(url: String): String {
        val path = runCatching { URI(url).rawPath }.getOrNull().orEmpty()
        val segment = Regex("^/maps/(?:place|search)/([^/]+)").find(path)?.groupValues?.get(1) ?: return ""
        return runCatching { RestaurantForm.line(URLDecoder.decode(segment, Charsets.UTF_8)) }.getOrDefault("")
    }

    /** « Takeout/Enregistré/À visiter.csv » → « À visiter ». */
    fun listName(fileName: String): String = RestaurantForm.line(fileName.substringAfterLast('/').removeSuffix(".csv").removeSuffix(".CSV"))
        .take(LIST_NAME_MAX)
}
