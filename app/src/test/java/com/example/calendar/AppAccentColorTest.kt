package com.example.calendar

import androidx.compose.ui.graphics.Color
import com.example.calendar.data.AppAccentColor
import com.example.calendar.ui.theme.MacColorPalette
import org.junit.Assert.assertEquals
import org.junit.Test

class AppAccentColorTest {

    @Test
    fun fromPersisted_unknownFallsBackToRed() {
        assertEquals(AppAccentColor.RED, AppAccentColor.fromPersisted(null))
        assertEquals(AppAccentColor.RED, AppAccentColor.fromPersisted(""))
        assertEquals(AppAccentColor.RED, AppAccentColor.fromPersisted("magenta"))
        assertEquals(AppAccentColor.BLUE, AppAccentColor.fromPersisted("BLUE"))
        assertEquals(AppAccentColor.BLACK, AppAccentColor.fromPersisted("BLACK"))
    }

    @Test
    fun black_isRealAccentColor() {
        assertEquals(Color(0xFF111113), AppAccentColor.BLACK.composeColor(dark = false))
        assertEquals(Color(0xFFF4F4F5), AppAccentColor.BLACK.composeColor(dark = true))
        assertEquals(Color.White, AppAccentColor.BLACK.onComposeColor(dark = false))
        assertEquals(Color(0xFF111113), AppAccentColor.BLACK.onComposeColor(dark = true))
        assertEquals(Color.White, AppAccentColor.BLUE.onComposeColor(dark = false))
    }

    @Test
    fun withAccent_replacesTodayYearAndChrome() {
        val blue = MacColorPalette.Light.withAccent(AppAccentColor.BLUE, dark = false)
        assertEquals(Color(0xFF007AFF), blue.todayRed)
        assertEquals(Color(0xFF007AFF), blue.yearAccent)
        assertEquals(Color(0xFF007AFF), blue.accentBlue)
        assertEquals(MacColorPalette.Light.windowBackground, blue.windowBackground)

        val darkGreen = MacColorPalette.Dark.withAccent(AppAccentColor.GREEN, dark = true)
        assertEquals(Color(0xFF30D158), darkGreen.todayRed)
        assertEquals(Color(0xFF30D158), darkGreen.yearAccent)
        assertEquals(Color(0xFF30D158), darkGreen.accentBlue)
    }

    @Test
    fun withAccent_blackTintsCalendarChrome() {
        val light = MacColorPalette.Light.withAccent(AppAccentColor.BLACK, dark = false)
        assertEquals(Color(0xFF111113), light.todayRed)
        assertEquals(Color(0xFF111113), light.yearAccent)
        assertEquals(Color(0xFF111113), light.accentBlue)

        val dark = MacColorPalette.Dark.withAccent(AppAccentColor.BLACK, dark = true)
        assertEquals(Color(0xFFF4F4F5), dark.todayRed)
        assertEquals(Color(0xFFF4F4F5), dark.yearAccent)
        assertEquals(Color(0xFFF4F4F5), dark.accentBlue)
    }
}
