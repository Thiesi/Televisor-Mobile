package de.networkxxiii.fernseher

import android.app.Application
import de.networkxxiii.fernseher.core.data.SyncWorker

class FernseherApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // The daily background sync; a sync also runs when the app comes to the front (FernseherApp).
        SyncWorker.schedule(this)
    }
}
