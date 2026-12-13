package de.networkxxiii.fernseher

import android.app.Application
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper

/**
 * The JVM tests' application: like FernseherApplication, but schedules no background work. WorkManager
 * is the test one: work is recorded, and runs only when a test drives it.
 */
class TestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            this,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        connectAccount(this)
        connectTv()
    }
}
