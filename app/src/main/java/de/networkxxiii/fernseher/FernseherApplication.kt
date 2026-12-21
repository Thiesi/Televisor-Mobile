package de.networkxxiii.fernseher

import android.app.Application
import androidx.work.WorkManager
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.OnAir
import de.networkxxiii.fernseher.core.data.OnAirWorker
import de.networkxxiii.fernseher.planner.KeptSearchNotifications
import de.networkxxiii.fernseher.widgets.PickRemoval
import de.networkxxiii.fernseher.core.data.SyncWorker
import de.networkxxiii.fernseher.reminders.ReminderNotifications
import de.networkxxiii.fernseher.reminders.ReminderWorker
import de.networkxxiii.fernseher.shell.OpenRequest
import de.networkxxiii.fernseher.tv.TvHost
import de.networkxxiii.fernseher.widgets.Widgets

class FernseherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The daily background sync; a sync also runs when the app comes to the front (FernseherApp).
        SyncWorker.schedule(this)
        // New programme data from the background sync may move planned airings.
        SyncWorker.afterSync = { context ->
            ReminderWorker.update(context)
            Widgets.update(context)
        }
        // Televisor switched off or on again: the widgets follow; while off, a background check now and
        // then (only for widgets: the app itself asks when it comes to the front).
        OnAir.changed = { state ->
            Widgets.update(this)
            if (state.refused && Widgets.placed(this)) OnAirWorker.schedule(this)
        }
        ReminderNotifications.createChannel(this)
        connectAccount(this)
        connectTv()
    }
}

/** Signed out: removals from the widget still to send, and the notice of new finds, were that account's. */
fun connectAccount(app: Application) {
    FernseherData.afterSignOut = {
        WorkManager.getInstance(app).cancelAllWorkByTag(PickRemoval.TAG)
        KeptSearchNotifications.cancel(app)
    }
}

/** The TV's screens set the reminders and open a reminder's programme through the app's own code. */
fun connectTv() {
    TvHost.reminders = { ReminderWorker.update(it) }
    TvHost.programme = { context, intent -> (OpenRequest.from(context, intent) as? OpenRequest.Programme)?.id }
}
