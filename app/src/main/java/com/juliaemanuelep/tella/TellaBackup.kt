package com.juliaemanuelep.tella

import org.json.JSONArray
import org.json.JSONObject

/**
 * Serialização e validação do formato de backup do TELLA.
 *
 * Mantém backupVersion=1 e os mesmos campos para preservar compatibilidade
 * com arquivos JSON já exportados e com a biblioteca armazenada na nuvem.
 */
internal fun createBackupJson(titles: List<TellaTitle>): String {
    val items = JSONArray()
    titles.forEach { title ->
        items.put(JSONObject().apply {
            put("id", title.id); put("name", title.name); put("year", title.year)
            put("genre", title.genre); put("type", title.type); put("status", title.status)
            put("season", title.season); put("episode", title.episode); put("pending", title.pending)
            put("watched", title.watched); put("rating", title.rating); put("posterUrl", title.posterUrl)
            put("summary", title.summary); put("catalogId", title.catalogId); put("catalogSource", title.catalogSource)
            put("releaseAlertsEnabled", title.releaseAlertsEnabled)
            put("reminderEnabled", title.reminderEnabled); put("reminderAtMillis", title.reminderAtMillis)
            put("reminderLeadMinutes", title.reminderLeadMinutes)
        })
    }
    return JSONObject().apply {
        put("app", "TELLA"); put("backupVersion", 1)
        put("createdAt", System.currentTimeMillis()); put("titles", items)
    }.toString(2)
}

internal fun parseBackupJson(json: String): List<TellaTitle> {
    val root = JSONObject(json)
    require(root.optString("app") == "TELLA")
    require(root.optInt("backupVersion") == 1)
    val array = root.optJSONArray("titles") ?: throw IllegalArgumentException("Biblioteca ausente.")
    require(array.length() <= 10000)
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val name = item.optString("name").trim()
            val type = item.optString("type", "series")
            require(name.isNotBlank() && (type == "series" || type == "movie"))
            add(TellaTitle(
                id = item.optInt("id", i + 1), name = name, year = item.optInt("year"),
                genre = item.optString("genre"), type = type, status = item.optString("status", "planned"),
                season = item.optInt("season", 1).coerceAtLeast(1), episode = item.optInt("episode", 1).coerceAtLeast(1),
                pending = item.optInt("pending").coerceAtLeast(0), watched = item.optInt("watched").coerceAtLeast(0),
                rating = item.optInt("rating").coerceIn(0, 5), posterUrl = item.optString("posterUrl"),
                summary = item.optString("summary"), catalogId = item.optInt("catalogId"),
                catalogSource = item.optString("catalogSource"),
                releaseAlertsEnabled = item.optBoolean("releaseAlertsEnabled", true),
                reminderEnabled = item.optBoolean("reminderEnabled", false),
                reminderAtMillis = item.optLong("reminderAtMillis", 0L).coerceAtLeast(0L),
                reminderLeadMinutes = item.optInt("reminderLeadMinutes", 0).coerceIn(0, 10080)
            ))
        }
    }
}
