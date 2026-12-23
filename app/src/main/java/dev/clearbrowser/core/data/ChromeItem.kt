package dev.clearbrowser.core.data

/**
 * Individual controls and browser actions that can live in the bottom chrome bar
 * or fall back into the three-dots popup menu.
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
    ADD_TO_HOMESCREEN,
    SHARE,
    COPY_LINK,
    HIDE_CHROME,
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

        /**
         * Canonical display order for items that live in the three-dots menu (or customizer tray)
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
            ADD_TO_HOMESCREEN,
            SHARE,
            COPY_LINK,
            HIDE_CHROME,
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
         * Returns all customizable actions not currently placed in [barLayout],
         * ordered canonically for the three-dots popup menu and customizer tray.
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
    }
}
