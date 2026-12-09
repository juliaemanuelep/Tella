package com.juliaemanuelep.tella

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter

internal data class TellaReleaseInfo(
    val date: String,
    val episodeName: String,
    val season: Int,
    val episode: Int
)

internal fun loadReleaseInfo(context: Context): Map<Int, TellaReleaseInfo> {
    val raw = context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
        .getString("tella_series_release_info", null) ?: return emptyMap()
    return try {
        val json = JSONObject(raw)
        buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val id = keys.next().toIntOrNull() ?: continue
                val item = json.optJSONObject(id.toString()) ?: continue
                val date = item.optString("date")
                if (date.isBlank()) continue
                put(id, TellaReleaseInfo(
                    date = date,
                    episodeName = item.optString("episodeName"),
                    season = item.optInt("season"),
                    episode = item.optInt("episode")
                ))
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }
}

internal fun isUpcomingRelease(info: TellaReleaseInfo, today: LocalDate = LocalDate.now()): Boolean {
    val date = runCatching { LocalDate.parse(info.date) }.getOrNull() ?: return false
    return !date.isBefore(today)
}

internal fun releaseCountdownText(info: TellaReleaseInfo, today: LocalDate = LocalDate.now()): String? {
    val date = runCatching { LocalDate.parse(info.date) }.getOrNull() ?: return null
    val days = ChronoUnit.DAYS.between(today, date)
    val formatted = date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    return when {
        days < 0L -> "Novo episódio previsto para $formatted"
        days == 0L -> "A série volta hoje · $formatted"
        days == 1L -> "A série volta amanhã · $formatted"
        else -> "A série voltará daqui a $days dias · $formatted"
    }
}
