package dev.clearbrowser.core.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Parsed representation of an ICO image entry or raw image data.
 * Pure Kotlin data structure so header/DIB unpacking can be unit tested without Android SDK stubs.
 */
data class ParsedIco(
    val width: Int,
    val height: Int,
    val isPng: Boolean,
    val pngBytes: ByteArray? = null,
    val dibPixels: IntArray? = null,
)

/**
 * Pure Kotlin parser for Windows .ico container files (containing PNG or DIB entries).
 */
object IcoParser {

    fun parse(data: ByteArray): ParsedIco? = parseCandidates(data).firstOrNull()

    fun parseCandidates(data: ByteArray): List<ParsedIco> {
        if (data.size < 6) return emptyList()
        // Header: reserved (0), type (1 = icon), count
        val reserved = readShortLe(data, 0).toInt()
        val type = readShortLe(data, 2).toInt()
        val count = readShortLe(data, 4).toInt() and 0xFFFF
        if (reserved != 0 || type != 1 || count <= 0) return emptyList()
        if (data.size < 6 + count * 16) return emptyList()

        data class IcoEntry(
            val width: Int,
            val height: Int,
            val bpp: Int,
            val size: Int,
            val offset: Int,
        )

        val entries = ArrayList<IcoEntry>(count)
        for (i in 0 until count) {
            val entryOff = 6 + i * 16
            val rawW = data[entryOff].toInt() and 0xFF
            val rawH = data[entryOff + 1].toInt() and 0xFF
            val w = if (rawW == 0) 256 else rawW
            val h = if (rawH == 0) 256 else rawH
            val bpp = readShortLe(data, entryOff + 6).toInt() and 0xFFFF
            val size = readIntLe(data, entryOff + 8)
            val offset = readIntLe(data, entryOff + 12)
            if (offset >= 0 && size > 0 && offset.toLong() + size.toLong() <= data.size.toLong()) {
                entries.add(IcoEntry(w, h, bpp, size, offset))
            }
        }
        if (entries.isEmpty()) return emptyList()

        // Pick best entry: prefer 32px, then 48px, then 64px, then 16px, breaking ties by higher bpp.
        fun sizeScore(e: IcoEntry): Int = when (e.width) {
            32 -> 100
            48 -> 90
            64 -> 80
            16 -> 70
            else -> 60 - kotlin.math.abs(e.width - 32)
        }

        val candidates = entries.sortedWith(compareByDescending<IcoEntry> { sizeScore(it) }.thenByDescending { it.bpp })
        return candidates.mapNotNull { best ->
            parseEntry(data, best.width, best.height, best.offset, best.size)
        }
    }

    private fun parseEntry(
        data: ByteArray,
        entryWidth: Int,
        entryHeight: Int,
        resOff: Int,
        resSize: Int,
    ): ParsedIco? {
        val resEnd = resOff.toLong() + resSize.toLong()

        // Check if embedded PNG (full 8-byte signature)
        if (resSize >= 8 &&
            data[resOff] == 0x89.toByte() &&
            data[resOff + 1] == 0x50.toByte() &&
            data[resOff + 2] == 0x4E.toByte() &&
            data[resOff + 3] == 0x47.toByte() &&
            data[resOff + 4] == 0x0D.toByte() &&
            data[resOff + 5] == 0x0A.toByte() &&
            data[resOff + 6] == 0x1A.toByte() &&
            data[resOff + 7] == 0x0A.toByte()
        ) {
            val pngBytes = data.copyOfRange(resOff, resOff + resSize)
            return ParsedIco(entryWidth, entryHeight, isPng = true, pngBytes = pngBytes)
        }

        // Parse DIB (use Long arithmetic to prevent signed Int overflow)
        if (resSize < 40) return null
        val headerSize = readIntLe(data, resOff)
        if (headerSize < 40 || headerSize.toLong() > resSize.toLong()) return null

        val biWidth = readIntLe(data, resOff + 4)
        val rawBiHeight = readIntLe(data, resOff + 8)
        if (rawBiHeight == Int.MIN_VALUE) return null
        val topDown = rawBiHeight < 0
        val biHeight = kotlin.math.abs(rawBiHeight) / 2
        val biBitCount = readShortLe(data, resOff + 14).toInt() and 0xFFFF
        val biCompression = readIntLe(data, resOff + 16)

        if (biCompression != 0) return null // BI_RGB only
        if (biBitCount != 1 && biBitCount != 4 && biBitCount != 8 && biBitCount != 24 && biBitCount != 32) {
            return null
        }
        if (biWidth <= 0 || biWidth > 512 || biHeight <= 0 || biHeight > 512) return null

        val numColors = if (biBitCount <= 8) {
            val clrUsed = readIntLe(data, resOff + 32)
            if (clrUsed in 1..(1 shl biBitCount)) clrUsed else (1 shl biBitCount)
        } else {
            0
        }

        val palOffL = resOff.toLong() + headerSize.toLong()
        val xorOffL = palOffL + numColors.toLong() * 4L
        val xorStrideL = ((biWidth.toLong() * biBitCount.toLong() + 31L) / 32L) * 4L
        val andOffL = xorOffL + xorStrideL * biHeight.toLong()
        val andStrideL = ((biWidth.toLong() + 31L) / 32L) * 4L

        if (xorOffL > resEnd || andOffL > resEnd) return null
        val palOff = palOffL.toInt()
        val xorOff = xorOffL.toInt()
        val xorStride = xorStrideL.toInt()
        val andOff = andOffL.toInt()
        val andStride = andStrideL.toInt()
        val hasAndMask = andOffL + andStrideL * biHeight.toLong() <= resEnd

        val palette = IntArray(numColors)
        for (c in 0 until numColors) {
            val p = palOff + c * 4
            val b = data[p].toInt() and 0xFF
            val g = data[p + 1].toInt() and 0xFF
            val r = data[p + 2].toInt() and 0xFF
            palette[c] = (r shl 16) or (g shl 8) or b
        }

        val pixels = IntArray(biWidth * biHeight)
        var hasAlpha = false

        if (biBitCount == 32) {
            for (y in 0 until biHeight) {
                val rowY = if (topDown) y else (biHeight - 1 - y)
                val rowStart = xorOff + y * xorStride
                for (x in 0 until biWidth) {
                    val px = rowStart + x * 4
                    val b = data[px].toInt() and 0xFF
                    val g = data[px + 1].toInt() and 0xFF
                    val r = data[px + 2].toInt() and 0xFF
                    val a = data[px + 3].toInt() and 0xFF
                    if (a > 0) hasAlpha = true
                    pixels[rowY * biWidth + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            if (!hasAlpha) {
                for (y in 0 until biHeight) {
                    val rowY = if (topDown) y else (biHeight - 1 - y)
                    val andRow = andOff + y * andStride
                    for (x in 0 until biWidth) {
                        val a = if (hasAndMask) {
                            val bit = (data[andRow + (x / 8)].toInt() shr (7 - (x % 8))) and 1
                            if (bit != 0) 0 else 255
                        } else {
                            255
                        }
                        val rgb = pixels[rowY * biWidth + x] and 0x00FFFFFF
                        pixels[rowY * biWidth + x] = (a shl 24) or rgb
                    }
                }
            }
        } else {
            for (y in 0 until biHeight) {
                val rowY = if (topDown) y else (biHeight - 1 - y)
                val rowStart = xorOff + y * xorStride
                val andRow = andOff + y * andStride
                for (x in 0 until biWidth) {
                    val rgb = when (biBitCount) {
                        24 -> {
                            val px = rowStart + x * 3
                            val b = data[px].toInt() and 0xFF
                            val g = data[px + 1].toInt() and 0xFF
                            val r = data[px + 2].toInt() and 0xFF
                            (r shl 16) or (g shl 8) or b
                        }
                        8 -> {
                            val idx = data[rowStart + x].toInt() and 0xFF
                            if (idx < palette.size) palette[idx] else 0
                        }
                        4 -> {
                            val byteVal = data[rowStart + (x / 2)].toInt() and 0xFF
                            val idx = if (x % 2 == 0) (byteVal shr 4) and 0x0F else byteVal and 0x0F
                            if (idx < palette.size) palette[idx] else 0
                        }
                        1 -> {
                            val bit = (data[rowStart + (x / 8)].toInt() shr (7 - (x % 8))) and 1
                            if (bit < palette.size) palette[bit] else 0
                        }
                        else -> 0
                    }

                    val a = if (hasAndMask) {
                        val bit = (data[andRow + (x / 8)].toInt() shr (7 - (x % 8))) and 1
                        if (bit != 0) 0 else 255
                    } else {
                        255
                    }
                    pixels[rowY * biWidth + x] = (a shl 24) or (rgb and 0x00FFFFFF)
                }
            }
        }

        return ParsedIco(biWidth, biHeight, isPng = false, dibPixels = pixels)
    }

    private fun readShortLe(b: ByteArray, offset: Int): Short {
        return ((b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)).toShort()
    }

    private fun readIntLe(b: ByteArray, offset: Int): Int {
        return (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)
    }
}

/**
 * Decodes downloaded favicon byte arrays (direct PNG/WEBP/JPEG or ICO with PNG/DIB)
 * into bounded Android [Bitmap]s to prevent image-bomb OOMs.
 */
object FaviconDecoder {

    private const val MAX_DIMENSION_PX = 256
    private const val MAX_RAW_DIMENSION_PX = 4096

    internal fun computeSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var sample = 1
        while (width / sample > maxDim || height / sample > maxDim) {
            sample *= 2
        }
        return sample
    }

    private fun decodeBounded(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth > MAX_RAW_DIMENSION_PX || bounds.outHeight > MAX_RAW_DIMENSION_PX) return null
        val sample = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX)
        return runCatching {
            BitmapFactory.decodeByteArray(
                data,
                0,
                data.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull()
    }

    fun decode(data: ByteArray): Bitmap? {
        if (data.isEmpty()) return null

        val isPngMagic = data.size >= 8 &&
            data[0] == 0x89.toByte() &&
            data[1] == 0x50.toByte() &&
            data[2] == 0x4E.toByte() &&
            data[3] == 0x47.toByte() &&
            data[4] == 0x0D.toByte() &&
            data[5] == 0x0A.toByte() &&
            data[6] == 0x1A.toByte() &&
            data[7] == 0x0A.toByte()

        if (isPngMagic) {
            return decodeBounded(data)
        }

        // Try parsing as ICO container, falling back across entries if a PNG candidate is corrupt.
        val candidates = runCatching { IcoParser.parseCandidates(data) }.getOrDefault(emptyList())
        for (parsed in candidates) {
            val decoded = if (parsed.isPng && parsed.pngBytes != null) {
                decodeBounded(parsed.pngBytes)
            } else if (parsed.dibPixels != null) {
                runCatching {
                    Bitmap.createBitmap(parsed.dibPixels, parsed.width, parsed.height, Bitmap.Config.ARGB_8888)
                }.getOrNull()
            } else {
                null
            }
            if (decoded != null) return decoded
        }

        // Fallback: let BitmapFactory attempt to decode directly (WEBP/JPEG/GIF/etc.)
        return decodeBounded(data)
    }
}
