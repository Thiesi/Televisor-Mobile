package de.networkxxiii.fernseher.guide

import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.TestDataRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.time.LocalDate

/** The guide keeps only a day the user chose; otherwise it follows today, also after a restore. */
@RunWith(AndroidJUnit4::class)
class GuideViewModelTest {
    @get:Rule
    val data = TestDataRule()

    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun todayIsFollowedNotStored() {
        val handle = SavedStateHandle()
        val vm = GuideViewModel(ApplicationProvider.getApplicationContext(), handle)
        assertEquals(today, vm.dayNow())
        vm.show(today)
        assertEquals(null, handle.get<Long>("day"))
        // A guide restored the next morning shows the new day.
        vm.follow(today.plusDays(1))
        assertEquals(today.plusDays(1), vm.dayNow())
    }

    @Test
    fun aChosenDayStays() {
        val handle = SavedStateHandle()
        val vm = GuideViewModel(ApplicationProvider.getApplicationContext(), handle)
        vm.show(today.minusDays(1))
        vm.follow(today.plusDays(1))
        assertEquals(today.minusDays(1), vm.dayNow())
        val restored = GuideViewModel(ApplicationProvider.getApplicationContext(), handle)
        assertEquals(today.minusDays(1), restored.dayNow())
    }

    private fun GuideViewModel.dayNow(): LocalDate {
        shadowOf(Looper.getMainLooper()).idle()
        return day.value
    }
}
