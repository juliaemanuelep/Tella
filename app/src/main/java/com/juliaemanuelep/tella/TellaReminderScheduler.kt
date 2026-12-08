package com.juliaemanuelep.tella

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

private const val TELLA_REMINDER_CHANNEL = "tella_custom_reminders"
private const val TELLA_REMINDER_TAG = "tella_custom_reminder"

internal object TellaReminderScheduler {
    fun schedule(context: Context, title: TellaTitle) {
        val manager = WorkManager.getInstance(context.applicationContext)
        val workName = "tella_custom_reminder_${title.id}"
        val fireAt = title.reminderAtMillis -
            title.reminderLeadMinutes.coerceIn(0, 10080).toLong() * 60_000L

        if (!title.reminderEnabled || title.reminderAtMillis <= 0L || fireAt <= System.currentTimeMillis()) {
            manager.cancelUniqueWork(workName)
            updateScheduledIds(context, title.id, false)
            return
        }

        val request = OneTimeWorkRequestBuilder<TellaReminderWorker>()
            .setInitialDelay(fireAt - System.currentTimeMillis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(
                "title_id" to title.id,
                "title_name" to title.name,
                "lead_minutes" to title.reminderLeadMinutes
            ))
            .addTag(TELLA_REMINDER_TAG)
            .build()

        manager.enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, request)
        updateScheduledIds(context, title.id, true)
    }

    fun cancel(context: Context, titleId: Int) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork("tella_custom_reminder_$titleId")
        updateScheduledIds(context, titleId, false)
    }

    private fun updateScheduledIds(context: Context, titleId: Int, add: Boolean) {
        val preferences = context.getSharedPreferences("tella_reminder_scheduler", Context.MODE_PRIVATE)
        val ids = preferences.getStringSet("scheduled_ids", mutableSetOf<String>()).orEmpty().toMutableSet()
        if (add) ids.add(titleId.toString()) else ids.remove(titleId.toString())
        preferences.edit().putStringSet("scheduled_ids", ids).apply()
    }

    fun syncAll(context: Context, titles: List<TellaTitle>) {
        val preferences = context.getSharedPreferences("tella_reminder_scheduler", Context.MODE_PRIVATE)
        val previousIds = preferences.getStringSet("scheduled_ids", mutableSetOf<String>()).orEmpty()
        val now = System.currentTimeMillis()
        val active = titles.filter {
            it.reminderEnabled && it.reminderAtMillis > 0L &&
                it.reminderAtMillis - it.reminderLeadMinutes.coerceIn(0, 10080).toLong() * 60_000L > now
        }
        val activeIds = active.map { it.id.toString() }.toSet()

        (previousIds - activeIds).forEach { id ->
            id.toIntOrNull()?.let { cancel(context, it) }
        }
        active.forEach { schedule(context, it) }
        preferences.edit().putStringSet("scheduled_ids", activeIds.toMutableSet()).apply()
    }
}

internal class TellaReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (Build.VERSION.SDK_INT >= 33 &&
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        val titleId = inputData.getInt("title_id", 0)
        val titleName = inputData.getString("title_name").orEmpty().ifBlank { "Sua série" }
        val leadMinutes = inputData.getInt("lead_minutes", 0)
        if (titleId <= 0) return Result.failure()

        createChannel()
        val message = when (leadMinutes) {
            0 -> "Seu lembrete personalizado chegou."
            60 -> "Seu lembrete chegou: falta 1 hora."
            1440 -> "Seu lembrete chegou: falta 1 dia."
            else -> "Seu lembrete personalizado chegou."
        }
        val notification = NotificationCompat.Builder(applicationContext, TELLA_REMINDER_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(titleName)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(applicationContext).notify(10_000 + titleId, notification)
        val preferences = applicationContext.getSharedPreferences("tella_reminder_scheduler", Context.MODE_PRIVATE)
        val scheduledIds = preferences.getStringSet("scheduled_ids", mutableSetOf<String>()).orEmpty().toMutableSet()
        scheduledIds.remove(titleId.toString())
        preferences.edit().putStringSet("scheduled_ids", scheduledIds).apply()
        return Result.success()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(TELLA_REMINDER_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    TELLA_REMINDER_CHANNEL,
                    "Lembretes personalizados",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Lembretes definidos para séries da sua biblioteca"
                }
            )
        }
    }
}
