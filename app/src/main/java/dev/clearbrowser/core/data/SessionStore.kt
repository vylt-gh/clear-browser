package dev.clearbrowser.core.data

import android.content.Context
import android.os.Bundle
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One tab, as it is written to disk.
 *
 * Deliberately small and all primitives. This is written on every `onStop`, so
 * it has to be cheap and it has to survive the process being killed moments
 * later.
 */
data class SavedTab(
    val url: String,
    val title: String = "",
    val scrollY: Int = 0,
    val isPrivate: Boolean = false,
)

/**
 * What is needed to put a person back where they were, tabs and all.
 */
data class SessionState(
    val tabs: List<SavedTab> = emptyList(),
    val activeIndex: Int = 0,
    val savedAtMillis: Long = 0L,
) {
    /** False when every tab was blank, so nothing is worth restoring. */
    val hasPage: Boolean
        get() = tabs.any { it.url.isNotBlank() }

    companion object {
        val EMPTY = SessionState()
    }
}

/**
 * Durable session storage, for a session with more than one tab.
 *
 * ## Why a file and not `onSaveInstanceState` alone
 *
 * `onSaveInstanceState` is the fast path and it is the good one: the system
 * persists the Bundle, and it comes back for free after a process death. But it
 * is only written if the process is still alive when the Activity is stopped.
 * A browser is the app most likely to be killed while backgrounded -- the user
 * switches to their authenticator app -- and that is exactly the case where
 * losing the tabs is most annoying.
 *
 * So the tab list is also written to a file on `onStop`. The Bundle gives
 * fidelity (per-tab back history, zoom, scroll) when it survives; the file gives
 * *the tabs back* when it does not.
 *
 * ## Why the Bundle carries the tab list too
 *
 * It could have stored only the WebView states and let the file supply the URLs.
 * It does not, because the two are written at different moments and a mismatch
 * would silently attach one tab's back history to another tab's page. The Bundle
 * is self-contained: if it is present at all, it is the whole session.
 */
class SessionStore(context: Context) {

    private val file = File(context.filesDir, FILE_NAME)

    fun save(state: SessionState) {
        val publicTabs = state.tabs.filterNot { it.isPrivate }
        if (publicTabs.none { it.url.isNotBlank() }) {
            clear()
            return
        }
        val activePublicIndex = if (state.activeIndex in state.tabs.indices && !state.tabs[state.activeIndex].isPrivate) {
            state.tabs.take(state.activeIndex).count { !it.isPrivate }
        } else {
            0
        }.coerceIn(0, (publicTabs.size - 1).coerceAtLeast(0))

        val tabs = JSONArray()
        publicTabs.forEach { tab ->
            tabs.put(
                JSONObject().apply {
                    put(KEY_URL, tab.url)
                    put(KEY_TITLE, tab.title)
                    put(KEY_SCROLL, tab.scrollY)
                },
            )
        }
        val json = JSONObject().apply {
            put(KEY_TABS, tabs)
            put(KEY_ACTIVE, activePublicIndex)
            put(KEY_SAVED_AT, state.savedAtMillis)
        }
        runCatching {
            AtomicJsonFile.write(file, json.toString())
        }.onFailure {
            Log.w(TAG, "Could not persist session", it)
        }
    }

    fun load(): SessionState {
        val text = runCatching { file.readText() }.getOrNull() ?: return SessionState.EMPTY
        return runCatching { parse(text) }.getOrElse {
            Log.w(TAG, "Discarding corrupt session file", it)
            runCatching { AtomicJsonFile.delete(file) }
            SessionState.EMPTY
        }
    }

    private fun parse(text: String): SessionState {
        val json = JSONObject(text)
        val requestedActive = json.optInt(KEY_ACTIVE, 0)
        var remappedActive = -1
        val tabs = json.optJSONArray(KEY_TABS)?.let { array ->
            val list = mutableListOf<SavedTab>()
            for (i in 0 until array.length()) {
                val tab = array.optJSONObject(i) ?: continue
                val isPrivate = tab.optBoolean(KEY_PRIVATE, false)
                if (isPrivate) continue
                if (i == requestedActive) remappedActive = list.size
                list.add(
                    SavedTab(
                        // A blank URL is a real tab -- a fresh one the user had open.
                        // Dropping it would renumber the session and point
                        // `activeIndex` at the wrong tab.
                        url = tab.optString(KEY_URL),
                        title = tab.optString(KEY_TITLE),
                        scrollY = tab.optInt(KEY_SCROLL, 0),
                        isPrivate = false,
                    ),
                )
            }
            list
        }
        // Sessions written before tabs existed have the URL at the top level.
        // Read them as a one-tab session instead of discarding them: the file is
        // the user's only record of where they were.
        val legacyUrl = json.optString(KEY_URL).takeIf { it.isNotBlank() }
        val resolved = when {
            tabs != null -> tabs
            legacyUrl != null -> listOf(SavedTab(legacyUrl, scrollY = json.optInt(KEY_SCROLL, 0)))
            else -> emptyList()
        }
        val activeIndex = when {
            tabs != null && remappedActive >= 0 -> remappedActive
            tabs != null -> 0
            else -> requestedActive
        }.coerceIn(0, maxOf(0, resolved.lastIndex))
        return SessionState(
            tabs = resolved,
            activeIndex = activeIndex,
            savedAtMillis = json.optLong(KEY_SAVED_AT, 0L),
        )
    }

    fun clear() {
        runCatching { AtomicJsonFile.delete(file) }
    }

    companion object {
        private const val TAG = "ClearBrowser"

        /** Key under which [writeBundle]'s output lives in `onSaveInstanceState`. */
        const val BUNDLE_KEY = "session.tabs"

        private const val FILE_NAME = "session/last.json"
        private const val KEY_TABS = "tabs"
        private const val KEY_ACTIVE = "active"
        private const val KEY_URL = "url"
        private const val KEY_TITLE = "title"
        private const val KEY_SCROLL = "scroll"
        private const val KEY_PRIVATE = "private"
        private const val KEY_SAVED_AT = "savedAt"

        private const val BUNDLE_COUNT = "count"
        private const val BUNDLE_ACTIVE = "active"
        private const val BUNDLE_STATE = "state"

        /**
         * Pack the whole session -- tabs plus each engine's own saved state --
         * into one Bundle.
         *
         * [engineStates] is parallel to [tabs] and may contain nulls, which is
         * the normal case for a tab that has never been shown and so has no
         * engine to ask.
         */
        fun writeBundle(
            out: Bundle,
            tabs: List<SavedTab>,
            activeIndex: Int,
            engineStates: List<Bundle?>,
        ) {
            // Clear previous session keys so reusing a Bundle never leaks stale state entries.
            val prevCount = out.getInt(BUNDLE_COUNT, 0)
            for (i in 0 until prevCount) {
                out.remove("$KEY_URL.$i")
                out.remove("$KEY_TITLE.$i")
                out.remove("$KEY_SCROLL.$i")
                out.remove("$KEY_PRIVATE.$i")
                out.remove("$BUNDLE_STATE.$i")
            }
            val publicEntries = tabs.mapIndexedNotNull { idx, tab ->
                if (tab.isPrivate) null else Triple(idx, tab, engineStates.getOrNull(idx))
            }
            val activePublic = publicEntries.indexOfFirst { it.first == activeIndex }.coerceAtLeast(0)
            out.putInt(BUNDLE_COUNT, publicEntries.size)
            out.putInt(BUNDLE_ACTIVE, activePublic)
            publicEntries.forEachIndexed { index, (_, tab, state) ->
                out.putString("$KEY_URL.$index", tab.url)
                out.putString("$KEY_TITLE.$index", tab.title)
                out.putInt("$KEY_SCROLL.$index", tab.scrollY)
                out.putBoolean("$KEY_PRIVATE.$index", false)
                state?.let { out.putBundle("$BUNDLE_STATE.$index", it) }
            }
        }

        /** The inverse of [writeBundle]; null when the Bundle holds no session. */
        fun readBundle(bundle: Bundle): Restored? {
            val count = bundle.getInt(BUNDLE_COUNT, 0)
            if (count <= 0) return null
            val allEntries = (0 until count).mapNotNull { index ->
                if (bundle.getBoolean("$KEY_PRIVATE.$index", false)) return@mapNotNull null
                index to (
                    SavedTab(
                        url = bundle.getString("$KEY_URL.$index").orEmpty(),
                        title = bundle.getString("$KEY_TITLE.$index").orEmpty(),
                        scrollY = bundle.getInt("$KEY_SCROLL.$index", 0),
                        isPrivate = false,
                    ) to bundle.getBundle("$BUNDLE_STATE.$index")
                    )
            }
            if (allEntries.isEmpty()) return null
            val requestedActive = bundle.getInt(BUNDLE_ACTIVE, 0)
            val resolvedActive = allEntries.indexOfFirst { it.first == requestedActive }.coerceAtLeast(0)
            return Restored(
                tabs = allEntries.map { it.second.first },
                activeIndex = resolvedActive,
                engineStates = allEntries.map { it.second.second },
            )
        }
    }

    /** A session read back out of a Bundle, with its engines' own state. */
    data class Restored(
        val tabs: List<SavedTab>,
        val activeIndex: Int,
        val engineStates: List<Bundle?>,
    )
}
