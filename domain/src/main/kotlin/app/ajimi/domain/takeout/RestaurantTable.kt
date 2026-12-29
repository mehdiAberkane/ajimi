package app.ajimi.domain.takeout

import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.person.Diets
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.RestaurantDraft
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.text.TextKey

/**
 * Un tableur de restos (AJI-165) : le `restaurants.csv` de la sauvegarde, ou celui d'un ami. Une ligne par resto ; les
 * colonnes sont reconnues à leur titre, dans n'importe quel ordre, et seul le nom est obligatoire.
 */
object RestaurantTable {
    private enum class Column(vararg val titles: String) {
        NAME("nom", "name", "restaurant", "resto", "nom du restaurant", "nom du resto", "titre", "title"),
        ADDRESS("adresse", "address"),
        DISTRICT("quartier", "district", "ville", "city", "neighborhood"),
        CUISINE("cuisine", "type de cuisine", "type"),
        PRICE("prix", "gamme de prix", "price", "budget"),
        TAGS("tags", "etiquettes"),
        RECOMMENDED_BY("recommande par", "recommended by"),
        NOTE("note", "notes", "note libre", "commentaire", "commentaires", "comment", "comments", "remarque", "remarques"),
        HOURS("horaires", "hours", "opening hours"),
        CLOSURES("fermetures", "closures"),
        DIETS("regimes", "diets"),
        LINK("lien", "url", "link", "site", "site web", "website"),
        LATITUDE("latitude", "lat"),
        LONGITUDE("longitude", "lng", "lon", "long"),
        STATUS("etat", "etat du lieu", "status"),
        PHONE("telephone", "tel", "phone"),
        BOOKING("reservation", "lien de reservation", "booking"),
    }

    /** Ce qu'une liste Google n'a pas : sans elles, « Titre, Note, URL » est une liste Google. */
    private val beyondGoogle = Column.entries - setOf(Column.NAME, Column.NOTE, Column.TAGS, Column.LINK)
    private val separators = listOf(';', ',', '\t')

    /** Avant l'en-tête, un tableur peut avoir un titre ou une ligne vide. */
    private const val HEADER_WITHIN = 10

    /** Les caractères que [app.ajimi.domain.backup.CsvWriter] protège d'une apostrophe. */
    private const val GUARDED = "=+-@\t\r"

    private class Table(val columns: Map<Column, List<Int>>, val rows: List<List<String>>)

    /** Ce que contient [text] : une liste enregistrée de Google Maps, ou un tableur de restos ; `null` si rien n'est reconnu. */
    fun parseAny(fileName: String, text: String): SavedList? {
        val google = GoogleSavedLists.parse(fileName, text)
        if (text.length > GoogleSavedLists.MAX_CHARS) return null
        val table = table(text)
        // Les articles et autres liens d'un export Google ne sont pas des restos : on ne les reprend pas par ce biais.
        if (table == null || (google != null && beyondGoogle.none { it in table.columns })) return google
        var skipped = 0
        val places = table.rows.mapNotNull { row -> place(table, row) ?: null.also { skipped++ } }.distinctBy { it.key }
        return SavedList(GoogleSavedLists.listName(fileName), places, skipped, isTable = true)
    }

    /** Le séparateur est celui qui fait reconnaître le plus de colonnes. */
    private fun table(text: String): Table? = separators.mapNotNull { read(text, it) }.maxByOrNull { it.columns.size }

    private fun read(text: String, separator: Char): Table? {
        val rows = Csv.parse(text.removePrefix("\uFEFF"), GoogleSavedLists.MAX_ROWS + HEADER_WITHIN, separator) ?: return null
        val index = rows.take(HEADER_WITHIN).indexOfFirst { Column.NAME in columns(it) }.takeIf { it >= 0 } ?: return null
        if (isOwnVisitsOrDishes(rows[index])) return null
        val data = rows.drop(index + 1).filter { row -> row.any { it.isNotBlank() } }
        return Table(columns(rows[index]), data).takeIf { data.size <= GoogleSavedLists.MAX_ROWS }
    }

    private fun columns(header: List<String>): Map<Column, List<Int>> = header
        .mapIndexedNotNull { i, title -> TextKey.of(title).let { key -> Column.entries.firstOrNull { key in it.titles } }?.to(i) }
        .groupBy({ it.first }, { it.second })

    /** `visites.csv` et `plats.csv` de la sauvegarde : une ligne par visite ou par plat, pas par resto. */
    private fun isOwnVisitsOrDishes(header: List<String>): Boolean {
        val titles = header.map(TextKey::of)
        return titles.take(2) == listOf("restaurant", "date") && (titles.getOrNull(2) == "plat" || titles.getOrNull(2) == "prix paye (€)")
    }

    private fun place(table: Table, row: List<String>): SavedPlace? {
        fun cells(column: Column) = table.columns[column].orEmpty().mapNotNull { i ->
            row.getOrNull(i)?.let(::unguard)?.trim()?.takeIf(String::isNotEmpty)
        }

        fun cell(column: Column) = cells(column).firstOrNull().orEmpty()
        val url = cell(Column.LINK)
        val phone = cell(Column.PHONE)
        val booking = cell(Column.BOOKING)
        val phoneOk = PhoneNumber.dial(phone) != null
        // Ce que la fiche ne sait pas ranger n'est pas perdu : il rejoint la note.
        val leftovers = listOfNotNull(
            url.takeIf { it.isNotEmpty() && !SharedLink.isSafeUrl(it) },
            phone.takeIf { it.isNotEmpty() && !phoneOk },
            booking.takeIf { it.isNotEmpty() && !SharedLink.isSafeUrl(it) },
        )
        val draft = RestaurantDraft(
            name = short(cell(Column.NAME), RestaurantForm.NAME_MAX),
            address = short(cell(Column.ADDRESS), RestaurantForm.ADDRESS_MAX),
            district = short(cell(Column.DISTRICT), RestaurantForm.SHORT_MAX),
            cuisine = short(cell(Column.CUISINE), RestaurantForm.SHORT_MAX),
            priceLevel = price(cell(Column.PRICE)),
            tags = cell(Column.TAGS),
            recommendedBy = short(cell(Column.RECOMMENDED_BY), RestaurantForm.SHORT_MAX),
            note = RestaurantForm.text((cells(Column.NOTE) + leftovers).joinToString("\n")).take(RestaurantForm.NOTE_MAX),
            sourceUrl = url.takeIf(SharedLink::isSafeUrl).orEmpty(),
            latitude = coordinate(cell(Column.LATITUDE)),
            longitude = coordinate(cell(Column.LONGITUDE)),
            openingHours = short(cell(Column.HOURS), OpeningHours.MAX_LENGTH),
            closures = cell(Column.CLOSURES).split(',').map(String::trim),
            diets = Diets.parse(cell(Column.DIETS)),
            status = status(cell(Column.STATUS)),
            phone = phone.takeIf { phoneOk }.orEmpty(),
            bookingUrl = booking.takeIf(SharedLink::isSafeUrl).orEmpty(),
        )
        val fields = (RestaurantForm.validate(draft) as? RestaurantForm.Result.Valid)?.fields ?: return null
        // Deux restos du même nom, à deux adresses, sont deux lignes différentes.
        val key = GoogleSavedLists.cid(fields.sourceUrl)?.let { "cid:$it" } ?: with(fields) {
            "row:" + listOf(name, address, district, sourceUrl, "$latitude", "$longitude").joinToString("|", transform = TextKey::of)
        }
        return SavedPlace(fields.name, fields.sourceUrl, fields.note, key, fields)
    }

    private fun short(text: String, max: Int) = RestaurantForm.line(text).take(max).trim()

    /** « '-73.98 » → « -73.98 » : l'apostrophe qui empêche un tableur d'y lire une formule. */
    private fun unguard(cell: String) = if (cell.startsWith("'") && cell.getOrNull(1)?.let { it in GUARDED } == true) cell.drop(1) else cell

    private fun coordinate(text: String): Double? = text.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    /** « €€ », « $$ » ou « 2 ». Un montant (« 35 € ») ne dit pas la gamme. */
    private fun price(text: String): Int? {
        val level = if (text.isNotEmpty() && text.all { it == '€' || it == '$' }) text.length else text.toIntOrNull()
        return level?.takeIf { it in RestaurantForm.PRICE_MIN..RestaurantForm.PRICE_MAX }
    }

    private fun status(text: String): PlaceStatus = when (TextKey.of(text)) {
        "en travaux" -> PlaceStatus.WORKS
        "ferme definitivement", "ferme" -> PlaceStatus.CLOSED
        else -> PlaceStatus.OPEN
    }
}
