package com.juliaemanuelep.tella

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Local library persistence. Preference key and JSON fields remain unchanged
// to preserve existing installations and user data.
private fun parseStoredTitles(stored: String): List<TellaTitle> {
    val array = JSONArray(stored)
    val parsed = buildList {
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
                lastWatchedAt = item.optLong("lastWatchedAt", if (item.optInt("watched") > 0 || (item.optString("type") == "movie" && item.optString("status") == "completed")) System.currentTimeMillis() else 0L),
                favorite = item.optBoolean("favorite", false),
                watchedMinutes = item.optInt("watchedMinutes", 0).coerceAtLeast(0)
            ))
        }
    }
    return ensureUniqueTitleIds(parsed)
}

internal fun loadTitles(context: Context): List<TellaTitle> {
    val prefs = context.getSharedPreferences("tella_library", Context.MODE_PRIVATE)
    val stored = prefs.getString("titles", null) ?: return defaultTitles()
    return try {
        parseStoredTitles(stored)
    } catch (_: Exception) {
        // Recover the most recent known-good copy before falling back to sample data.
        val recovery = prefs.getString("titles_recovery", null)
        val recovered = try {
            if (recovery.isNullOrBlank()) null else parseStoredTitles(recovery)
        } catch (_: Exception) {
            null
        }
        if (recovered != null) {
            prefs.edit().putString("titles", recovery).apply()
            recovered
        } else {
            // Keep the damaged bytes so a later repair never silently destroys them.
            prefs.edit().putString("titles_corrupt_backup", stored).apply()
            defaultTitles()
        }
    }
}

internal fun saveTitles(context: Context, titles: List<TellaTitle>) {
    val prefs = context.getSharedPreferences("tella_library", Context.MODE_PRIVATE)
    val current = prefs.getString("titles", null)
    val editor = prefs.edit()
    if (!current.isNullOrBlank()) {
        try {
            parseStoredTitles(current)
            editor.putString("titles_recovery", current)
        } catch (_: Exception) {
            // Preserve malformed content separately; never treat it as a valid recovery point.
            editor.putString("titles_corrupt_backup", current)
            val recovery = prefs.getString("titles_recovery", null)
            if (!recovery.isNullOrBlank()) {
                try {
                    parseStoredTitles(recovery)
                    editor.putString("titles", recovery)
                } catch (_: Exception) {
                    // The current library will be replaced, but both raw copies remain preserved.
                }
            }
        }
    }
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
            put("lastWatchedAt", title.lastWatchedAt)
            put("favorite", title.favorite)
            put("watchedMinutes", title.watchedMinutes)
        })
    }
    editor.putString("titles", array.toString()).apply()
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



// Combina bibliotecas locais e da nuvem sem descartar títulos exclusivos.
// Para títulos repetidos, mantém o registro com progresso mais avançado.
internal fun mergeTitleLibraries(local: List<TellaTitle>, cloud: List<TellaTitle>): List<TellaTitle> {
    fun identity(title: TellaTitle): String {
        val normalizedName = title.name.trim().lowercase().replace(Regex("\\s+"), " ")
        return if (title.catalogId > 0 && title.catalogSource.isNotBlank()) {
            // Inclui nome e ano para impedir que IDs repetidos no catálogo fundam filmes distintos.
            "${title.type}:catalog:${title.catalogSource.lowercase()}:${title.catalogId}:${normalizedName}:${title.year}"
        } else {
            "${title.type}:name:${normalizedName}:${title.year}"
        }
    }

    fun progressCompare(a: TellaTitle, b: TellaTitle): Int {
        val watched = a.watched.compareTo(b.watched)
        if (watched != 0) return watched
        val season = a.season.compareTo(b.season)
        if (season != 0) return season
        return a.episode.compareTo(b.episode)
    }

    val mergedByIdentity = linkedMapOf<String, TellaTitle>()
    (local + cloud).forEach { incoming ->
        val key = identity(incoming)
        val existing = mergedByIdentity[key]
        if (existing == null) {
            mergedByIdentity[key] = incoming
        } else {
            val progress = if (progressCompare(incoming, existing) > 0) incoming else existing
            val completedStatus = if (existing.status == "completed" || incoming.status == "completed") {
                "completed"
            } else {
                progress.status
            }
            mergedByIdentity[key] = progress.copy(
                id = existing.id,
                name = existing.name.ifBlank { incoming.name },
                year = if (existing.year > 0) existing.year else incoming.year,
                genre = existing.genre.ifBlank { incoming.genre },
                status = completedStatus,
                pending = progress.pending,
                watched = maxOf(existing.watched, incoming.watched),
                rating = maxOf(existing.rating, incoming.rating),
                posterUrl = existing.posterUrl.ifBlank { incoming.posterUrl },
                summary = existing.summary.ifBlank { incoming.summary },
                catalogId = if (existing.catalogId > 0) existing.catalogId else incoming.catalogId,
                catalogSource = existing.catalogSource.ifBlank { incoming.catalogSource },
                lastWatchedAt = maxOf(existing.lastWatchedAt, incoming.lastWatchedAt),
                favorite = existing.favorite || incoming.favorite
            )
        }
    }

    val usedIds = mutableSetOf<Int>()
    var nextId = (mergedByIdentity.values.maxOfOrNull { it.id } ?: 0) + 1
    return mergedByIdentity.values.map { title ->
        if (usedIds.add(title.id)) title
        else {
            while (!usedIds.add(nextId)) nextId++
            title.copy(id = nextId++)
        }
    }
}
