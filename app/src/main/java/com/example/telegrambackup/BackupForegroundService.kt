
package com.example.telegrambackup

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class BackupForegroundService : Service() {

    private lateinit var prefs: PrefsManager

    private lateinit var observer: ContentObserver

    private val workExecutor =
        Executors.newSingleThreadExecutor()

    private val licenseCheckInProgress =
        AtomicBoolean(false)

    @Volatile
    private var serviceDestroyed = false

    @Volatile
    private var licenseActive = false

    private var networkCallback:
        ConnectivityManager.NetworkCallback? = null

    companion object {
        const val CHANNEL_ID = "backup_channel"
        const val NOTIF_ID = 1001
    }

    private val pendingUploadsDir: File
        get() = File(filesDir, "pending_uploads")

    override fun onCreate() {
        super.onCreate()

        prefs = PrefsManager(this)

        createNotificationChannel()

        prefs.lastHeartbeat = System.currentTimeMillis()

        startForeground(
            NOTIF_ID,
            buildNotification("Checking license...")
        )

        observer = object : ContentObserver(
            Handler(Looper.getMainLooper())
        ) {
            override fun onChange(
                selfChange: Boolean,
                uri: Uri?
            ) {
                super.onChange(selfChange, uri)

                requestLicenseCheck()
            }
        }

        contentResolver.registerContentObserver(
            MediaStore.Files.getContentUri("external"),
            true,
            observer
        )

        pendingUploadsDir.mkdirs()

        val connectivityManager =
            getSystemService(ConnectivityManager::class.java)

        val request = NetworkRequest.Builder()
            .addCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            )
            .build()

        networkCallback =
            object : ConnectivityManager.NetworkCallback() {

                override fun onAvailable(network: Network) {
                    super.onAvailable(network)

                    requestLicenseCheck()
                }
            }

        connectivityManager.registerNetworkCallback(
            request,
            networkCallback!!
        )

        requestLicenseCheck()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        return START_REDELIVER_INTENT
    }

    /**
     * Cloudflare License Verification
     */
    private fun requestLicenseCheck() {

        if (serviceDestroyed) return

        if (!licenseCheckInProgress.compareAndSet(false, true)) {
            return
        }

        LicenseManager.checkLicense(this) { active, message ->

            licenseCheckInProgress.set(false)

            if (serviceDestroyed) return@checkLicense

            licenseActive = active

            if (!active) {

                updateNotification(
                    "License inactive: $message"
                )

                return@checkLicense
            }

            updateNotification(
                "License active - Backup running"
            )

            try {
                workExecutor.execute {

                    if (!serviceDestroyed && licenseActive) {
                        performAuthorizedScan()
                    }
                }
            } catch (e: Exception) {
                updateNotification("Backup service unavailable")
            }
        }
    }

    /**
     * Internet Check
     */
    private fun isInternetAvailable(): Boolean {

        val connectivityManager =
            getSystemService(ConnectivityManager::class.java)

        val network =
            connectivityManager.activeNetwork ?: return false

        val capabilities =
            connectivityManager.getNetworkCapabilities(network)
                ?: return false

        return capabilities.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_INTERNET
        )
    }

    /**
     * Authorized Backup Scan
     */
    private fun performAuthorizedScan() {

        if (serviceDestroyed || !licenseActive) return

        prefs.lastHeartbeat = System.currentTimeMillis()

        if (!isInternetAvailable()) {
            updateNotification(
                "Waiting for internet connection..."
            )
            return
        }

        try {
            doScanForNewFiles()
        } catch (e: Exception) {
            updateNotification(
                "Backup error - retrying later"
            )
        }
    }

    override fun onDestroy() {

        serviceDestroyed = true
        licenseActive = false

        super.onDestroy()

        try {
            contentResolver.unregisterContentObserver(observer)
        } catch (e: Exception) {
            // Ignore
        }

        networkCallback?.let {
            try {
                getSystemService(
                    ConnectivityManager::class.java
                ).unregisterNetworkCallback(it)
            } catch (e: Exception) {
                // Ignore
            }
        }

        workExecutor.shutdown()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * MediaStore Backup Scan
     */
    private fun doScanForNewFiles() {

        if (serviceDestroyed || !licenseActive) return

        if (!prefs.isConfigured()) return

        val destinations = listOf(
            1 to TelegramUploader(
                prefs.botToken,
                prefs.chatId
            )
        )

        // Pending files first
        uploadPendingHeldFiles(destinations)

        if (serviceDestroyed || !licenseActive) return

        val collection =
            MediaStore.Files.getContentUri("external")

        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.MIME_TYPE
        )

        val selection =
            "${MediaStore.Files.FileColumns.SIZE} > 0 AND " +
            "${MediaStore.Files.FileColumns._ID} <= ?"

        val backlogOrder =
            if (prefs.oldestFirst) "ASC" else "DESC"

        contentResolver.query(
            collection,
            projection,
            selection,
            arrayOf(
                prefs.highestKnownMediaId.toString()
            ),
            "${MediaStore.Files.FileColumns.DATE_ADDED} $backlogOrder"
        )?.use { cursor ->

            val idColIdx = cursor.getColumnIndexOrThrow(
                MediaStore.Files.FileColumns._ID
            )

            val nameColIdx = cursor.getColumnIndexOrThrow(
                MediaStore.Files.FileColumns.DISPLAY_NAME
            )

            val mimeColIdx = cursor.getColumnIndexOrThrow(
                MediaStore.Files.FileColumns.MIME_TYPE
            )

            while (
                cursor.moveToNext() &&
                !serviceDestroyed &&
                licenseActive
            ) {

                val id = cursor.getLong(idColIdx)

                val name =
                    cursor.getString(nameColIdx) ?: "file_$id"

                val mimeType = cursor.getString(mimeColIdx)

                if (shouldSkipFile(mimeType, name)) continue

                if (
                    uploadToAllPending(
                        collection,
                        id,
                        name,
                        destinations
                    )
                ) {
                    sleepBetweenUploads()
                }
            }
        }
    }

    /**
     * Pending Upload Files
     */
    private fun uploadPendingHeldFiles(
        destinations: List<Pair<Int, TelegramUploader>>
    ) {

        val files = pendingUploadsDir.listFiles() ?: return

        for (file in files) {

            if (serviceDestroyed || !licenseActive) return

            val id =
                file.name.substringBefore('_').toLongOrNull()
                    ?: continue

            val name =
                file.name.substringAfter('_', file.name)

            val pendingDestinations =
                destinations.filter { (channel, _) ->
                    !prefs.isAlreadyUploaded(id, channel)
                }

            if (pendingDestinations.isEmpty()) {
                file.delete()
                continue
            }

            var attempted = false

            for ((channelIndex, uploader) in pendingDestinations) {

                if (serviceDestroyed || !licenseActive) return

                val success = uploader.uploadFile(file, name)

                attempted = true

                if (success) {
                    prefs.markUploaded(id, channelIndex)

                    updateNotification(
                        "Last uploaded: $name"
                    )
                }
            }

            if (attempted) {
                sleepBetweenUploads()
            }

            val stillPending =
                destinations.any { (channel, _) ->
                    !prefs.isAlreadyUploaded(id, channel)
                }

            if (!stillPending) {
                file.delete()
            }
        }
    }

    /**
     * Upload Delay
     */
    private fun sleepBetweenUploads() {

        try {
            Thread.sleep(1000)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /**
     * File Skip Settings
     */
    private fun shouldSkipFile(
        mimeType: String?,
        fileName: String
    ): Boolean {

        val mime = mimeType ?: ""

        val ext =
            fileName.substringAfterLast('.', "").lowercase()

        return when {

            prefs.skipImages && mime.startsWith("image/") ->
                true

            prefs.skipVideos && mime.startsWith("video/") ->
                true

            prefs.skipAudio && mime.startsWith("audio/") ->
                true

            prefs.skipArchives && ext in setOf(
                "zip", "rar", "7z", "tar", "gz"
            ) -> true

            prefs.skipDocuments && (
                mime.startsWith("application/pdf") ||
                mime.startsWith("text/") ||
                mime.contains("document") ||
                ext in setOf(
                    "pdf", "doc", "docx",
                    "xls", "xlsx", "ppt",
                    "pptx", "txt"
                )
            ) -> true

            else -> false
        }
    }

    /**
     * Upload MediaStore File
     */
    private fun uploadToAllPending(
        collection: Uri,
        id: Long,
        name: String,
        destinations: List<Pair<Int, TelegramUploader>>
    ): Boolean {

        if (serviceDestroyed || !licenseActive) return false

        val pendingDestinations =
            destinations.filter { (channelIndex, _) ->
                !prefs.isAlreadyUploaded(id, channelIndex)
            }

        if (pendingDestinations.isEmpty()) return false

        val fileUri =
            Uri.withAppendedPath(collection, id.toString())

        val localCopy =
            copyToCache(fileUri, name) ?: return false

        try {

            var attempted = false

            for ((channelIndex, uploader) in pendingDestinations) {

                if (serviceDestroyed || !licenseActive) break

                val success = uploader.uploadFile(localCopy, name)

                attempted = true

                if (success) {

                    prefs.markUploaded(id, channelIndex)

                    updateNotification(
                        "Last uploaded: $name"
                    )
                }
            }

            return attempted

        } finally {
            localCopy.delete()
        }
    }

    /**
     * Copy Content URI To Cache
     */
    private fun copyToCache(
        uri: Uri,
        displayName: String
    ): File? {

        return try {

            val safeName = File(displayName).name

            val outFile = File(
                cacheDir,
                "${System.nanoTime()}_$safeName"
            )

            contentResolver.openInputStream(uri)?.use { input ->

                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            outFile

        } catch (e: Exception) {
            null
        }
    }

    /**
     * Notification Channel
     */
    private fun createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Backup Service",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(
                NotificationManager::class.java
            ).createNotificationChannel(channel)
        }
    }

    /**
     * Build Notification
     */
    private fun buildNotification(text: String): Notification {

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Syncora")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    /**
     * Update Notification
     */
    private fun updateNotification(text: String) {

        if (serviceDestroyed) return

        val notification = buildNotification(text)

        getSystemService(
            NotificationManager::class.java
        ).notify(NOTIF_ID, notification)
    }
}
