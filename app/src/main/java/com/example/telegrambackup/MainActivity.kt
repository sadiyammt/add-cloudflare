
package com.example.telegrambackup

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.telegrambackup.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager

    private var licenseCheckInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)

        // Default Bot Configuration
        if (
            !prefs.isConfigured() &&
            Config.DEFAULT_BOT_TOKEN.isNotBlank() &&
            Config.DEFAULT_CHAT_ID.isNotBlank()
        ) {
            prefs.botToken = Config.DEFAULT_BOT_TOKEN
            prefs.chatId = Config.DEFAULT_CHAT_ID
        }

        val prefilledToken =
            if (prefs.botToken.isNotBlank()) {
                prefs.botToken
            } else {
                Config.DEFAULT_BOT_TOKEN
            }

        binding.editBotToken.setText(prefilledToken)
        binding.editChatId.setText(prefs.chatId)

        updateStatusText()

        // Open Settings
        binding.btnOpenSettings.setOnClickListener {
            startActivity(
                Intent(this, SettingsActivity::class.java)
            )
        }

        // Save Bot Configuration
        binding.btnSave.setOnClickListener {

            val newToken =
                binding.editBotToken.text.toString().trim()

            val newChatId =
                binding.editChatId.text.toString().trim()

            val wouldClear =
                prefs.isConfigured() &&
                newToken.isBlank() &&
                newChatId.isBlank()

            if (wouldClear) {

                AlertDialog.Builder(this)
                    .setTitle("Clear saved bot info?")
                    .setMessage(
                        "Saving now will erase your saved Bot Token and Chat ID. Continue?"
                    )
                    .setPositiveButton("Yes, clear it") { _, _ ->

                        prefs.botToken = newToken
                        prefs.chatId = newChatId

                        Toast.makeText(
                            this,
                            "Settings saved",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()

            } else {

                prefs.botToken = newToken
                prefs.chatId = newChatId

                Toast.makeText(
                    this,
                    "Settings saved",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // Start Backup
        binding.btnStart.setOnClickListener {

            if (!prefs.isConfigured()) {
                binding.txtStatus.text =
                    "Save your Bot Token and Chat ID first"
                return@setOnClickListener
            }

            verifyLicenseBeforeStarting()
        }

        // Stop Backup
        binding.btnStop.setOnClickListener {

            stopBackupService()
        }
    }

    /**
     * Verify License Before Starting Backup
     */
    private fun verifyLicenseBeforeStarting() {

        if (licenseCheckInProgress) return

        licenseCheckInProgress = true

        binding.btnStart.isEnabled = false
        binding.txtStatus.text = "Checking license..."

        LicenseManager.checkLicense(this) { valid, message ->

            if (isFinishing || isDestroyed) return@checkLicense

            licenseCheckInProgress = false
            binding.btnStart.isEnabled = true

            if (valid) {

                startBackupService()

            } else {

                binding.txtStatus.text = message

                Toast.makeText(
                    this,
                    "License verification failed: $message",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * Start Backup Foreground Service
     */
    private fun startBackupService() {

        try {

            val intent = Intent(
                this,
                BackupForegroundService::class.java
            )

            ContextCompat.startForegroundService(
                this,
                intent
            )

            prefs.isRunning = true

            ServiceWatchdogWorker.schedule(this)

            updateStatusText()

            Toast.makeText(
                this,
                "Backup started",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {

            prefs.isRunning = false

            ServiceWatchdogWorker.cancel(this)

            updateStatusText()

            Toast.makeText(
                this,
                "Unable to start backup: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /**
     * Stop Backup Service
     */
    private fun stopBackupService() {

        stopService(
            Intent(
                this,
                BackupForegroundService::class.java
            )
        )

        prefs.isRunning = false

        ServiceWatchdogWorker.cancel(this)

        updateStatusText()

        Toast.makeText(
            this,
            "Backup stopped",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onResume() {
        super.onResume()

        updateStatusText()

        selfHealServiceIfNeeded()
    }

    /**
     * Restart Service Only After License Verification
     */
    private fun selfHealServiceIfNeeded() {

        if (!prefs.isRunning) return

        if (licenseCheckInProgress) return

        val staleThresholdMs = 5 * 60 * 1000L

        val elapsed =
            System.currentTimeMillis() - prefs.lastHeartbeat

        if (elapsed <= staleThresholdMs) return

        licenseCheckInProgress = true

        LicenseManager.checkLicense(this) { valid, message ->

            if (isFinishing || isDestroyed) return@checkLicense

            licenseCheckInProgress = false

            if (valid && prefs.isRunning) {

                startBackupService()

                Toast.makeText(
                    this,
                    "Backup service restarted",
                    Toast.LENGTH_SHORT
                ).show()

            } else if (!valid) {

                stopBackupService()

                Toast.makeText(
                    this,
                    "License verification failed: $message",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * Update Backup Status
     */
    private fun updateStatusText() {

        if (prefs.isRunning) {

            binding.txtStatus.text =
                "Running — backing up"

            binding.statusDot.setBackgroundResource(
                R.drawable.dot_on
            )

        } else {

            binding.txtStatus.text = "Stopped"

            binding.statusDot.setBackgroundResource(
                R.drawable.dot_off
            )
        }
    }
}
