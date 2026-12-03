
package com.example.telegrambackup

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class ActivationActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        val input = EditText(this).apply {
            hint = "Enter activation code"
            singleLine = true
        }

        val button = Button(this).apply {
            text = "Activate"
        }

        layout.addView(title)
        layout.addView(input)
        layout.addView(button)

        setContentView(layout)

        button.setOnClickListener {
            val code = input.text.toString().trim()

            if (code.isEmpty()) {
                input.error = "Enter activation code"
                return@setOnClickListener
            }

            button.isEnabled = false
            button.text = "Activating..."

            LicenseManager.activate(this, code) { success, message ->
                Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_LONG
                ).show()

                button.isEnabled = true
                button.text = "Activate"

                if (success) {
                    finish()
                }
            }
        }
    }
}
