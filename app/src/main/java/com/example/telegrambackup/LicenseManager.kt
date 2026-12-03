package com.example.telegrambackup

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object LicenseManager {

    private val mainHandler = Handler(Looper.getMainLooper())

    private const val BASE_URL =
        "https://telegram-backup-license.ahamedsujon495.workers.dev"

    private const val PREFS = "backup_license"

    private fun notifyResult(
        callback: (Boolean, String) -> Unit,
        success: Boolean,
        message: String
    ) {
        mainHandler.post {
            callback(success, message)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getDeviceId(context: Context): String {
        val p = prefs(context)
        var id = p.getString("device_id", null)

        if (id == null) {
            id = UUID.randomUUID().toString()
            p.edit().putString("device_id", id).apply()
        }

        return id
    }

    private fun post(
        path: String,
        body: JSONObject
    ): JSONObject {

        val connection = URL("$BASE_URL$path")
            .openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type", "application/json"
            )

            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val response = stream?.bufferedReader()?.use {
                it.readText()
            } ?: "{}"

            val result = JSONObject(response)

            if (status !in 200..299) {
                throw Exception(
                    result.optString("error", "HTTP $status")
                )
            }

            return result

        } finally {
            connection.disconnect()
        }
    }

    fun activate(
        context: Context,
        code: String,
        callback: (Boolean, String) -> Unit
    ) {
        Thread {
            try {
                val body = JSONObject().apply {
                    put("code", code.trim())
                    put("device_id", getDeviceId(context))
                }

                val result = post("/redeem", body)

                val licenseId = result.getString("license_id")

                prefs(context).edit()
                    .putString("license_id", licenseId)
                    .putLong("expires_at", result.getLong("expires_at"))
                    .apply()

                notifyResult(
                    callback,
                    true,
                    "Activation successful"
                )

            } catch (e: Exception) {
                notifyResult(
                    callback,
                    false,
                    e.message ?: "Activation failed"
                )
            }
        }.start()
    }

    fun checkLicense(
        context: Context,
        callback: (Boolean, String) -> Unit
    ) {
        Thread {
            try {
                val p = prefs(context)

                val licenseId = p.getString("license_id", null)
                    ?: throw Exception("App is not activated")

                val body = JSONObject().apply {
                    put("license_id", licenseId)
                    put("device_id", getDeviceId(context))
                }

                val result = post("/license/check", body)
                val license = result.getJSONObject("license")

                val active =
                    license.optString("status") == "active" &&
                    license.optBoolean("upload_allowed", false)

                notifyResult(
                    callback,
                    active,
                    if (active) "License active"
                    else "License expired or inactive"
                )

            } catch (e: Exception) {
                notifyResult(
                    callback,
                    false,
                    e.message ?: "License check failed"
                )
            }
        }.start()
    }

    fun isActivated(context: Context): Boolean {
        return prefs(context).getString("license_id", null) != null
    }
}
