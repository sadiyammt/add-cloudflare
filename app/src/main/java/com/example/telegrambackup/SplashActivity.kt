
package com.example.telegrambackup

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        checkLicense()
    }

    private fun checkLicense() {

        LicenseManager.checkLicense(this) { active, message ->

            if (isFinishing || isDestroyed) return@checkLicense

            if (active) {

                startActivity(
                    Intent(this, LockActivity::class.java)
                )

            } else {

                startActivity(
                    Intent(this, ActivationActivity::class.java)
                )
            }

            finish()
        }
    }
}
