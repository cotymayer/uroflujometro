package com.uroflow.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.uroflow.app.data.local.AppDatabase
import com.uroflow.app.data.local.SessionManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.uroflow.app.utils.CrashLog.install(this)
        setContentView(R.layout.activity_splash)

        lifecycleScope.launch {
            delay(SPLASH_DURATION_MS)

            val sessionManager = SessionManager(applicationContext)
            val sessionUserId = sessionManager.getSessionUserId()
            val hasActiveSession = sessionUserId != SessionManager.NO_SESSION &&
                AppDatabase.getInstance(applicationContext).userDao().getUserById(sessionUserId).first() != null
            if (sessionUserId != SessionManager.NO_SESSION && !hasActiveSession) {
                // El paciente de la sesión guardada ya no existe: no dejamos una sesión colgada.
                sessionManager.clearSession()
            }

            val intent = Intent(this@SplashActivity, MainActivity::class.java).apply {
                if (hasActiveSession) {
                    putExtra(MainActivity.EXTRA_START_AT_HOME, true)
                }
            }
            startActivity(intent)
            finish()
        }
    }

    companion object {
        private const val SPLASH_DURATION_MS = 2000L
    }
}
