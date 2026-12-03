
package com.example.telegrambackup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Watchdog:
 * - Backup service-এর heartbeat পরীক্ষা করে।
 * - সার্ভিস বন্ধ থাকলে পুনরায় চালুর চেষ্টা করে।
 * - BackupForegroundService চালুর পর নিজেই Cloudflare License Check করবে।
 */
class ServiceWatchdogWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    companion object {
        const val WORK_NAME = "backup_watchdog"
        const val CHANNEL_ID = "watchdog_channel"
        const val NOTIF_ID = 2002

        private val STALE_THRESHOLD_MS =
            TimeUnit.MINUTES.toMillis(20)

        fun schedule(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<ServiceWatchdogWorker>(
                    15,
                    TimeUnit.MINUTES
                ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }

    override fun doWork(): Result {
        val prefs = PrefsManager(applicationContext)

        // ব্যবহারকারী Backup বন্ধ করলে কিছু করা হবে না।
        if (!prefs.isRunning) {
            return Result.success()
        }

        val elapsed =
            System.currentTimeMillis() - prefs.lastHeartbeat

        // Heartbeat স্বাভাবিক থাকলে সার্ভিস চালু করার প্রয়োজন নেই।
        if (prefs.lastHeartbeat > 0 &&
            elapsed <= STALE_THRESHOLD_MS
        ) {
            return Result.success()
        }

        return try {
            val serviceIntent = Intent(
                applicationContext,
                BackupForegroundService::class.java
            )

            ContextCompat.startForegroundService(
                applicationContext,
                serviceIntent
            )

            notifyRestartAttempted()

            Result.success()

        } catch (e: Exception) {
            // পরবর্তী WorkManager run-এ আবার চেষ্টা করবে।
            Result.retry()
        }
    }

    private fun notifyRestartAttempted() {
        val manager =
            applicationContext.getSystemService(
                NotificationManager::class.java
            ) ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Backup Watchdog",
                NotificationManager.IMPORTANCE_DEFAULT
            )

            manager.createNotificationChannel(channel)
        }

        val notification =
            NotificationCompat.Builder(
                applicationContext,
                CHANNEL_ID
            )
                .setContentTitle("Syncora")
                .setContentText(
                    "Backup service recovery requested. License verification is required before uploads."
                )
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setAutoCancel(true)
                .build()

        manager.notify(NOTIF_ID, notification)
    }
}
