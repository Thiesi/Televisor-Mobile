package de.networkxxiii.fernseher.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow

/** The TV's entry from its launcher, and where its reminders open their programme (M6). */
class TvActivity : ComponentActivity() {
    /** A programme a reminder asked to open, until the app has opened it. */
    private val request = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Not again after a restart of the activity, nor when started from Recents with the old intent.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            request.value = TvHost.programme(this, intent)
        }
        setContent {
            val asked by request.collectAsStateWithLifecycle()
            TvTheme { TvApp(request = asked, onRequest = { request.value = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        TvHost.programme(this, intent)?.let { request.value = it }
    }
}
