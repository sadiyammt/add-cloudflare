
package com.example.telegrambackup

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        Handler(Looper.getMainLooper()).postDelayed({

            if (LicenseManager.isActivated(this)) {
                startActivity(
                    Intent(this, LockActivity::class.java)
                )
            } else {
                startActivity(
                    Intent(this, ActivationActivity::class.java)
                )
            }

            finish()

        }, 1200)
    }
}
