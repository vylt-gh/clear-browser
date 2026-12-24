package dev.clearbrowser

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.getSystemService
import dev.clearbrowser.core.engine.BrowserHost
import dev.clearbrowser.core.engine.DownloadFilenameResolver
import dev.clearbrowser.core.engine.DownloadRequest
import dev.clearbrowser.core.engine.FileRequest
import java.io.File

/**
 * The Activity's half of the engine seam.
 */
class MainActivityHost(private val activity: ComponentActivity) : BrowserHost {

    private var pendingFile: ((List<Uri>?) -> Unit)? = null
    private var pendingCapture: File? = null

    private val filePicker = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uris = when {
            result.resultCode != android.app.Activity.RESULT_OK -> null
            pendingCapture != null -> listOfNotNull(
                runCatching { uriForCapture(pendingCapture!!) }.getOrNull(),
            )
            else -> parsePickedUris(result.data)
        }
        val answer = pendingFile
        pendingFile = null
        discardCapture(keep = !uris.isNullOrEmpty())
        answer?.invoke(uris)
    }

    // Separate launcher so a camera capture grant never collides with a page's getUserMedia request.
    private val capturePermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onCameraPermissionSettled(granted)
    }

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val answer = pendingPermissions
        pendingPermissions = null
        answer?.invoke(granted)
    }

    private val notificationPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Best-effort prompt; DownloadsStore checks permission dynamically. */ }

    private var pendingPermissions: ((Map<String, Boolean>) -> Unit)? = null
    private var pendingCaptureRequest: ((List<Uri>?) -> Unit)? = null

    override fun requestFile(
        request: FileRequest,
        onResult: (List<Uri>?) -> Unit,
    ): Boolean {
        val previous = pendingFile
        pendingFile = null
        previous?.invoke(null)
        val previousCapture = pendingCaptureRequest
        pendingCaptureRequest = null
        previousCapture?.invoke(null)
        discardCapture(keep = false)

        if (request.isCapture) return startCapture(onResult)

        val mimeTypes = request.acceptMimeTypes.mapNotNull { raw ->
            val t = raw.trim()
            when {
                t.contains('/') -> t
                t.startsWith('.') && t.length > 1 ->
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(t.removePrefix(".").lowercase())
                else -> null
            }
        }.distinct()
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            if (mimeTypes.size > 1) {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            } else {
                type = mimeTypes.firstOrNull() ?: "*/*"
            }
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, request.allowsMultiple)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        if (runCatching { intent.resolveActivity(activity.packageManager) }.getOrNull() == null) {
            return false
        }

        pendingFile = onResult
        val launched = runCatching { filePicker.launch(intent) }.isSuccess
        if (!launched) pendingFile = null
        return launched
    }

    private fun startCapture(onResult: (List<Uri>?) -> Unit): Boolean {
        if (hasCameraPermission()) return launchCapture(onResult)

        val previous = pendingCaptureRequest
        pendingCaptureRequest = onResult
        previous?.invoke(null)
        val launched = runCatching { capturePermissionLauncher.launch(Manifest.permission.CAMERA) }.isSuccess
        if (!launched) {
            if (pendingCaptureRequest === onResult) pendingCaptureRequest = null
            return false
        }
        return true
    }

    private fun onCameraPermissionSettled(granted: Boolean) {
        val request = pendingCaptureRequest
        pendingCaptureRequest = null
        when {
            request == null -> Unit
            !granted -> request(null)
            !launchCapture(request) -> request(null)
        }
    }

    private fun launchCapture(onResult: (List<Uri>?) -> Unit): Boolean {
        val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
        if (runCatching { intent.resolveActivity(activity.packageManager) }.getOrNull() == null) {
            return false
        }

        val target = runCatching { newCaptureFile() }.getOrNull() ?: return false
        val outputUri = runCatching { uriForCapture(target) }.getOrNull()
        if (outputUri == null) {
            runCatching { target.delete() }
            return false
        }

        intent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, outputUri)
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )

        pendingCapture = target
        pendingFile = onResult
        val launched = runCatching { filePicker.launch(intent) }.isSuccess
        if (!launched) {
            pendingFile = null
            discardCapture(keep = false)
        }
        return launched
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun newCaptureFile(): File {
        val dir = File(activity.cacheDir, CAPTURE_DIR).apply { mkdirs() }
        // Clean up any orphaned capture files older than 24h from killed processes.
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) runCatching { it.delete() } }
        return File.createTempFile("capture-", ".jpg", dir)
    }

    private fun uriForCapture(file: File): Uri = FileProvider.getUriForFile(
        activity,
        "${activity.packageName}.fileprovider",
        file,
    )

    private fun discardCapture(keep: Boolean) {
        val file = pendingCapture ?: return
        pendingCapture = null
        if (!keep) runCatching { file.delete() }
    }

    private fun parsePickedUris(data: Intent?): List<Uri>? {
        if (data == null) return null
        val clip = data.clipData
        if (clip != null) {
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }
        return listOfNotNull(data.data)
    }

    override fun requestPermissions(
        permissions: List<String>,
        onResult: (Map<String, Boolean>) -> Unit,
    ) {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            onResult(permissions.associateWith { true })
            return
        }
        val previous = pendingPermissions
        pendingPermissions = null
        previous?.invoke(emptyMap())
        pendingPermissions = onResult
        val launched = runCatching { permissionLauncher.launch(missing.toTypedArray()) }.isSuccess
        if (!launched && pendingPermissions === onResult) {
            pendingPermissions = null
            onResult(emptyMap())
        }
    }

    override fun startDownload(request: DownloadRequest): Boolean {
        val uri = runCatching { Uri.parse(request.url) }.getOrNull()
        if (uri == null || uri.scheme?.lowercase() !in DOWNLOADABLE_SCHEMES) {
            Log.w("ClearBrowser", "Refusing to download non-http(s) URL")
            return false
        }
        // Do not leak private-tab downloads into the system-wide DownloadManager history.
        if (request.isPrivate) {
            activity.runOnUiThread {
                Toast.makeText(
                    activity,
                    "Downloads in private tabs are disabled to protect your privacy",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            return false
        }

        val manager = activity.getSystemService<DownloadManager>() ?: return false
        val filename = DownloadFilenameResolver.sanitizeFilename(request.suggestedFilename)

        return runCatching {
            val spec = DownloadManager.Request(uri)
            spec.setTitle(filename)
            spec.setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN)
            spec.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)

            resolveMimeType(request.mimeType, filename)?.let { spec.setMimeType(it) }
            request.userAgent?.takeIf { it.isNotBlank() }
                ?.let { spec.addRequestHeader("User-Agent", it) }

            val downloadId = manager.enqueue(spec)
            (activity.application as? ClearBrowserApp)?.downloads?.onDownloadEnqueued(downloadId, filename)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                Toast.makeText(activity, activity.getString(R.string.download_started, filename), Toast.LENGTH_SHORT).show()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    runCatching {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
            true
        }.onFailure {
            Log.w("ClearBrowser", "Download failed to start: ${it.message}")
        }.getOrDefault(false)
    }

    private fun resolveMimeType(serverMime: String?, filename: String): String? {
        val cleanServerMime = serverMime?.substringBefore(';')?.trim()?.lowercase()?.ifBlank { null }
        val fromName = guessMime(filename)
        val generic = cleanServerMime == null || cleanServerMime == GENERIC_MIME
        return when {
            generic -> fromName
            fromName != null && fromName != GENERIC_MIME -> fromName
            else -> cleanServerMime
        }
    }

    private fun guessMime(filename: String): String? {
        val ext = filename.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    private companion object {
        val DOWNLOADABLE_SCHEMES = setOf("http", "https")
        const val CAPTURE_DIR = "camera-captures"
        const val GENERIC_MIME = "application/octet-stream"
    }
}
