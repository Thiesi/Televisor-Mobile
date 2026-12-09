package de.networkxxiii.fernseher.guide

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.core.data.Variant
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Regional variants are a choice of one that TalkBack reads as such, with full-size targets. */
@RunWith(AndroidJUnit4::class)
class VariantChipsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theVariantInUseIsSelectedAndAnotherCanBeChosen() {
        var chosen: String? = null
        compose.setContent {
            FernseherTheme {
                VariantChips(
                    listOf(Variant("ndr-fs-hh", "NDR Hamburg"), Variant("ndr-fs-nds", "NDR Niedersachsen")),
                    selected = "ndr-fs-nds", label = "Regionalausgaben", onSelect = { chosen = it }, tag = ChannelTags::variant,
                )
            }
        }
        compose.onNodeWithTag(ChannelTags.variant("ndr-fs-nds")).assertIsSelected().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag(ChannelTags.variant("ndr-fs-hh")).assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("ndr-fs-hh", chosen)
    }
}
