package de.networkxxiii.fernseher.shell

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** After a restart the picks' ✓ is there from the first frame, not only once the flow has caught up. */
@RunWith(AndroidJUnit4::class)
class PickedAtStartTest {
    @get:Rule
    val data = TestDataRule()

    @Test
    fun thePickedSetStartsWithThePicks() {
        val app: Application = ApplicationProvider.getApplicationContext()
        FernseherData.get(app).settings.setPicks(listOf(Pick(3), Pick(7, important = true)))
        // Not collected yet: its value is what a screen draws first.
        assertEquals(setOf(3L, 7L), DataViewModel(app).picked.value)
    }
}
