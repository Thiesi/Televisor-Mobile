package de.networkxxiii.fernseher

import android.app.Application
import de.networkxxiii.fernseher.core.data.SyncWorker
import de.networkxxiii.fernseher.reminders.ReminderNotifications
import de.networkxxiii.fernseher.reminders.ReminderWorker

class FernseherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The daily background sync; a sync also runs when the app comes to the front (FernseherApp).
        SyncWorker.schedule(this)
        // New programme data from the background sync may move planned airings.
        SyncWorker.afterSync = ReminderWorker::update
        ReminderNotifications.createChannel(this)
    }
}
