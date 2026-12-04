package com.uroflow.app

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation.fragment.NavHostFragment

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.uroflow.app.utils.CrashLog.install(this)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        com.uroflow.app.utils.CrashLog.showIfPresent(this)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        if (intent.getBooleanExtra(EXTRA_START_AT_HOME, false)) {
            val navHostFragment =
                supportFragmentManager.findFragmentById(R.id.main) as NavHostFragment
            val navController = navHostFragment.navController
            val graph = navController.navInflater.inflate(R.navigation.nav_graph)
            graph.setStartDestination(R.id.homeFragment)
            navController.graph = graph
        }
    }

    companion object {
        const val EXTRA_START_AT_HOME = "extra_start_at_home"
    }
}
