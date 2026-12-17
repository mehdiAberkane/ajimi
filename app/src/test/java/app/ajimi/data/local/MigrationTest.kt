package app.ajimi.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import app.ajimi.di.DatabaseModule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Un téléphone resté à une ancienne version ouvre la base d'aujourd'hui sans rien perdre. Chaque schéma exporté sert de
 * départ : une nouvelle version sans migration, ou une migration qui perd des données, fait échouer ce test.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val schemas = File(System.getProperty("ajimi.schemas")!!).listFiles()!!
        .associate { it.nameWithoutExtension.toInt() to Json.parseToJsonElement(it.readText()).jsonObject.getValue("database").jsonObject }
        .toSortedMap()

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonObject.list(name: String) = (this[name] as? JsonArray).orEmpty().map { it.jsonObject }

    /** La base telle qu'Ajimi l'aurait créée à cette version, avec une ligne par table. */
    private fun create(schema: JsonObject): Map<String, Map<String, String>> {
        val file = context.getDatabasePath(AjimiDatabase.NAME).also { it.parentFile!!.mkdirs() }
        return SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (table in schema.list("entities")) {
                fun JsonObject.sql() = text("createSql").replace("\${TABLE_NAME}", table.text("tableName"))
                db.execSQL(table.sql())
                table.list("indices").forEach { db.execSQL(it.sql()) }
            }
            schema.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = schema.text("version").toInt()
            schema.list("entities").associate { table ->
                val values = ContentValues()
                table.list("fields").forEachIndexed { i, field ->
                    when (field.text("affinity")) {
                        "INTEGER" -> values.put(field.text("columnName"), i + 1)
                        "REAL" -> values.put(field.text("columnName"), i + 0.5)
                        else -> values.put(field.text("columnName"), "valeur $i")
                    }
                }
                val name = table.text("tableName")
                assertTrue(db.insert(name, null, values) > 0)
                name to db.rows(name).single()
            }
        }
    }

    private fun SQLiteDatabase.rows(table: String): List<Map<String, String>> = rawQuery("SELECT * FROM `$table`", null).use { cursor ->
        generateSequence { if (cursor.moveToNext()) cursor else null }
            .map { row -> row.columnNames.withIndex().associate { (i, name) -> name to row.getString(i) } }
            .toList()
    }

    private fun tables(version: Int) = schemas.getValue(version).list("entities").map { it.text("tableName") }.toSet()

    @Test
    fun `every past version opens today without losing anything`() {
        val current = schemas.lastKey()
        assertEquals((1..current).toList(), schemas.keys.toList())
        // Retirées exprès d'une version à l'autre : compléter en retirant une table.
        val dropped = setOf("photo_upload")

        for (version in 1..current) {
            context.deleteDatabase(AjimiDatabase.NAME)
            val before = create(schemas.getValue(version))

            // Comme dans l'app. L'ouverture migre, puis Room compare la base au schéma attendu et refuse le moindre écart.
            val room = DatabaseModule.database(context)
            try {
                assertEquals(current, room.openHelper.writableDatabase.version, "depuis la version $version")
            } finally {
                room.close()
            }

            SQLiteDatabase.openDatabase(context.getDatabasePath(AjimiDatabase.NAME).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                for ((table, row) in before - dropped) {
                    val after = db.rows(table).single()
                    assertEquals(row, after.filterKeys { it in row }, "$table depuis la version $version")
                }
                val left = db.rows("sqlite_master").filter { it["type"] == "table" }.map { it["name"] }
                assertTrue(left.containsAll(tables(current)), "depuis la version $version")
                assertTrue(dropped.none { it in left }, "depuis la version $version")
            }
        }
    }
}
