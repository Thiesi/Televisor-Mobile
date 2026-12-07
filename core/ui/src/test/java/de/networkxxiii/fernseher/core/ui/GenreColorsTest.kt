package de.networkxxiii.fernseher.core.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GenreColorsTest {
    @Test
    fun onlyTheFiveGenresAreColoured() {
        for (key in listOf("film", "sports", "news", "docu", "children")) {
            assertNotNull(key, GenreColors.forKey(key))
        }
        for (key in listOf("culture", "entertainment", "music", "unknown", "", null)) {
            assertNull(key, GenreColors.forKey(key))
        }
    }

    @Test
    fun parsesTheApiHexColours() {
        assertEquals(GenreColors.Film, GenreColors.colorFromHex("#e9609e"))
        assertEquals(Color(0xFF3E9EEF), GenreColors.colorFromHex("3E9EEF"))
    }

    @Test
    fun badColoursStayUncoloured() {
        for (bad in listOf(null, "", "#fff", "#e9609e00", "red", "#gg609e")) {
            assertNull(bad, GenreColors.colorFromHex(bad))
        }
    }

    @Test
    fun genreColoursNeverReuseASignalColour() {
        val signals = setOf(StationColors.OnAir, StationColors.OnAirLit, StationColors.Amber, StationColors.Steel, StationColors.Reading)
        for (c in listOf(GenreColors.Film, GenreColors.Sports, GenreColors.News, GenreColors.Docu, GenreColors.Children)) {
            assertFalse(c.toString(), c in signals)
        }
    }
}
