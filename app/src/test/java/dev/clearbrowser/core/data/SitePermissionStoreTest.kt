package dev.clearbrowser.core.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SitePermissionStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun hasPermissionMatchesExactAndNormalizedOrigins() {
        val file = File(tempFolder.root, "site_permissions.json")
        val store = SitePermissionStore(file)

        store.recordPermission("github.com", "Location")
        store.recordPermission("https://www.example.org", "Camera and Microphone")

        assertTrue(store.hasPermission("github.com", "Location"))
        assertTrue(store.hasPermission("https://github.com", "Location"))
        assertTrue(store.hasPermission("http://www.github.com", "location"))
        assertTrue(store.hasPermission("example.org", "Camera and Microphone"))
        assertTrue(store.hasPermission("example.org", "camera"))

        assertFalse(store.hasPermission("github.com", "Notifications"))
        assertFalse(store.hasPermission("other.com", "Location"))

        store.recordPermission("webxr.io", "Virtual & Augmented Reality (XR)")
        assertTrue(store.hasPermission("webxr.io", "Virtual & Augmented Reality (XR)"))

        store.recordPermission("media.net", "Autoplay media")
        assertTrue(store.hasPermission("media.net", "Autoplay media"))
    }

    @Test
    fun singleCameraGrantDoesNotEscalateToCameraAndMicrophone() {
        val file = File(tempFolder.root, "site_permissions_esc.json")
        val store = SitePermissionStore(file)

        store.recordPermission("https://video.example.com", "Camera")
        assertTrue(store.hasPermission("https://video.example.com", "Camera"))
        assertFalse(store.hasPermission("https://video.example.com", "Camera and Microphone"))
        assertFalse(store.hasPermission("https://video.example.com", "Microphone"))
    }

    @Test
    fun uppercaseSchemesAndDifferentSchemePortsDoNotCollide() {
        val file = File(tempFolder.root, "site_permissions_scheme.json")
        val store = SitePermissionStore(file)

        store.recordPermission("HTTPS://good.example.com", "location")
        assertFalse(store.hasPermission("HTTPS://evil.example.com", "location"))
        assertFalse(store.hasPermission("http://good.example.com", "location"))
        assertFalse(store.hasPermission("https://good.example.com:8443", "location"))
        assertTrue(store.hasPermission("https://good.example.com", "location"))

        // Revoking via normalized form removes the grant
        store.revoke("https://www.good.example.com", "LOCATION")
        assertFalse(store.hasPermission("https://good.example.com", "location"))
    }

    @Test
    fun emptyHostAndNonHttpSchemesAreIsolatedAndLegacyRevokesWork() {
        val file = File(tempFolder.root, "site_permissions_r4.json")
        val store = SitePermissionStore(file)

        store.recordPermission("https://", "location")
        store.recordPermission("http://:8080", "location")
        store.recordPermission("https:///path", "location")
        assertTrue(store.permissions.value.isEmpty())

        store.recordPermission("https://example.com/secret?token=abc", "location")
        assertEquals("https://example.com:443", store.permissions.value.first().origin)
        assertFalse(store.hasPermission("wss://example.com", "location"))
        assertFalse(store.hasPermission("file://example.com", "location"))

        // Legacy host-only grant can still be revoked via scheme+host origin
        store.recordPermission("legacy.example.com", "camera")
        assertTrue(store.hasPermission("https://legacy.example.com", "camera"))
        store.revoke("https://legacy.example.com", "camera")
        assertFalse(store.hasPermission("https://legacy.example.com", "camera"))
    }
}
