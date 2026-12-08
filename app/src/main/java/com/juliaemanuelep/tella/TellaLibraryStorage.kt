package com.juliaemanuelep.tella

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Local library persistence. Existing preference keys and fields are preserved;
// new optional fields default safely for previously saved libraries.
internal fun loadTitles(context: Context): List<TellaTitle> {
    val stored = context.getSharedPreferences("tella_library", Context.MODE_PRIVATE)
        .getString("titles", null)
    if (stored.isNullOrBlank()) return defaultTitles()
    return try {
        val array = JSONArray(stored)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(TellaTitle(
                    id = item.optInt("id"),
                    name = item.optString("name"),
                    year = item.optInt("year"),
                    genre = item.optString("genre"),
                    type = item.optString("type", "series"),
                    status = item.optString("status", "planned"),
                    season = item.optInt("season", 1),
                    episode = item.optInt("episode", 1),
                    pending = item.optInt("pending"),
                    watched = item.optInt("watched"),
                    rating = item.optInt("rating"),
                    posterUrl = item.optString("posterUrl"),
                    summary = item.optString("summary"),
                    catalogId = item.optInt("catalogId"),
                    catalogSource = item.optString("catalogSource"),
                    releaseAlertsEnabled = item.optBoolean("releaseAlertsEnabled", true),
                    reminderEnabled = item.optBoolean("reminderEnabled", false),
                    reminderAtMillis = item.optLong("reminderAtMillis", 0L),
                    reminderLeadMinutes = item.optInt("reminderLeadMinutes", 0).coerceIn(0, 10080)
                ))
            }
        }
    } catch (_: Exception) {
        defaultTitles()
    }
}

internal fun saveTitles(context: Context, titles: List<TellaTitle>) {
    val array = JSONArray()
    titles.forEach { title ->
        array.put(JSONObject().apply {
            put("id", title.id)
            put("name", title.name)
            put("year", title.year)
            put("genre", title.genre)
            put("type", title.type)
            put("status", title.status)
            put("season", title.season)
            put("episode", title.episode)
            put("pending", title.pending)
            put("watched", title.watched)
            put("rating", title.rating)
            put("posterUrl", title.posterUrl)
            put("summary", title.summary)
            put("catalogId", title.catalogId)
            put("catalogSource", title.catalogSource)
            put("releaseAlertsEnabled", title.releaseAlertsEnabled)
            put("reminderEnabled", title.reminderEnabled)
            put("reminderAtMillis", title.reminderAtMillis)
            put("reminderLeadMinutes", title.reminderLeadMinutes)
        })
    }
    context.getSharedPreferences("tella_library", Context.MODE_PRIVATE)
        .edit().putString("titles", array.toString()).apply()
}

internal fun defaultTitles() = listOf(
    TellaTitle(1, "Dark", 2017, "Mistério", "series", "watching", 3, 5, 8),
    TellaTitle(2, "The Bear", 2022, "Drama", "series", "watching", 3, 2, 5),
    TellaTitle(3, "The Last of Us", 2023, "Drama", "series", "watching", 1, 6, 3),
    TellaTitle(4, "Ruptura", 2022, "Ficção", "series", "planned"),
    TellaTitle(5, "Succession", 2018, "Drama", "series", "planned"),
    TellaTitle(6, "Duna: Parte Dois", 2024, "Ficção", "movie", "planned"),
    TellaTitle(7, "Pobres Criaturas", 2023, "Drama", "movie", "planned"),
    TellaTitle(8, "Vidas Passadas", 2023, "Romance", "movie", "planned"),
    TellaTitle(9, "Interestelar", 2014, "Ficção", "movie", "completed", rating = 5),
    TellaTitle(10, "Aftersun", 2022, "Drama", "movie", "completed", rating = 4)
)

