package com.picklecourt.app.data.db

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.picklecourt.app.engine.MatchSession

class Converters {

    @TypeConverter
    fun longListToJson(value: List<Long>?): String = gson.toJson(value ?: emptyList<Long>())

    @TypeConverter
    fun jsonToLongList(value: String?): List<Long> =
        if (value.isNullOrBlank()) emptyList()
        else gson.fromJson(value, longListType) ?: emptyList()

    @TypeConverter
    fun stringListToJson(value: List<String>?): String = gson.toJson(value ?: emptyList<String>())

    @TypeConverter
    fun jsonToStringList(value: String?): List<String> =
        if (value.isNullOrBlank()) emptyList()
        else gson.fromJson(value, stringListType) ?: emptyList()

    @TypeConverter
    fun sessionToJson(value: MatchSession): String = gson.toJson(value)

    @TypeConverter
    fun jsonToSession(value: String): MatchSession = gson.fromJson(value, MatchSession::class.java)

    companion object {
        val gson: Gson = Gson()
        private val longListType = object : TypeToken<List<Long>>() {}.type
        private val stringListType = object : TypeToken<List<String>>() {}.type
    }
}
