package app.ajimi.domain.takeout

/**
 * Un lecteur CSV (RFC 4180) : virgules par défaut, champs entre guillemets, `""` pour un guillemet,
 * retours à la ligne dans un champ, fins de ligne `\n` ou `\r\n`.
 */
internal object Csv {
    /** Les lignes de [text], au plus [maxRows] ; @return `null` si le fichier en a davantage. */
    fun parse(text: String, maxRows: Int, separator: Char = ','): List<List<String>>? {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0

        fun endField() {
            row += field.toString()
            field.setLength(0)
        }

        fun endRow(): Boolean {
            endField()
            rows += row
            row = mutableListOf()
            return rows.size <= maxRows
        }

        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                when {
                    c == '"' && text.getOrNull(i + 1) == '"' -> {
                        field.append('"')
                        i++
                    }
                    c == '"' -> quoted = false
                    else -> field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true
                    separator -> endField()
                    '\r' -> if (text.getOrNull(i + 1) != '\n' && !endRow()) return null
                    '\n' -> if (!endRow()) return null
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            if (!endRow()) return null
        }
        return rows
    }
}
