package dev.clearbrowser.core.data

import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Write a small JSON document without ever leaving a half-written file behind.
 *
 * Writes are serialized per destination path, flushed with `fd.sync()`, and
 * renamed over the target using a unique temp file.
 */
internal object AtomicJsonFile {

    private val pathLocks = ConcurrentHashMap<String, Any>()

    private fun lockFor(file: File): Any =
        pathLocks.computeIfAbsent(file.canonicalPathOrAbsolute()) { Any() }

    private fun File.canonicalPathOrAbsolute(): String =
        runCatching { canonicalPath }.getOrDefault(absolutePath)

    fun write(file: File, text: String) {
        synchronized(lockFor(file)) {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.${UUID.randomUUID()}$TEMP_SUFFIX")
            try {
                FileOutputStream(temp).use { fos ->
                    fos.write(text.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                if (!temp.renameTo(file)) {
                    // Replace existing file only if POSIX rename is unavailable; keep backup on failure.
                    val backup = File(file.parentFile, "${file.name}.bak")
                    val hadOriginal = file.exists()
                    if (hadOriginal) {
                        backup.delete()
                        file.renameTo(backup)
                    }
                    if (!temp.renameTo(file)) {
                        if (hadOriginal && backup.exists()) backup.renameTo(file)
                        throw java.io.IOException("Failed to atomically move temp file into ${file.absolutePath}")
                    }
                    backup.delete()
                }
            } catch (t: Throwable) {
                temp.delete()
                throw t
            }
        }
    }

    fun delete(file: File) {
        synchronized(lockFor(file)) {
            file.delete()
            // Clean up both legacy `.tmp` and any orphaned UUID `.tmp` siblings for this file.
            val prefix = "${file.name}."
            file.parentFile?.listFiles()?.forEach { sibling ->
                if (sibling.name.startsWith(prefix) && sibling.name.endsWith(TEMP_SUFFIX)) {
                    sibling.delete()
                }
            }
            File(file.absolutePath + TEMP_SUFFIX).delete()
        }
    }

    private const val TEMP_SUFFIX = ".tmp"
}
