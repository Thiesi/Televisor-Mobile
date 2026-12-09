package de.networkxxiii.fernseher

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.shell.FernseherApp
import de.networkxxiii.fernseher.shell.OpenRequest

class MainActivity : ComponentActivity() {
    /** A page asked for from outside (a reminder), until the navigation has opened it. */
    private val opened = mutableStateOf<OpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Dark only: light system-bar icons on the station background, whatever the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Only on a fresh start: after a configuration change the page is already open, and a start
        // from Recents brings back the intent that started the task (a reminder once handled).
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) opened.value = OpenRequest.from(this, intent)
        setContent { FernseherTheme { FernseherApp(opened = opened.value, onOpened = { opened.value = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        OpenRequest.from(this, intent)?.let { opened.value = it }
    }
}
