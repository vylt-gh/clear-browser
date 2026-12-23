package dev.clearbrowser.core.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.lang.ref.WeakReference

internal fun findVisibleSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView && view.visibility == View.VISIBLE && view.holder.surface?.isValid == true) {
        return view
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val found = findVisibleSurfaceView(view.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}

internal object SamplerWorker {
    private val thread = HandlerThread("ClearBrowser-Sampler").apply {
        isDaemon = true
        start()
    }
    val handler = Handler(thread.looper)
}

/**
 * Low-overhead backdrop sampler for frosted glass and Liquid Glass chrome.
 *
 * - For `CLEAR` / `ACRYLIC`: captures a 96x20 sample and runs a 3-pass sliding-window
 *   box blur + temporal EMA on a dedicated background [HandlerThread].
 * - For `LIQUID_GLASS`: captures a crisp 320x64 sample (with symmetric padding around the
 *   bar region for optical bevel refraction) at ~60fps with zero ghosting so the AGSL
 *   GPU lens shader can bend and disperse live webpage pixels around the curved rim.
 */
class ChromeBackdropSampler(
    private val isLiquidGlass: () -> Boolean = { false },
    private val onBackdropSampled: (ImageBitmap) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerHandler = SamplerWorker.handler

    @Volatile
    private var isSampling = false

    @Volatile
    private var destroyed = false

    @Volatile
    private var generation = 0L

    private var lastSampleTime = 0L
    private var hasPendingSample = false
    private var lastRootView: WeakReference<View>? = null
    @Volatile
    private var hasHistory = false
    private var lastLiquidMode = false

    private val frostedWidth = 96
    private val frostedHeight = 20
    private val liquidWidth = 480
    private val liquidHeight = 96

    private val surfaceLoc = IntArray(2)

    private val sampleBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val blurredBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val liquidSampleBmp = Bitmap.createBitmap(liquidWidth, liquidHeight, Bitmap.Config.ARGB_8888)
    private val buf1 = IntArray(frostedWidth * frostedHeight)
    private val buf2 = IntArray(frostedWidth * frostedHeight)
    private val temporalBuf = IntArray(frostedWidth * frostedHeight)

    private var cachedSurfaceView: WeakReference<SurfaceView>? = null

    fun reset() {
        generation++
        hasHistory = false
        hasPendingSample = false
        lastSampleTime = 0L
        cachedSurfaceView = null
        lastRootView = null
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun destroy() {
        destroyed = true
        reset()
        workerHandler.post {
            if (!isSampling) {
                runCatching { sampleBmp.recycle() }
                runCatching { blurredBmp.recycle() }
                runCatching { liquidSampleBmp.recycle() }
            }
        }
    }

    fun sample(root: View?, force: Boolean = false) {
        if (destroyed || root == null) return
        lastRootView = WeakReference(root)

        val liquidMode = isLiquidGlass()
        val modeChanged = liquidMode != lastLiquidMode
        if (modeChanged) {
            lastLiquidMode = liquidMode
            hasHistory = false
        }
        val minIntervalMs = if (liquidMode) 16L else 28L

        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSampleTime
        if (!force && !modeChanged && elapsed < minIntervalMs) {
            if (!hasPendingSample) {
                hasPendingSample = true
                mainHandler.postDelayed({
                    hasPendingSample = false
                    sample(lastRootView?.get(), force = true)
                }, minIntervalMs - elapsed)
            }
            return
        }

        if (isSampling) {
            if ((force || modeChanged) && !hasPendingSample) {
                hasPendingSample = true
                mainHandler.postDelayed({
                    hasPendingSample = false
                    sample(lastRootView?.get(), force = true)
                }, minIntervalMs)
            }
            return
        }

        val cached = cachedSurfaceView?.get()
        val surfaceView = if (cached != null &&
            cached.isAttachedToWindow &&
            cached.visibility == View.VISIBLE &&
            cached.holder.surface?.isValid == true
        ) {
            cached
        } else {
            findVisibleSurfaceView(root)?.also { cachedSurfaceView = WeakReference(it) } ?: return
        }
        val surface = surfaceView.holder.surface
        if (surface == null || !surface.isValid) return

        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0) return

        val density = surfaceView.resources.displayMetrics.density
        val marginPx = (12 * density).toInt()
        val barHeightPx = (56 * density).toInt()
        if (width <= marginPx * 2 || height <= barHeightPx) return

        val reqGen = generation
        isSampling = true
        lastSampleTime = now

        val insets = surfaceView.rootWindowInsets
        val navLeft: Int
        val navRight: Int
        val bottomInset: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            val nav = insets.getInsets(WindowInsets.Type.navigationBars())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            navLeft = nav.left
            navRight = nav.right
            bottomInset = maxOf(nav.bottom, ime.bottom)
        } else if (insets != null) {
            @Suppress("DEPRECATION")
            navLeft = insets.systemWindowInsetLeft
            @Suppress("DEPRECATION")
            navRight = insets.systemWindowInsetRight
            @Suppress("DEPRECATION")
            bottomInset = insets.systemWindowInsetBottom
        } else {
            navLeft = 0
            navRight = 0
            bottomInset = 0
        }

        surfaceView.getLocationInWindow(surfaceLoc)
        val rootW = surfaceView.rootView?.width?.takeIf { it > 0 } ?: width
        val rootH = surfaceView.rootView?.height?.takeIf { it > 0 } ?: height

        val padPx = if (liquidMode) (LIQUID_BACKDROP_PAD_DP * density).toInt().coerceAtMost(marginPx) else 0
        val barBottom = (rootH - bottomInset - marginPx - surfaceLoc[1]).coerceIn(barHeightPx, height)
        val barTop = (barBottom - barHeightPx).coerceAtLeast(0)
        val barLeft = (navLeft + marginPx - surfaceLoc[0]).coerceIn(0, (width - 1).coerceAtLeast(0))
        val barRight = (rootW - navRight - marginPx - surfaceLoc[0]).coerceIn((barLeft + 1).coerceAtMost(width), width)

        val srcRect = Rect(
            (barLeft - padPx).coerceAtLeast(0),
            (barTop - padPx).coerceAtLeast(0),
            (barRight + padPx).coerceAtMost(width),
            (barBottom + padPx).coerceAtMost(height),
        )

        val targetBmp = if (liquidMode) liquidSampleBmp else sampleBmp

        try {
            if (targetBmp.isRecycled) {
                isSampling = false
                return
            }
            PixelCopy.request(
                surfaceView,
                srcRect,
                targetBmp,
                { result ->
                    try {
                        if (destroyed || reqGen != generation) return@request
                        if (result == PixelCopy.SUCCESS && !targetBmp.isRecycled) {
                            val out = if (liquidMode) {
                                Bitmap.createBitmap(targetBmp)
                            } else {
                                if (blurredBmp.isRecycled) return@request
                                applyWideSpreadBlur(targetBmp, blurredBmp, reqGen)
                                if (destroyed || reqGen != generation) return@request
                                Bitmap.createBitmap(blurredBmp)
                            }
                            val imageBitmap = out.asImageBitmap()
                            mainHandler.post {
                                if (!destroyed && reqGen == generation) {
                                    onBackdropSampled(imageBitmap)
                                } else {
                                    out.recycle()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Backdrop sample failed", e)
                    } finally {
                        isSampling = false
                        if (destroyed) {
                            runCatching { sampleBmp.recycle() }
                            runCatching { blurredBmp.recycle() }
                            runCatching { liquidSampleBmp.recycle() }
                        }
                    }
                },
                workerHandler,
            )
        } catch (e: Exception) {
            isSampling = false
            Log.w(TAG, "PixelCopy request failed", e)
        }
    }

    /**
     * 3-pass separable sliding-window box blur (O(w*h)) with temporal EMA blending.
     */
    private fun applyWideSpreadBlur(src: Bitmap, dst: Bitmap, reqGen: Long) {
        src.getPixels(buf1, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
        val w = frostedWidth
        val h = frostedHeight
        val rx = 7
        val ry = 4

        repeat(3) {
            // Horizontal sliding window: buf1 -> buf2
            for (y in 0 until h) {
                val rowOffset = y * w
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var count = 0
                for (kx in 0..rx.coerceAtMost(w - 1)) {
                    val p = buf1[rowOffset + kx]
                    sumR += (p shr 16) and 0xFF
                    sumG += (p shr 8) and 0xFF
                    sumB += p and 0xFF
                    count++
                }
                for (x in 0 until w) {
                    buf2[rowOffset + x] =
                        (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                    val addX = x + rx + 1
                    if (addX < w) {
                        val p = buf1[rowOffset + addX]
                        sumR += (p shr 16) and 0xFF
                        sumG += (p shr 8) and 0xFF
                        sumB += p and 0xFF
                        count++
                    }
                    val remX = x - rx
                    if (remX >= 0) {
                        val p = buf1[rowOffset + remX]
                        sumR -= (p shr 16) and 0xFF
                        sumG -= (p shr 8) and 0xFF
                        sumB -= p and 0xFF
                        count--
                    }
                }
            }

            // Vertical sliding window: buf2 -> buf1
            for (x in 0 until w) {
                var sumR = 0
                var sumG = 0
                var sumB = 0
                var count = 0
                for (ky in 0..ry.coerceAtMost(h - 1)) {
                    val p = buf2[ky * w + x]
                    sumR += (p shr 16) and 0xFF
                    sumG += (p shr 8) and 0xFF
                    sumB += p and 0xFF
                    count++
                }
                for (y in 0 until h) {
                    buf1[y * w + x] =
                        (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                    val addY = y + ry + 1
                    if (addY < h) {
                        val p = buf2[addY * w + x]
                        sumR += (p shr 16) and 0xFF
                        sumG += (p shr 8) and 0xFF
                        sumB += p and 0xFF
                        count++
                    }
                    val remY = y - ry
                    if (remY >= 0) {
                        val p = buf2[remY * w + x]
                        sumR -= (p shr 16) and 0xFF
                        sumG -= (p shr 8) and 0xFF
                        sumB -= p and 0xFF
                        count--
                    }
                }
            }
        }

        val total = w * h
        if (destroyed || reqGen != generation) return
        if (!hasHistory) {
            System.arraycopy(buf1, 0, temporalBuf, 0, total)
            hasHistory = true
        } else {
            for (i in 0 until total) {
                val prev = temporalBuf[i]
                val curr = buf1[i]
                val r = (((prev shr 16) and 0xFF) * 70 + ((curr shr 16) and 0xFF) * 30) / 100
                val g = (((prev shr 8) and 0xFF) * 70 + ((curr shr 8) and 0xFF) * 30) / 100
                val b = ((prev and 0xFF) * 70 + (curr and 0xFF) * 30) / 100
                temporalBuf[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        dst.setPixels(temporalBuf, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
    }

    companion object {
        private const val TAG = "ChromeBackdropSampler"
        const val LIQUID_BACKDROP_PAD_DP = 12
    }
}
