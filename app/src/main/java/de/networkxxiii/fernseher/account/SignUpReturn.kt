package de.networkxxiii.fernseher.account

import android.content.Context
import androidx.core.content.edit
import java.time.Clock
import java.time.Duration

/**
 * The sign-up's way back (`/app/registered`) carries nothing to check, and any page or app can open it.
 * So it goes on to the sign-in only after "Create account" was tapped in this app, within two days,
 * and only once; otherwise it just shows the settings.
 */
object SignUpReturn {
    private const val PREFS = "signup"
    private const val STARTED_AT = "started_at"
    private val VALID: Duration = Duration.ofHours(48)

    /** "Create account" was tapped: the next way back from the sign-up may start the sign-in. */
    fun started(context: Context, clock: Clock) = prefs(context).edit { putLong(STARTED_AT, clock.millis()) }

    /** Whether a way back now belongs to a sign-up started here; it is used up either way. */
    fun take(context: Context, clock: Clock): Boolean {
        val at = prefs(context).getLong(STARTED_AT, -1L)
        if (at < 0) return false
        prefs(context).edit { remove(STARTED_AT) }
        return clock.millis() - at in 0..VALID.toMillis()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
