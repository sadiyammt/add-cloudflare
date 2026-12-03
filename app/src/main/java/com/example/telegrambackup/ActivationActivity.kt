
package com.example.telegrambackup

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

class ActivationActivity : Activity() {

    private lateinit var input: EditText
    private lateinit var button: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createUI()
    }

    private fun createUI() {

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
        }

        val title = TextView(this).apply {
            text = "Backup App Activation"
            textSize = 24f
            gravity = Gravity.CENTER
        }

        input = EditText(this).apply {
            hint = "Enter activation code"
            singleLine = true
        }

        button = Button(this).apply {
            text = "ACTIVATE"
        }

        progressBar = ProgressBar(this).apply {
            visibility = View.GONE
        }

        statusText = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
        }

        layout.addView(title)
        layout.addView(input)
        layout.addView(button)
        layout.addView(progressBar)
        layout.addView(statusText)

        setContentView(layout)

        button.setOnClickListener {
            activateLicense()
        }
    }

    private fun activateLicense() {

        val code = input.text.toString().trim()

        if (code.isEmpty()) {
            input.error = "Enter activation code"
            return
        }

        button.isEnabled = false
        input.isEnabled = false
        progressBar.visibility = View.VISIBLE
        statusText.text = "Activating license..."

        LicenseManager.activate(this, code) { success, message ->

            if (isFinishing || isDestroyed) return@activate

            if (!success) {
                showResult(message)
                return@activate
            }

            statusText.text = "Verifying license..."

            LicenseManager.checkLicense(this) { active, checkMessage ->

                if (isFinishing || isDestroyed) return@checkLicense

                if (active) {
                    Toast.makeText(
                        this,
                        "Activation successful",
                        Toast.LENGTH_LONG
                    ).show()

                    openLockScreen()
                } else {
                    showResult(checkMessage)
                }
            }
        }
    }

    private fun showResult(message: String) {

        progressBar.visibility = View.GONE
        button.isEnabled = true
        input.isEnabled = true
        button.text = "ACTIVATE"
        statusText.text = message
    }

    private fun openLockScreen() {

        val intent = Intent(this, LockActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        startActivity(intent)
        finish()
    }
}
