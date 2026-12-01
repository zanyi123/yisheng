package com.yisheng.app.core.db

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** List<String>（标签别名等）存 TEXT，用 JSON 编解码 */
class Converters {
    private val json = Json
    private val stringList = ListSerializer(String.serializer())

    @TypeConverter
    fun fromStringList(value: List<String>): String = json.encodeToString(stringList, value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        runCatching { json.decodeFromString(stringList, value) }.getOrDefault(emptyList())
}
