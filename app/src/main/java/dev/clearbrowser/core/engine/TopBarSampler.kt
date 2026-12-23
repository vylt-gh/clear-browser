package dev.clearbrowser.core.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.View

/**
 * Samples the top region of the webpage on page load using [PixelCopy],
 * analyzes the dominant vs. average color, and computes the top bar theme color.
 *
 * - Overwhelming majority: If >= 50% of the sampled top region is one color,
 *   that dominant color is chosen (e.g. Hacker News orange `#ff6600`).
 * - Mixed / Diverse: If no single color dominates, computes the average RGB color.
 *
 * Sampled on page load and kept static for the duration of the page.
 */
class TopBarSampler(
    private val onColorSampled: (Int, Boolean) -> Unit, // colorInt, isLight
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerHandler = SamplerWorker.handler

    @Volatile
    private var isSampling = false

    @Volatile
    private var generation = 0L

    private var lastSampledUrl: String? = null

    fun reset() {
        generation++
        lastSampledUrl = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    /**
     * Request a top bar color sample for [url].
     * If already sampled for this exact [url], skips to prevent redundant work.
     */
    fun sample(root: View, url: String?, force: Boolean = false) {
        if (url.isNullOrBlank() || url == ABOUT_BLANK) return
        if (!force && url == lastSampledUrl) return
        if (isSampling) return

        val surfaceView = findVisibleSurfaceView(root) ?: return
        val surface = surfaceView.holder.surface
        if (surface == null || !surface.isValid) return
        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0) return

        val reqGen = generation
        val sampleHeight = 24.coerceAtMost(height)
        val srcRect = Rect(0, 0, width, sampleHeight)

        var bmp: Bitmap? = null
        isSampling = true
        try {
            // Downscale straight in PixelCopy instead of allocating a full-width ARGB_8888 bitmap.
            bmp = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888)
            val targetBmp = bmp
            PixelCopy.request(
                surfaceView,
                srcRect,
                targetBmp,
                { result ->
                    try {
                        if (result == PixelCopy.SUCCESS && reqGen == generation) {
                            val analysis = analyzeTopBarColor(targetBmp)
                            if (analysis != null) {
                                mainHandler.post {
                                    if (reqGen == generation) {
                                        lastSampledUrl = url
                                        onColorSampled(analysis.color, analysis.isLight)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Top bar color analysis failed", e)
                    } finally {
                        targetBmp.recycle()
                        isSampling = false
                    }
                },
                workerHandler,
            )
        } catch (e: Exception) {
            bmp?.recycle()
            isSampling = false
            Log.w(TAG, "TopBarSampler PixelCopy failed", e)
        }
    }

    data class ColorResult(val color: Int, val isLight: Boolean)

    internal fun analyzeTopBarColor(bitmap: Bitmap): ColorResult? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return analyzePixels(pixels)
    }

    internal fun analyzePixels(pixels: List<Int>): ColorResult? =
        analyzePixels(pixels.toIntArray())

    private fun analyzePixels(pixels: IntArray): ColorResult? {
        val clusterCounts = HashMap<Int, Int>()
        val clusterSumR = HashMap<Int, Long>()
        val clusterSumG = HashMap<Int, Long>()
        val clusterSumB = HashMap<Int, Long>()

        var totalR = 0L
        var totalG = 0L
        var totalB = 0L
        var validCount = 0

        for (pixel in pixels) {
            val a = (pixel ushr 24) and 0xFF
            if (a < 128) continue

            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF

            val qKey = ((r / 8) shl 10) or ((g / 8) shl 5) or (b / 8)

            clusterCounts[qKey] = (clusterCounts[qKey] ?: 0) + 1
            clusterSumR[qKey] = (clusterSumR[qKey] ?: 0L) + r
            clusterSumG[qKey] = (clusterSumG[qKey] ?: 0L) + g
            clusterSumB[qKey] = (clusterSumB[qKey] ?: 0L) + b

            totalR += r
            totalG += g
            totalB += b
            validCount++
        }

        if (validCount == 0) return null

        val topCluster = clusterCounts.maxByOrNull { it.value } ?: return null
        val majorityThreshold = 0.50f

        val finalR: Int
        val finalG: Int
        val finalB: Int

        if (topCluster.value.toFloat() / validCount >= majorityThreshold) {
            val key = topCluster.key
            finalR = ((clusterSumR[key] ?: 0L) / topCluster.value).toInt()
            finalG = ((clusterSumG[key] ?: 0L) / topCluster.value).toInt()
            finalB = ((clusterSumB[key] ?: 0L) / topCluster.value).toInt()
        } else {
            finalR = (totalR / validCount).toInt()
            finalG = (totalG / validCount).toInt()
            finalB = (totalB / validCount).toInt()
        }

        val color = (0xFF shl 24) or (finalR shl 16) or (finalG shl 8) or finalB
        val lum = 0.2126 * (finalR / 255.0) + 0.7152 * (finalG / 255.0) + 0.0722 * (finalB / 255.0)
        val isLight = lum > 0.45

        return ColorResult(color, isLight)
    }

    companion object {
        private const val TAG = "TopBarSampler"
        private const val SAMPLE_W = 64
        private const val SAMPLE_H = 12
    }
}
