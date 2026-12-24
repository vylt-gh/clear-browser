package dev.clearbrowser.core.engine

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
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
import kotlin.math.abs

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
 * A backdrop sample paired with the exact window-space rectangle it covers.
 *
 * Carrying [srcRectInWindow] alongside [bitmap] guarantees pixel-exact mapping inside
 * draw phases (including when clamped to `SurfaceView` edges or animated by IME/sheets).
 */
data class BackdropSample(
    val bitmap: ImageBitmap,
    val srcRectInWindow: RectF,
)

/**
 * Low-overhead backdrop sampler for frosted glass and Liquid Glass chrome.
 *
 * - For `CLEAR` / `ACRYLIC`: captures a 96x20 sample and runs a 3-pass sliding-window
 *   box blur + temporal EMA on [SamplerWorker].
 * - For `LIQUID_GLASS`: captures a triple-buffered 256x48 raw sample and hands it straight
 *   to Compose so Skia Gaussian blur + AGSL lens refraction run purely on the GPU.
 *
 * When a capture request arrives while a `PixelCopy` is already in flight, the sampler sets
 * a coalesced pending flag and immediately dispatches the next frame on completion instead
 * of sleeping on a fixed `postDelayed` timer.
 */
class ChromeBackdropSampler(
    private val isLiquidGlass: () -> Boolean = { false },
    private val onBackdropSampled: (BackdropSample) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerHandler = SamplerWorker.handler
    private val stateLock = Any()

    private var isSampling = false
    private var destroyed = false
    private var generation = 0L

    private var lastSampleTime = 0L
    private var pendingResample = false
    private var pendingForce = false
    private var retryScheduled = false
    private var lastLiquidMode = false
    private var hasHistory = false

    private var lastRootView: WeakReference<View>? = null
    private var cachedSurfaceView: WeakReference<SurfaceView>? = null

    private var hasBarBounds = false
    private var lastBarLeft = 0f
    private var lastBarTop = 0f
    private var lastBarRight = 0f
    private var lastBarBottom = 0f

    private var hasPendingBounds = false
    private var pendingBarLeft = 0f
    private var pendingBarTop = 0f
    private var pendingBarRight = 0f
    private var pendingBarBottom = 0f

    private val surfaceLoc = IntArray(2)
    private val reusableSrcRect = Rect()

    private val frostedWidth = 96
    private val frostedHeight = 20
    private val liquidWidth = 256
    private val liquidHeight = 48

    private val sampleBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val blurredBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val buf1 = IntArray(frostedWidth * frostedHeight)
    private val buf2 = IntArray(frostedWidth * frostedHeight)
    private val temporalBuf = IntArray(frostedWidth * frostedHeight)

    // Triple-buffered raw bitmaps so RenderThread never races with an in-flight PixelCopy write.
    private val liquidBuffers = Array(3) {
        Bitmap.createBitmap(liquidWidth, liquidHeight, Bitmap.Config.ARGB_8888)
    }
    private val liquidImages = Array(3) { idx ->
        liquidBuffers[idx].asImageBitmap()
    }
    private var liquidWriteIndex = 0
    private var recycledOnDestroy = false

    private val retryRunnable = Runnable {
        val root: View?
        val useBounds: Boolean
        val l: Float
        val t: Float
        val r: Float
        val b: Float
        synchronized(stateLock) {
            retryScheduled = false
            if (destroyed) return@Runnable
            root = lastRootView?.get()
            useBounds = hasBarBounds
            l = lastBarLeft
            t = lastBarTop
            r = lastBarRight
            b = lastBarBottom
        }
        val saved = if (useBounds) RectF(l, t, r, b) else null
        sample(root, force = false, barBoundsInWindow = saved)
    }

    private val pendingDispatchRunnable = Runnable {
        val root: View?
        val useBounds: Boolean
        val forceNext: Boolean
        val l: Float
        val t: Float
        val r: Float
        val b: Float
        synchronized(stateLock) {
            if (destroyed || !pendingResample) return@Runnable
            pendingResample = false
            forceNext = pendingForce
            pendingForce = false
            root = lastRootView?.get()
            useBounds = hasPendingBounds || hasBarBounds
            if (hasPendingBounds) {
                l = pendingBarLeft
                t = pendingBarTop
                r = pendingBarRight
                b = pendingBarBottom
            } else {
                l = lastBarLeft
                t = lastBarTop
                r = lastBarRight
                b = lastBarBottom
            }
            hasPendingBounds = false
        }
        val saved = if (useBounds) RectF(l, t, r, b) else null
        sample(root, force = forceNext, barBoundsInWindow = saved)
    }

    fun reset() {
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(pendingDispatchRunnable)
        synchronized(stateLock) {
            generation++
            hasHistory = false
            pendingResample = false
            pendingForce = false
            retryScheduled = false
            hasBarBounds = false
            hasPendingBounds = false
            lastSampleTime = 0L
            cachedSurfaceView = null
            lastRootView = null
        }
    }

    fun destroy() {
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(pendingDispatchRunnable)
        val shouldRecycleNow: Boolean
        synchronized(stateLock) {
            destroyed = true
            generation++
            hasHistory = false
            pendingResample = false
            pendingForce = false
            retryScheduled = false
            hasBarBounds = false
            hasPendingBounds = false
            cachedSurfaceView = null
            lastRootView = null
            shouldRecycleNow = !isSampling && !recycledOnDestroy
            if (shouldRecycleNow) recycledOnDestroy = true
        }
        if (shouldRecycleNow) {
            recycleInternalScratchBitmaps()
        }
    }

    private fun recycleInternalScratchBitmaps() {
        // Never recycle exposed liquidBuffers: Compose/RenderThread may still reference the last emitted ImageBitmap.
        workerHandler.post {
            runCatching { if (!sampleBmp.isRecycled) sampleBmp.recycle() }
            runCatching { if (!blurredBmp.isRecycled) blurredBmp.recycle() }
        }
    }

    fun sample(root: View?, force: Boolean = false, barBoundsInWindow: RectF? = null) {
        if (root == null) return
        val liquidMode = isLiquidGlass()
        val now = SystemClock.uptimeMillis()
        val reqGen: Long

        synchronized(stateLock) {
            if (destroyed) return
            if (lastRootView?.get() !== root) {
                lastRootView = WeakReference(root)
            }
            val modeChanged = liquidMode != lastLiquidMode
            if (modeChanged) {
                lastLiquidMode = liquidMode
                hasHistory = false
            }

            val boundsChanged = if (barBoundsInWindow != null &&
                barBoundsInWindow.width() > 0f &&
                barBoundsInWindow.height() > 0f
            ) {
                val changed = !hasBarBounds ||
                    abs(barBoundsInWindow.left - lastBarLeft) > 1.5f ||
                    abs(barBoundsInWindow.top - lastBarTop) > 1.5f ||
                    abs(barBoundsInWindow.right - lastBarRight) > 1.5f ||
                    abs(barBoundsInWindow.bottom - lastBarBottom) > 1.5f
                hasBarBounds = true
                lastBarLeft = barBoundsInWindow.left
                lastBarTop = barBoundsInWindow.top
                lastBarRight = barBoundsInWindow.right
                lastBarBottom = barBoundsInWindow.bottom
                changed
            } else {
                false
            }

            if (isSampling) {
                pendingResample = true
                if (force || modeChanged || boundsChanged) pendingForce = true
                if (barBoundsInWindow != null && barBoundsInWindow.width() > 0f && barBoundsInWindow.height() > 0f) {
                    hasPendingBounds = true
                    pendingBarLeft = barBoundsInWindow.left
                    pendingBarTop = barBoundsInWindow.top
                    pendingBarRight = barBoundsInWindow.right
                    pendingBarBottom = barBoundsInWindow.bottom
                }
                return
            }

            val minIntervalMs = if (liquidMode) 8L else 28L
            val elapsed = now - lastSampleTime
            if (!force && !modeChanged && !boundsChanged && elapsed < minIntervalMs) {
                if (!retryScheduled) {
                    retryScheduled = true
                    mainHandler.postDelayed(retryRunnable, (minIntervalMs - elapsed).coerceAtLeast(1L))
                }
                return
            }

            reqGen = generation
            isSampling = true
            lastSampleTime = now
        }

        val cached = synchronized(stateLock) { cachedSurfaceView?.get() }
        val surfaceView = if (cached != null &&
            cached.isAttachedToWindow &&
            cached.visibility == View.VISIBLE &&
            cached.holder.surface?.isValid == true
        ) {
            cached
        } else {
            findVisibleSurfaceView(root)?.also { found ->
                synchronized(stateLock) { cachedSurfaceView = WeakReference(found) }
            }
        }
        val surface = surfaceView?.holder?.surface
        if (surfaceView == null || surface == null || !surface.isValid) {
            finishSampling(reqGen)
            return
        }

        val width = surfaceView.width
        val height = surfaceView.height
        val density = surfaceView.resources.displayMetrics.density
        val marginPx = (12 * density).toInt()
        val barHeightPx = (56 * density).toInt()
        if (width <= marginPx * 2 || height <= barHeightPx) {
            finishSampling(reqGen)
            return
        }

        surfaceView.getLocationInWindow(surfaceLoc)
        val padPx = if (liquidMode) (LIQUID_BACKDROP_PAD_DP * density).toInt() else 0

        val barLeft: Int
        val barTop: Int
        val barRight: Int
        val barBottom: Int
        val useRealBounds: Boolean
        val bl: Float
        val bt: Float
        val br: Float
        val bb: Float
        synchronized(stateLock) {
            useRealBounds = hasBarBounds
            bl = lastBarLeft
            bt = lastBarTop
            br = lastBarRight
            bb = lastBarBottom
        }

        if (useRealBounds && bb > bt && br > bl) {
            barLeft = (bl - surfaceLoc[0]).toInt()
            barTop = (bt - surfaceLoc[1]).toInt()
            barRight = (br - surfaceLoc[0]).toInt()
            barBottom = (bb - surfaceLoc[1]).toInt()
        } else {
            val insets = surfaceView.rootWindowInsets
            val navLeft: Int
            val navRight: Int
            val bottomInset: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
                val nav = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout())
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
            val rootW = surfaceView.rootView?.width?.takeIf { it > 0 } ?: width
            val rootH = surfaceView.rootView?.height?.takeIf { it > 0 } ?: height
            barBottom = rootH - bottomInset - marginPx - surfaceLoc[1]
            barTop = barBottom - barHeightPx
            barLeft = navLeft + marginPx - surfaceLoc[0]
            barRight = rootW - navRight - marginPx - surfaceLoc[0]
        }

        val localLeft = (barLeft - padPx).coerceIn(0, width)
        val localTop = (barTop - padPx).coerceIn(0, height)
        val localRight = (barRight + padPx).coerceIn(0, width)
        val localBottom = (barBottom + padPx).coerceIn(0, height)
        if (localRight <= localLeft || localBottom <= localTop) {
            finishSampling(reqGen)
            return
        }

        reusableSrcRect.set(localLeft, localTop, localRight, localBottom)
        val srcRectInWindow = RectF(
            (localLeft + surfaceLoc[0]).toFloat(),
            (localTop + surfaceLoc[1]).toFloat(),
            (localRight + surfaceLoc[0]).toFloat(),
            (localBottom + surfaceLoc[1]).toFloat(),
        )

        val writeIdx: Int
        val targetBmp: Bitmap
        val abortBeforeRequest: Boolean
        synchronized(stateLock) {
            if (destroyed || reqGen != generation) {
                abortBeforeRequest = true
                writeIdx = 0
                targetBmp = sampleBmp
            } else {
                writeIdx = liquidWriteIndex
                targetBmp = if (liquidMode) liquidBuffers[writeIdx] else sampleBmp
                abortBeforeRequest = targetBmp.isRecycled
            }
        }
        if (abortBeforeRequest) {
            if (finishSampling(reqGen)) {
                recycleInternalScratchBitmaps()
            }
            return
        }

        try {
            PixelCopy.request(
                surfaceView,
                reusableSrcRect,
                targetBmp,
                { result ->
                    var recycleAfter = false
                    try {
                        val valid: Boolean
                        synchronized(stateLock) {
                            valid = !destroyed && reqGen == generation
                        }
                        if (valid && result == PixelCopy.SUCCESS && !targetBmp.isRecycled) {
                            if (liquidMode) {
                                val imageBitmap = synchronized(stateLock) {
                                    liquidWriteIndex = (writeIdx + 1) % liquidBuffers.size
                                    liquidImages[writeIdx]
                                }
                                val sample = BackdropSample(imageBitmap, srcRectInWindow)
                                mainHandler.post {
                                    val stillValid = synchronized(stateLock) { !destroyed && reqGen == generation }
                                    if (stillValid) {
                                        onBackdropSampled(sample)
                                    }
                                }
                            } else {
                                if (!blurredBmp.isRecycled) {
                                    applyWideSpreadBlur(targetBmp, blurredBmp, reqGen)
                                    val stillValid = synchronized(stateLock) { !destroyed && reqGen == generation }
                                    if (stillValid) {
                                        val out = Bitmap.createBitmap(blurredBmp)
                                        val sample = BackdropSample(out.asImageBitmap(), srcRectInWindow)
                                        mainHandler.post {
                                            val deliver = synchronized(stateLock) { !destroyed && reqGen == generation }
                                            if (deliver) {
                                                onBackdropSampled(sample)
                                            } else {
                                                out.recycle()
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (valid && result != PixelCopy.SUCCESS) {
                            val nowMs = SystemClock.uptimeMillis()
                            if (nowMs - lastCopyErrorLogMs > 500L) {
                                lastCopyErrorLogMs = nowMs
                                Log.w(TAG, "PixelCopy non-success=$result src=$reusableSrcRect win=${surfaceView.width}x${surfaceView.height}")
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Backdrop sample failed", e)
                    } finally {
                        recycleAfter = finishSampling(reqGen)
                    }
                    if (recycleAfter) {
                        runCatching { if (!sampleBmp.isRecycled) sampleBmp.recycle() }
                        runCatching { if (!blurredBmp.isRecycled) blurredBmp.recycle() }
                    }
                },
                workerHandler,
            )
        } catch (e: Exception) {
            finishSampling(reqGen)
            Log.w(TAG, "PixelCopy request failed", e)
        }
    }

    private var lastCopyErrorLogMs = 0L

    private fun finishSampling(reqGen: Long): Boolean {
        val dispatchPending: Boolean
        val recycleNow: Boolean
        synchronized(stateLock) {
            isSampling = false
            recycleNow = destroyed && !recycledOnDestroy
            if (recycleNow) recycledOnDestroy = true
            dispatchPending = !destroyed && pendingResample
        }
        if (dispatchPending) {
            mainHandler.post(pendingDispatchRunnable)
        }
        return recycleNow
    }

    private fun applyWideSpreadBlur(src: Bitmap, dst: Bitmap, reqGen: Long) {
        src.getPixels(buf1, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
        val w = frostedWidth
        val h = frostedHeight
        applyBoxBlur(buf1 = buf1, buf2 = buf2, w = w, h = h, rx = 7, ry = 4, passes = 3)

        val total = w * h
        synchronized(stateLock) {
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
        }

        dst.setPixels(temporalBuf, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
    }

    companion object {
        private const val TAG = "ChromeBackdropSampler"
        // Zero dead padding: RenderEffect clips to layer bounds before blurring/refracting,
        // so extra capture margin was wasted PixelCopy bandwidth and upload cost.
        const val LIQUID_BACKDROP_PAD_DP = 0

        /**
         * Separable sliding-window box blur (O(w*h)). Repeated passes approximate a smooth
         * continuous Gaussian kernel with zero double-vision ghosting.
         */
        internal fun applyBoxBlur(
            buf1: IntArray,
            buf2: IntArray,
            w: Int,
            h: Int,
            rx: Int,
            ry: Int,
            passes: Int = 3,
        ) {
            repeat(passes) {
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
        }
    }
}

/**
 * Region-targeted backdrop sampler sharing [SamplerWorker] for floating surfaces
 * such as the omnibox suggestions card and the organic expanding chrome menu.
 */
class RegionBackdropSampler(
    private val isLiquidGlass: () -> Boolean = { false },
    private val onRegionSampled: (BackdropSample) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val workerHandler = SamplerWorker.handler
    private val stateLock = Any()

    private var isSampling = false
    private var destroyed = false
    private var generation = 0L

    private var lastSampleTime = 0L
    private var pendingResample = false
    private var pendingForce = false
    private var retryScheduled = false
    private var lastLiquidMode = false

    private var lastRootView: WeakReference<View>? = null
    private var cachedSurfaceView: WeakReference<SurfaceView>? = null
    private var hasLastBounds = false
    private var lastLeft = 0f
    private var lastTop = 0f
    private var lastRight = 0f
    private var lastBottom = 0f

    private val surfaceLoc = IntArray(2)
    private val reusableSrcRect = Rect()

    private val frostedWidth = 96
    private val frostedHeight = 48
    private val sampleBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val blurredBmp = Bitmap.createBitmap(frostedWidth, frostedHeight, Bitmap.Config.ARGB_8888)
    private val buf1 = IntArray(frostedWidth * frostedHeight)
    private val buf2 = IntArray(frostedWidth * frostedHeight)

    // Triple-buffered raw Liquid Glass bitmaps for race-free RenderThread playback.
    private var liquidBuffers: Array<Bitmap>? = null
    private var liquidImages: Array<ImageBitmap>? = null
    private var liquidWriteIndex = 0
    private var recycledOnDestroy = false

    private val retryRunnable = Runnable {
        val root: View?
        val useBounds: Boolean
        val l: Float
        val t: Float
        val r: Float
        val b: Float
        synchronized(stateLock) {
            retryScheduled = false
            if (destroyed) return@Runnable
            root = lastRootView?.get()
            useBounds = hasLastBounds
            l = lastLeft
            t = lastTop
            r = lastRight
            b = lastBottom
        }
        if (useBounds) {
            sample(root, RectF(l, t, r, b), force = false)
        }
    }

    private val pendingDispatchRunnable = Runnable {
        val root: View?
        val useBounds: Boolean
        val forceNext: Boolean
        val l: Float
        val t: Float
        val r: Float
        val b: Float
        synchronized(stateLock) {
            if (destroyed || !pendingResample) return@Runnable
            pendingResample = false
            forceNext = pendingForce
            pendingForce = false
            root = lastRootView?.get()
            useBounds = hasLastBounds
            l = lastLeft
            t = lastTop
            r = lastRight
            b = lastBottom
        }
        if (useBounds) {
            sample(root, RectF(l, t, r, b), force = forceNext)
        }
    }

    fun reset() {
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(pendingDispatchRunnable)
        synchronized(stateLock) {
            generation++
            pendingResample = false
            pendingForce = false
            retryScheduled = false
            hasLastBounds = false
            lastSampleTime = 0L
            cachedSurfaceView = null
            lastRootView = null
        }
    }

    fun destroy() {
        mainHandler.removeCallbacks(retryRunnable)
        mainHandler.removeCallbacks(pendingDispatchRunnable)
        val shouldRecycleNow: Boolean
        synchronized(stateLock) {
            destroyed = true
            generation++
            pendingResample = false
            pendingForce = false
            retryScheduled = false
            hasLastBounds = false
            cachedSurfaceView = null
            lastRootView = null
            liquidBuffers = null
            liquidImages = null
            shouldRecycleNow = !isSampling && !recycledOnDestroy
            if (shouldRecycleNow) recycledOnDestroy = true
        }
        if (shouldRecycleNow) {
            workerHandler.post {
                runCatching { if (!sampleBmp.isRecycled) sampleBmp.recycle() }
                runCatching { if (!blurredBmp.isRecycled) blurredBmp.recycle() }
            }
        }
    }

    /**
     * Pre-allocates the triple-buffered Liquid Glass region pool on [SamplerWorker] so the
     * first menu/suggestions open does not allocate ~1 MB of bitmaps on the main thread.
     */
    fun prewarm(targetW: Int = 240, targetH: Int = 360) {
        if (!isLiquidGlass()) return
        synchronized(stateLock) {
            if (destroyed || liquidBuffers != null) return
        }
        workerHandler.post {
            synchronized(stateLock) {
                if (destroyed || liquidBuffers != null) return@post
            }
            val newBuffers = Array(3) {
                Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            }
            val newImages = Array(3) { idx ->
                newBuffers[idx].asImageBitmap()
            }
            synchronized(stateLock) {
                if (!destroyed && liquidBuffers == null) {
                    liquidBuffers = newBuffers
                    liquidImages = newImages
                    liquidWriteIndex = 0
                }
            }
        }
    }

    fun sample(root: View?, boundsInWindow: RectF, force: Boolean = false) {
        if (root == null) return
        if (boundsInWindow.width() <= 0f || boundsInWindow.height() <= 0f) return

        val liquidMode = isLiquidGlass()
        val now = SystemClock.uptimeMillis()
        val reqGen: Long

        synchronized(stateLock) {
            if (destroyed) return
            if (lastRootView?.get() !== root) {
                lastRootView = WeakReference(root)
            }
            val boundsChanged = !hasLastBounds ||
                abs(lastLeft - boundsInWindow.left) > 2f ||
                abs(lastTop - boundsInWindow.top) > 2f ||
                abs(lastRight - boundsInWindow.right) > 2f ||
                abs(lastBottom - boundsInWindow.bottom) > 2f
            hasLastBounds = true
            lastLeft = boundsInWindow.left
            lastTop = boundsInWindow.top
            lastRight = boundsInWindow.right
            lastBottom = boundsInWindow.bottom

            val modeChanged = liquidMode != lastLiquidMode
            if (modeChanged) lastLiquidMode = liquidMode

            if (isSampling) {
                pendingResample = true
                if (force || modeChanged || boundsChanged) pendingForce = true
                return
            }

            val minIntervalMs = if (liquidMode) 8L else 28L
            val elapsed = now - lastSampleTime
            if (!force && !modeChanged && !boundsChanged && elapsed < minIntervalMs) {
                if (!retryScheduled) {
                    retryScheduled = true
                    mainHandler.postDelayed(retryRunnable, (minIntervalMs - elapsed).coerceAtLeast(1L))
                }
                return
            }

            reqGen = generation
            isSampling = true
            lastSampleTime = now
        }

        val cached = synchronized(stateLock) { cachedSurfaceView?.get() }
        val surfaceView = if (cached != null &&
            cached.isAttachedToWindow &&
            cached.visibility == View.VISIBLE &&
            cached.holder.surface?.isValid == true
        ) {
            cached
        } else {
            findVisibleSurfaceView(root)?.also { found ->
                synchronized(stateLock) { cachedSurfaceView = WeakReference(found) }
            }
        }
        val surface = surfaceView?.holder?.surface
        if (surfaceView == null || surface == null || !surface.isValid) {
            finishSampling(reqGen)
            return
        }

        val width = surfaceView.width
        val height = surfaceView.height
        if (width <= 0 || height <= 0) {
            finishSampling(reqGen)
            return
        }

        val density = surfaceView.resources.displayMetrics.density
        surfaceView.getLocationInWindow(surfaceLoc)
        val padPx = if (liquidMode) ChromeBackdropSampler.LIQUID_BACKDROP_PAD_DP * density else 0f

        val localLeft = (boundsInWindow.left - padPx - surfaceLoc[0]).toInt().coerceIn(0, width)
        val localTop = (boundsInWindow.top - padPx - surfaceLoc[1]).toInt().coerceIn(0, height)
        val localRight = (boundsInWindow.right + padPx - surfaceLoc[0]).toInt().coerceIn(0, width)
        val localBottom = (boundsInWindow.bottom + padPx - surfaceLoc[1]).toInt().coerceIn(0, height)
        if (localRight <= localLeft || localBottom <= localTop) {
            finishSampling(reqGen)
            return
        }

        reusableSrcRect.set(localLeft, localTop, localRight, localBottom)
        val srcRectInWindow = RectF(
            (localLeft + surfaceLoc[0]).toFloat(),
            (localTop + surfaceLoc[1]).toFloat(),
            (localRight + surfaceLoc[0]).toFloat(),
            (localBottom + surfaceLoc[1]).toFloat(),
        )

        val actualWriteIdx: Int
        val targetBmp: Bitmap
        val activeImages: Array<ImageBitmap>?
        val abortBeforeRequest: Boolean
        synchronized(stateLock) {
            if (destroyed || reqGen != generation) {
                abortBeforeRequest = true
                actualWriteIdx = 0
                targetBmp = sampleBmp
                activeImages = null
            } else if (liquidMode) {
                val targetW = 240
                val aspect = reusableSrcRect.height().toFloat() / reusableSrcRect.width().toFloat()
                val targetH = (targetW * aspect).toInt().coerceIn(48, 360)
                val existing = liquidBuffers
                if (existing == null || abs(existing[0].height - targetH) > 16) {
                    val newBuffers = Array(3) {
                        Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    }
                    val newImages = Array(3) { idx ->
                        newBuffers[idx].asImageBitmap()
                    }
                    liquidBuffers = newBuffers
                    liquidImages = newImages
                    actualWriteIdx = 0
                    liquidWriteIndex = 0
                    targetBmp = newBuffers[0]
                    activeImages = newImages
                } else {
                    actualWriteIdx = liquidWriteIndex
                    targetBmp = existing[actualWriteIdx]
                    activeImages = liquidImages
                }
                abortBeforeRequest = targetBmp.isRecycled
            } else {
                actualWriteIdx = 0
                targetBmp = sampleBmp
                activeImages = null
                abortBeforeRequest = targetBmp.isRecycled
            }
        }
        if (abortBeforeRequest) {
            if (finishSampling(reqGen)) {
                workerHandler.post {
                    runCatching { if (!sampleBmp.isRecycled) sampleBmp.recycle() }
                    runCatching { if (!blurredBmp.isRecycled) blurredBmp.recycle() }
                }
            }
            return
        }

        try {
            PixelCopy.request(
                surfaceView,
                reusableSrcRect,
                targetBmp,
                { result ->
                    var recycleNow = false
                    try {
                        val valid = synchronized(stateLock) { !destroyed && reqGen == generation }
                        if (valid && result == PixelCopy.SUCCESS && !targetBmp.isRecycled) {
                            if (liquidMode) {
                                val images = activeImages
                                if (images != null) {
                                    synchronized(stateLock) {
                                        liquidWriteIndex = (actualWriteIdx + 1) % images.size
                                    }
                                    val sample = BackdropSample(images[actualWriteIdx], srcRectInWindow)
                                    mainHandler.post {
                                        val deliver = synchronized(stateLock) { !destroyed && reqGen == generation }
                                        if (deliver) {
                                            onRegionSampled(sample)
                                        }
                                    }
                                }
                            } else {
                                if (!blurredBmp.isRecycled) {
                                    targetBmp.getPixels(buf1, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
                                    ChromeBackdropSampler.applyBoxBlur(
                                        buf1 = buf1,
                                        buf2 = buf2,
                                        w = frostedWidth,
                                        h = frostedHeight,
                                        rx = 7,
                                        ry = 5,
                                        passes = 3,
                                    )
                                    val stillValid = synchronized(stateLock) { !destroyed && reqGen == generation }
                                    if (stillValid) {
                                        blurredBmp.setPixels(buf1, 0, frostedWidth, 0, 0, frostedWidth, frostedHeight)
                                        val out = Bitmap.createBitmap(blurredBmp)
                                        val sample = BackdropSample(out.asImageBitmap(), srcRectInWindow)
                                        mainHandler.post {
                                            val deliver = synchronized(stateLock) { !destroyed && reqGen == generation }
                                            if (deliver) {
                                                onRegionSampled(sample)
                                            } else {
                                                out.recycle()
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (valid && result != PixelCopy.SUCCESS) {
                            val nowMs = SystemClock.uptimeMillis()
                            if (nowMs - lastCopyErrorLogMs > 500L) {
                                lastCopyErrorLogMs = nowMs
                                Log.w(TAG, "PixelCopy non-success=$result src=$reusableSrcRect win=${surfaceView.width}x${surfaceView.height}")
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Region backdrop sample failed", e)
                    } finally {
                        recycleNow = finishSampling(reqGen)
                    }
                    if (recycleNow) {
                        runCatching { if (!sampleBmp.isRecycled) sampleBmp.recycle() }
                        runCatching { if (!blurredBmp.isRecycled) blurredBmp.recycle() }
                    }
                },
                workerHandler,
            )
        } catch (e: Exception) {
            finishSampling(reqGen)
            Log.w(TAG, "Region PixelCopy request failed", e)
        }
    }

    private var lastCopyErrorLogMs = 0L

    private fun finishSampling(reqGen: Long): Boolean {
        val dispatchPending: Boolean
        val recycleNow: Boolean
        synchronized(stateLock) {
            isSampling = false
            recycleNow = destroyed && !recycledOnDestroy
            if (recycleNow) {
                recycledOnDestroy = true
                liquidBuffers = null
                liquidImages = null
            }
            dispatchPending = !destroyed && pendingResample
        }
        if (dispatchPending) {
            mainHandler.post(pendingDispatchRunnable)
        }
        return recycleNow
    }

    companion object {
        private const val TAG = "RegionBackdropSampler"
    }
}
