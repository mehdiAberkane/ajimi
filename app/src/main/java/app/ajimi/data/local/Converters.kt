package app.ajimi.data.local

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

class Converters {
    private val strings = ListSerializer(String.serializer())

    @TypeConverter
    fun fromStringList(value: List<String>): String = Json.encodeToString(strings, value)

    @TypeConverter
    fun toStringList(value: String): List<String> = runCatching { Json.decodeFromString(strings, value) }.getOrDefault(emptyList())
}
