package com.juliaemanuelep.tella

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

private const val RELEASE_CHANNEL_ID = "tella_releases"
private const val RELEASE_WORK_NAME = "tella_daily_release_check"

object ReleaseNotificationScheduler {
    fun schedule(context: Context) {
        val prefs = context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("notifications_enabled", true)) return
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val manager = WorkManager.getInstance(context)
        val initialRequest = OneTimeWorkRequestBuilder<ReleaseCheckWorker>()
            .setConstraints(constraints)
            .build()
        manager.enqueueUniqueWork("tella_initial_release_check", ExistingWorkPolicy.KEEP, initialRequest)
        val request = PeriodicWorkRequestBuilder<ReleaseCheckWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        manager.enqueueUniquePeriodicWork(
            RELEASE_WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(RELEASE_WORK_NAME)
    }
}

class ReleaseCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = applicationContext.getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
        if (!settings.getBoolean("notifications_enabled", true)) return@withContext Result.success()
        createNotificationChannel()
        val stored = applicationContext.getSharedPreferences("tella_library", Context.MODE_PRIVATE)
            .getString("titles", null) ?: return@withContext Result.success()
        val titles = try { JSONArray(stored) } catch (_: Exception) { return@withContext Result.success() }
        val today = LocalDate.now()
        val apiKey = settings.getString("tmdb_api_key", "").orEmpty()

        try {
            val releaseInfo = JSONObject()
            for (i in 0 until titles.length()) {
                val item = titles.optJSONObject(i) ?: continue
                if (item.optString("status") == "completed") continue
                val name = item.optString("name", "Título")
                val catalogId = item.optInt("catalogId")
                val source = item.optString("catalogSource")
                val localTitleId = item.optInt("id")
                if (item.optString("type") == "series") {
                    val showId = if (catalogId > 0) catalogId else runCatching { findTvMazeShowId(name) }.getOrNull() ?: 0
                    if (showId > 0) {
                        val next = checkSeries(name, showId, today, item.optBoolean("releaseAlertsEnabled", true))
                        if (next != null) releaseInfo.put(localTitleId.toString(), next)
                    }
                } else if (source == "tmdb" && catalogId > 0 && apiKey.isNotBlank()) {
                    checkMovie(name, catalogId, apiKey, today)
                }
            }
            settings.edit().putString("tella_series_release_info", releaseInfo.toString()).apply()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun findTvMazeShowId(name: String): Int {
        val encoded = URLEncoder.encode(name, "UTF-8")
        val results = JSONArray(getJson("https://api.tvmaze.com/search/shows?q=$encoded"))
        for (i in 0 until results.length()) {
            val show = results.optJSONObject(i)?.optJSONObject("show") ?: continue
            if (show.optString("name").equals(name, ignoreCase = true)) return show.optInt("id")
        }
        return 0
    }

    private fun checkSeries(name: String, showId: Int, today: LocalDate, sendAlerts: Boolean): JSONObject? {
        val episodes = JSONArray(getJson("https://api.tvmaze.com/shows/$showId/episodes"))
        var nextEpisode: JSONObject? = null
        var nextDate: LocalDate? = null
        for (i in 0 until episodes.length()) {
            val episode = episodes.optJSONObject(i) ?: continue
            val date = runCatching { LocalDate.parse(episode.optString("airdate")) }.getOrNull() ?: continue
            if (!date.isBefore(today) && (nextDate == null || date.isBefore(nextDate))) {
                nextDate = date
                nextEpisode = episode
            }
            if (!sendAlerts) continue
            val days = ChronoUnit.DAYS.between(today, date)
            if (days !in -1L..7L) continue
            val season = episode.optInt("season")
            val number = episode.optInt("number")
            val episodeName = episode.optString("name").ifBlank { "Novo episódio" }
            val eventType = if (days <= 0L) "lancado" else "previsto"
            val key = "tvmaze_${showId}_${season}_${number}_${date}_${eventType}"
            val message = if (days <= 0L) {
                "$episodeName — temporada $season, episódio $number já foi lançado."
            } else {
                "$episodeName — temporada $season, episódio $number em $date."
            }
            notifyOnce(key, name, message)
        }
        val upcoming = nextEpisode ?: return null
        val date = nextDate ?: return null
        val daysUntilReturn = ChronoUnit.DAYS.between(today, date)
        if (sendAlerts && daysUntilReturn in 0L..7L) {
            val event = when (daysUntilReturn) {
                0L -> "hoje"
                1L -> "amanhã"
                else -> "daqui a $daysUntilReturn dias"
            }
            val key = "tvmaze_" + showId + "_" + date + "_retorno"
            notifyOnce(key, name, "A série voltará $event ($date).")
        }
        return JSONObject().apply {
            put("date", date.toString())
            put("episodeName", upcoming.optString("name"))
            put("season", upcoming.optInt("season"))
            put("episode", upcoming.optInt("number"))
        }
    }

    private fun checkMovie(name: String, movieId: Int, apiKey: String, today: LocalDate) {
        val keyParam = URLEncoder.encode(apiKey, "UTF-8")
        val movie = JSONObject(getJson("https://api.themoviedb.org/3/movie/$movieId?api_key=$keyParam&language=pt-BR"))
        val date = runCatching { LocalDate.parse(movie.optString("release_date")) }.getOrNull() ?: return
        val days = ChronoUnit.DAYS.between(today, date)
        if (days !in -1L..7L) return
        val eventType = if (days <= 0L) "lancado" else "previsto"
        val key = "tmdb_${movieId}_${date}_${eventType}"
        val movieName = movie.optString("title").ifBlank { name }
        val message = if (days <= 0L) "A estreia de $movieName está prevista para hoje ou já ocorreu."
            else "Estreia prevista para $date."
        notifyOnce(key, name, message)
    }

    private fun getJson(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 12000
        connection.requestMethod = "GET"
        return try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Catálogo indisponível: HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun notifyOnce(key: String, title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = applicationContext.getSharedPreferences("tella_notifications", Context.MODE_PRIVATE)
        if (prefs.getBoolean(key, false)) return
        val notification = NotificationCompat.Builder(applicationContext, RELEASE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(key.hashCode(), notification)
        prefs.edit().putBoolean(key, true).apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(RELEASE_CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(
                RELEASE_CHANNEL_ID, "Estreias e novos episódios", NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Avisos de estreias e episódios da sua biblioteca pessoal"
            })
        }
    }
}
