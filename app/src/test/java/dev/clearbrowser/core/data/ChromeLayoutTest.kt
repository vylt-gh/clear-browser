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

        // Removing BACK and TABS from bar moves them into Quick menu; adding SHARE removes it from menu.
        val minimal = listOf(ChromeItem.ADDRESS, ChromeItem.SHARE, ChromeItem.MENU)
        val minimalOverflow = ChromeItem.overflowItems(minimal)
        assertTrue(ChromeItem.BACK in minimalOverflow)
        assertTrue(ChromeItem.TABS in minimalOverflow)
        assertTrue(ChromeItem.RELOAD in minimalOverflow)
        assertFalse(ChromeItem.SHARE in minimalOverflow)
    }

    @Test
    fun sanitizeQuickMenuLayoutsDeduplicatesRestoresAndRespectsFooter() {
        val (grid, list) = ChromeItem.sanitizeQuickMenuLayouts(
            grid = listOf(ChromeItem.ADDRESS, ChromeItem.BOOKMARKS, ChromeItem.SHARE, ChromeItem.SHARE),
            list = listOf(ChromeItem.MENU, ChromeItem.BOOKMARKS, ChromeItem.SETTINGS),
        )
        assertFalse(ChromeItem.ADDRESS in grid)
        assertFalse(ChromeItem.MENU in list)
        // BOOKMARKS stays in grid (grid wins duplicates) and is removed from list
        assertTrue(ChromeItem.BOOKMARKS in grid)
        assertFalse(ChromeItem.BOOKMARKS in list)
        // SETTINGS explicitly placed in list stays there; HIDE_CHROME remains absent (footer)
        assertTrue(ChromeItem.SETTINGS in list)
        assertFalse(ChromeItem.HIDE_CHROME in grid)
        assertFalse(ChromeItem.HIDE_CHROME in list)
        // Missing default grid/list items are restored
        for (item in ChromeItem.DEFAULT_QUICK_MENU_GRID + ChromeItem.DEFAULT_QUICK_MENU_LIST) {
            assertTrue("$item should be in grid or list", (item in grid) xor (item in list))
        }
    }

    @Test
    fun resolveQuickMenuSectionsFiltersBarAndRoutesFooterItems() {
        val defaultSections = ChromeItem.resolveQuickMenuSections(
            barLayout = ChromeItem.DEFAULT_LAYOUT,
            gridLayout = ChromeItem.DEFAULT_QUICK_MENU_GRID,
            listLayout = ChromeItem.DEFAULT_QUICK_MENU_LIST,
        )
        assertFalse(ChromeItem.BACK in defaultSections.grid)
        assertFalse(ChromeItem.TABS in defaultSections.grid)
        assertFalse(ChromeItem.RELOAD in defaultSections.grid)
        assertTrue(ChromeItem.FORWARD in defaultSections.grid)
        assertTrue(ChromeItem.BOOKMARKS in defaultSections.list)
        assertEquals(listOf(ChromeItem.HIDE_CHROME, ChromeItem.CUSTOMIZE, ChromeItem.SETTINGS), defaultSections.footer)

        // Move BOOKMARKS to grid, SHARE to list, SETTINGS to grid
        val customGrid = ChromeItem.DEFAULT_QUICK_MENU_GRID - ChromeItem.SHARE + ChromeItem.BOOKMARKS + ChromeItem.SETTINGS
        val customList = ChromeItem.DEFAULT_QUICK_MENU_LIST - ChromeItem.BOOKMARKS + ChromeItem.SHARE
        val customSections = ChromeItem.resolveQuickMenuSections(
            barLayout = ChromeItem.DEFAULT_LAYOUT,
            gridLayout = customGrid,
            listLayout = customList,
        )
        assertTrue(ChromeItem.BOOKMARKS in customSections.grid)
        assertFalse(ChromeItem.BOOKMARKS in customSections.list)
        assertTrue(ChromeItem.SHARE in customSections.list)
        assertFalse(ChromeItem.SHARE in customSections.grid)
        assertTrue(ChromeItem.SETTINGS in customSections.grid)
        assertEquals(listOf(ChromeItem.HIDE_CHROME, ChromeItem.CUSTOMIZE), customSections.footer)

        // Move CUSTOMIZE into grid too; footer becomes empty
        val fullGrid = customGrid + ChromeItem.HIDE_CHROME + ChromeItem.CUSTOMIZE
        val fullGridSections = ChromeItem.resolveQuickMenuSections(
            barLayout = ChromeItem.DEFAULT_LAYOUT,
            gridLayout = fullGrid,
            listLayout = customList,
        )
        assertTrue(ChromeItem.CUSTOMIZE in fullGridSections.grid)
        assertEquals(emptyList<ChromeItem>(), fullGridSections.footer)
    }

    @Test
    fun itemListEncodingRoundTripsAndPreservesIntentionalEmpty() {
        val fallback = ChromeItem.DEFAULT_QUICK_MENU_GRID
        assertEquals(fallback, ChromeItem.decodeItemList(null, fallback))
        assertEquals(emptyList<ChromeItem>(), ChromeItem.decodeItemList("", fallback))

        val custom = listOf(ChromeItem.BOOKMARKS, ChromeItem.SHARE, ChromeItem.SETTINGS)
        val encoded = ChromeItem.encodeItemList(custom + ChromeItem.ADDRESS + ChromeItem.BOOKMARKS)
        assertEquals(custom, ChromeItem.decodeItemList(encoded, fallback))
        assertEquals(
            listOf(ChromeItem.SHARE),
            ChromeItem.decodeItemList("UNKNOWN,ADDRESS,SHARE,MENU", fallback),
        )
    }
}
