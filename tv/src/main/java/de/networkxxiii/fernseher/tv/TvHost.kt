package de.networkxxiii.fernseher.tv

import android.content.Context
import android.content.Intent

/**
 * What the TV needs from the app it is part of (reminders live in the app module, which includes
 * this one): set by the application at start.
 */
object TvHost {
    /** Sets the reminders again: told when what they depend on changes (picks, programme data, reminder time). */
    @Volatile var reminders: (Context) -> Unit = {}

    /** The programme an intent asks to open (one of the app's own reminders, checked by its secret), or null. */
    @Volatile var programme: (Context, Intent) -> Long? = { _, _ -> null }
}
