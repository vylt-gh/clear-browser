package dev.clearbrowser.core.data

/**
 * Zones where a customizable [ChromeItem] can appear inside the Quick menu.
 */
enum class QuickMenuZone {
    GRID,
    LIST,
    FOOTER,
}

/**
 * Resolved Quick menu sections for a given chrome bar layout and user zone preferences.
 */
data class QuickMenuSections(
    val grid: List<ChromeItem>,
    val list: List<ChromeItem>,
    val footer: List<ChromeItem>,
)

/**
 * Individual controls and browser actions that can live in the bottom chrome bar
 * or fall back into the Quick menu.
 *
 * [ADDRESS] and [MENU] are required in the bar (reorderable anywhere, never removable)
 * so the user can never lose address entry or access to overflow features and settings.
 */
enum class ChromeItem(val requiredInBar: Boolean = false) {
    ADDRESS(requiredInBar = true),
    MENU(requiredInBar = true),
    BACK,
    FORWARD,
    TABS,
    NEW_TAB,
    RELOAD,
    BOOKMARKS,
    BOOKMARK_PAGE,
    HISTORY,
    DOWNLOADS,
    EXTENSIONS,
    FIND_IN_PAGE,
    SHARE,
    COPY_LINK,
    HIDE_CHROME,
    CUSTOMIZE,
    SETTINGS,
    ;

    companion object {
        /** Maximum total slots in the chrome bar (ADDRESS + up to 5 buttons, including MENU). */
        const val MAX_BAR_ITEMS = 6

        val DEFAULT_LAYOUT: List<ChromeItem> = listOf(
            BACK,
            ADDRESS,
            TABS,
            RELOAD,
            MENU,
        )

        /** Default items placed in the Quick menu circular pill grid. */
        val DEFAULT_QUICK_MENU_GRID: List<ChromeItem> = listOf(
            BACK,
            FORWARD,
            RELOAD,
            TABS,
            NEW_TAB,
            BOOKMARK_PAGE,
            SHARE,
            COPY_LINK,
        )

        /** Default items placed in the Quick menu single-line row list. */
        val DEFAULT_QUICK_MENU_LIST: List<ChromeItem> = listOf(
            BOOKMARKS,
            HISTORY,
            DOWNLOADS,
            EXTENSIONS,
            FIND_IN_PAGE,
        )

        /** Default items placed in the Quick menu footer row when not assigned elsewhere. */
        val DEFAULT_QUICK_MENU_FOOTER: List<ChromeItem> = listOf(
            HIDE_CHROME,
            CUSTOMIZE,
            SETTINGS,
        )

        /**
         * Canonical display order for items that live in the Quick menu (or customizer)
         * when they are not currently placed in the chrome bar.
         */
        val MENU_ORDER: List<ChromeItem> = listOf(
            BACK,
            FORWARD,
            RELOAD,
            TABS,
            NEW_TAB,
            BOOKMARKS,
            BOOKMARK_PAGE,
            HISTORY,
            DOWNLOADS,
            EXTENSIONS,
            FIND_IN_PAGE,
            SHARE,
            COPY_LINK,
            HIDE_CHROME,
            CUSTOMIZE,
            SETTINGS,
        )

        /**
         * Ensures a layout is valid: unique entries, contains both [ADDRESS] and [MENU],
         * and never exceeds [MAX_BAR_ITEMS].
         */
        fun sanitizeLayout(items: List<ChromeItem>): List<ChromeItem> {
            val distinct = items.distinct().toMutableList()
            if (ADDRESS !in distinct) {
                val insertAt = if (distinct.isNotEmpty() && distinct.first() != MENU) 1 else 0
                distinct.add(insertAt.coerceAtMost(distinct.size), ADDRESS)
            }
            if (MENU !in distinct) {
                distinct.add(MENU)
            }
            while (distinct.size > MAX_BAR_ITEMS) {
                val dropIdx = distinct.indexOfLast { !it.requiredInBar }
                if (dropIdx < 0) break
                distinct.removeAt(dropIdx)
            }
            return distinct
        }

        /**
         * Sanitizes preferred Quick menu Grid and List zone assignments so:
         * - No bar-required item ([ADDRESS], [MENU]) appears in either list.
         * - No item is duplicated across zones (Grid wins ties).
         * - Every item in [DEFAULT_QUICK_MENU_GRID] or [DEFAULT_QUICK_MENU_LIST] is present in
         *   at least one of the two zones (never lost).
         * - Items in [DEFAULT_QUICK_MENU_FOOTER] stay in the footer unless explicitly placed in
         *   Grid or List.
         */
        fun sanitizeQuickMenuLayouts(
            grid: List<ChromeItem>,
            list: List<ChromeItem>,
        ): Pair<List<ChromeItem>, List<ChromeItem>> {
            val cleanGrid = grid.filter { !it.requiredInBar }.distinct().toMutableList()
            val gridSet = cleanGrid.toMutableSet()
            val cleanList = list.filter { !it.requiredInBar && it !in gridSet }.distinct().toMutableList()
            val listSet = cleanList.toMutableSet()

            for (item in DEFAULT_QUICK_MENU_GRID) {
                if (item !in gridSet && item !in listSet) {
                    cleanGrid.add(item)
                    gridSet.add(item)
                }
            }
            for (item in DEFAULT_QUICK_MENU_LIST) {
                if (item !in gridSet && item !in listSet) {
                    cleanList.add(item)
                    listSet.add(item)
                }
            }
            return cleanGrid to cleanList
        }

        /**
         * Resolves the visible Quick menu sections for [barLayout] using the user's preferred
         * [gridLayout] and [listLayout]. Items currently on the bar are excluded automatically.
         */
        fun resolveQuickMenuSections(
            barLayout: List<ChromeItem>,
            gridLayout: List<ChromeItem> = DEFAULT_QUICK_MENU_GRID,
            listLayout: List<ChromeItem> = DEFAULT_QUICK_MENU_LIST,
        ): QuickMenuSections {
            val inBar = sanitizeLayout(barLayout).toSet()
            val (cleanGrid, cleanList) = sanitizeQuickMenuLayouts(gridLayout, listLayout)
            val assignedToGridOrList = (cleanGrid + cleanList).toSet()
            return QuickMenuSections(
                grid = cleanGrid.filter { it !in inBar },
                list = cleanList.filter { it !in inBar },
                footer = DEFAULT_QUICK_MENU_FOOTER.filter { it !in inBar && it !in assignedToGridOrList },
            )
        }

        /**
         * Returns all customizable actions not currently placed in [barLayout],
         * ordered canonically for the Quick menu and customizer.
         */
        fun overflowItems(barLayout: List<ChromeItem>): List<ChromeItem> {
            val inBar = barLayout.toSet()
            return MENU_ORDER.filter { it !in inBar }
        }

        fun encodeLayout(items: List<ChromeItem>): String =
            sanitizeLayout(items).joinToString(",") { it.name }

        fun decodeLayout(raw: String?): List<ChromeItem> {
            if (raw.isNullOrBlank()) return DEFAULT_LAYOUT
            val parsed = raw.split(",")
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    if (trimmed.isEmpty()) null else entries.firstOrNull { it.name == trimmed }
                }
            return if (parsed.isEmpty()) DEFAULT_LAYOUT else sanitizeLayout(parsed)
        }

        fun encodeItemList(items: List<ChromeItem>): String =
            items.filter { !it.requiredInBar }.distinct().joinToString(",") { it.name }

        fun decodeItemList(raw: String?, fallback: List<ChromeItem>): List<ChromeItem> {
            if (raw == null) return fallback
            if (raw.isBlank()) return emptyList()
            return raw.split(",")
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    if (trimmed.isEmpty()) null else entries.firstOrNull { it.name == trimmed && !it.requiredInBar }
                }
                .distinct()
        }
    }
}
