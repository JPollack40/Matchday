package com.serena.matchday

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.serena.matchday.alerts.Alerts
import com.serena.matchday.ui.AppRoot
import com.serena.matchday.ui.MainViewModel
import com.serena.matchday.ui.MatchdayTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(0), navigationBarStyle = SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent { MatchdayTheme { AppRoot(vm) } }
        if (Build.VERSION.SDK_INT >= 33 && !Alerts.canNotify(this) && vm.settings.value.setupDone) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    private fun handle(i: Intent?) {
        i?.getStringExtra(Alerts.EXTRA_GAME)?.let { vm.openGame.value = it }
    }
}
