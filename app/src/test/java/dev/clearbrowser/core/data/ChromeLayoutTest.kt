package dev.clearbrowser.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeLayoutTest {

    @Test
    fun defaultLayoutContainsExpectedOrder() {
        assertEquals(
            listOf(
                ChromeItem.BACK,
                ChromeItem.ADDRESS,
                ChromeItem.TABS,
                ChromeItem.RELOAD,
                ChromeItem.MENU,
            ),
            ChromeItem.DEFAULT_LAYOUT,
        )
    }

    @Test
    fun sanitizeRestoresRequiredAddressAndMenu() {
        val sanitized = ChromeItem.sanitizeLayout(listOf(ChromeItem.BACK, ChromeItem.SHARE))
        assertTrue(ChromeItem.ADDRESS in sanitized)
        assertTrue(ChromeItem.MENU in sanitized)
        assertEquals(4, sanitized.size)
    }

    @Test
    fun sanitizeDeduplicatesAndEnforcesMaxSize() {
        val raw = listOf(
            ChromeItem.BACK,
            ChromeItem.BACK,
            ChromeItem.FORWARD,
            ChromeItem.ADDRESS,
            ChromeItem.TABS,
            ChromeItem.NEW_TAB,
            ChromeItem.RELOAD,
            ChromeItem.SHARE,
            ChromeItem.MENU,
        )
        val sanitized = ChromeItem.sanitizeLayout(raw)
        assertEquals(ChromeItem.MAX_BAR_ITEMS, sanitized.size)
        assertEquals(sanitized.distinct(), sanitized)
        assertTrue(ChromeItem.ADDRESS in sanitized)
        assertTrue(ChromeItem.MENU in sanitized)
    }

    @Test
    fun encodeAndDecodeRoundTripPreservesCustomOrder() {
        val custom = listOf(
            ChromeItem.MENU,
            ChromeItem.ADDRESS,
            ChromeItem.NEW_TAB,
            ChromeItem.SHARE,
            ChromeItem.TABS,
        )
        val encoded = ChromeItem.encodeLayout(custom)
        assertEquals(custom, ChromeItem.decodeLayout(encoded))
    }

    @Test
    fun decodeIgnoresUnknownTokensAndFallsBackOnBlank() {
        assertEquals(ChromeItem.DEFAULT_LAYOUT, ChromeItem.decodeLayout(null))
        assertEquals(ChromeItem.DEFAULT_LAYOUT, ChromeItem.decodeLayout("   "))
        assertEquals(ChromeItem.DEFAULT_LAYOUT, ChromeItem.decodeLayout("NOT_A_REAL_ITEM"))

        val partial = ChromeItem.decodeLayout("SHARE,INVALID,ADDRESS,MENU")
        assertEquals(listOf(ChromeItem.SHARE, ChromeItem.ADDRESS, ChromeItem.MENU), partial)
    }

    @Test
    fun overflowItemsMirrorFeaturesNotInBar() {
        val defaultOverflow = ChromeItem.overflowItems(ChromeItem.DEFAULT_LAYOUT)
        assertFalse(ChromeItem.BACK in defaultOverflow)
        assertFalse(ChromeItem.TABS in defaultOverflow)
        assertFalse(ChromeItem.RELOAD in defaultOverflow)
        assertFalse(ChromeItem.ADDRESS in defaultOverflow)
        assertFalse(ChromeItem.MENU in defaultOverflow)
        assertTrue(ChromeItem.SHARE in defaultOverflow)
        assertTrue(ChromeItem.NEW_TAB in defaultOverflow)
        assertTrue(ChromeItem.SETTINGS in defaultOverflow)

        // Removing BACK and TABS from bar moves them into three-dots menu; adding SHARE removes it from menu.
        val minimal = listOf(ChromeItem.ADDRESS, ChromeItem.SHARE, ChromeItem.MENU)
        val minimalOverflow = ChromeItem.overflowItems(minimal)
        assertTrue(ChromeItem.BACK in minimalOverflow)
        assertTrue(ChromeItem.TABS in minimalOverflow)
        assertTrue(ChromeItem.RELOAD in minimalOverflow)
        assertFalse(ChromeItem.SHARE in minimalOverflow)
    }
}
