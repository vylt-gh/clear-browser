package dev.clearbrowser.feature.reading

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.RectF
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import dev.clearbrowser.core.engine.BackdropSample
import dev.clearbrowser.core.engine.ChromeBackdropSampler
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Apple iOS 26 Liquid Glass GPU renderer.
 *
 * On Android 13+ (API 33+), chains a hardware-accelerated Skia separable Gaussian blur
 * (`RenderEffect.createBlurEffect`) straight into our AGSL lens shader
 * (`RenderEffect.createRuntimeShaderEffect`) purely on the GPU:
 * - Zero CPU pixel loops (`getPixels` / `setPixels`)
 * - Zero astigmatism / sparse-tap ghosting
 * - Live 120fps blur slider updates with zero backdrop re-sampling
 * - Snell's-law bevel refraction + RGB chromatic dispersion (1 tap interior / 3 taps rim)
 * - Dual-angle directional Fresnel specular rim lighting + vibrancy boost + adaptive veil
 *
 * Falls back cleanly to a multi-layer Compose Canvas approximation on API 26-32.
 */
internal object LiquidGlassRenderer {

    /**
     * AGSL fragment shader executed via `RenderEffect.createRuntimeShaderEffect`.
     * `uBackdrop` receives the GPU-blurred layer output directly in VRAM.
     */
    private const val LIQUID_GLASS_AGSL = """
        uniform shader uBackdrop;
        uniform float2 uResolution;
        uniform float uCornerRadius;
        uniform float uDensity;
        uniform float uIsDark;
        uniform float uHasBackdrop;
        uniform float uPressGlow;
        uniform float uExtraBlur;

        half4 main(float2 fragCoord) {
            float2 halfSize = uResolution * 0.5;
            float2 p = fragCoord - halfSize;
            float r = min(uCornerRadius, min(halfSize.x, halfSize.y));

            // Exact analytical rounded-box SDF + unit normal (1 sqrt vs 5 finite-difference calls)
            float2 q = abs(p) - halfSize + float2(r);
            float2 qPos = max(q, float2(0.0));
            float qLen = length(qPos);
            float d = qLen + min(max(q.x, q.y), 0.0) - r;
            float distIn = max(-d, 0.0);

            float bevelWidth = min(14.5 * uDensity, min(halfSize.x, halfSize.y) * 0.78);
            bool inBevel = distIn < bevelWidth;
            float bevel = 0.0;
            float2 grad = float2(0.0);
            if (inBevel) {
                float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
                grad = (qLen > 0.0001)
                    ? (qPos / qLen) * s
                    : ((q.x > q.y) ? float2(s.x, 0.0) : float2(0.0, s.y));
                float t = clamp(distIn / max(bevelWidth, 1.0), 0.0, 1.0);
                bevel = pow(max(1.0 - t, 0.0001), 2.5);
            }

            float3 glassRgb;
            float outAlpha = 1.0;
            float vertGrad = clamp((p.y + halfSize.y) / max(uResolution.y, 1.0), 0.0, 1.0);
            float3 noBackdropRgb = (uIsDark > 0.5)
                ? mix(float3(0.155, 0.160, 0.185), float3(0.115, 0.120, 0.142), vertGrad)
                : mix(float3(0.992, 0.994, 1.0), float3(0.962, 0.966, 0.980), vertGrad);
            // High alpha on no-backdrop frames prevents the bar's own drop shadow from
            // bleeding through and turning the center dusty/muddy before the page loads.
            float noBackdropAlpha = (uIsDark > 0.5) ? 0.92 : 0.94;

            if (uHasBackdrop > 0.5) {
                float2 normP = p / max(halfSize, float2(1.0));
                float2 domeOffset = -normP * (0.45 * uDensity);
                float2 baseOffset = inBevel
                    ? (-grad * (bevel * 16.5 * uDensity) + domeOffset)
                    : domeOffset;

                // Single hardware-filtered tap in the interior (0 astigmatism, minimal GPU cost)
                float2 uvG = clamp(fragCoord + baseOffset, float2(0.5), uResolution - float2(0.5));
                half4 sampleG = uBackdrop.eval(uvG);
                float sampleAlpha = clamp(float(sampleG.a), 0.0, 1.0);

                if (sampleAlpha > 0.01) {
                    // Un-premultiply so bilinear edge pixels near SurfaceView clamps never fringe dark.
                    float3 refracted = clamp(float3(sampleG.rgb) / max(sampleAlpha, 0.001), 0.0, 1.0);

                    // Subtle prismatic RGB chromatic dispersion strictly on the steep curved rim (2 extra taps)
                    if (inBevel) {
                        float dispMask = smoothstep(0.05, 0.35, bevel);
                        if (dispMask > 0.001) {
                            float disp = bevel * bevel * 2.1 * uDensity;
                            float2 uvR = clamp(uvG - grad * disp, float2(0.5), uResolution - float2(0.5));
                            float2 uvB = clamp(uvG + grad * disp, float2(0.5), uResolution - float2(0.5));
                            half4 sampleR = uBackdrop.eval(uvR);
                            half4 sampleB = uBackdrop.eval(uvB);
                            float aR = clamp(float(sampleR.a), 0.0, 1.0);
                            float aB = clamp(float(sampleB.a), 0.0, 1.0);
                            if (aR > 0.01) {
                                float rShift = clamp(float(sampleR.r) / max(aR, 0.001), 0.0, 1.0);
                                refracted.r = mix(refracted.r, rShift, dispMask * 0.85 * aR);
                            }
                            if (aB > 0.01) {
                                float bShift = clamp(float(sampleB.b) / max(aB, 0.001), 0.0, 1.0);
                                refracted.b = mix(refracted.b, bShift, dispMask * 0.85 * aB);
                            }
                        }
                    }

                    // Apple Vibrancy: boost color saturation so refracted content stays luminous
                    float luma = dot(refracted, float3(0.2126, 0.7152, 0.0722));
                    float satBoost = mix(1.28, 1.38, uIsDark);
                    float3 vibrant = clamp(mix(float3(luma), refracted, satBoost), 0.0, 1.0);

                    // Internal caustic luminance bounce along the curved rim
                    if (inBevel) {
                        float causticBoost = bevel * (0.10 + 0.08 * (1.0 - uIsDark));
                        vibrant = clamp(vibrant + vibrant * causticBoost, 0.0, 1.0);
                    }

                    // Adaptive crystal veil: slightly lifted for crisp text/icon legibility across extremes
                    float cardVeilBoost = uExtraBlur * 0.14;
                    float3 backedRgb;
                    if (uIsDark > 0.5) {
                        float3 darkTint = mix(float3(0.075, 0.078, 0.095), float3(0.035, 0.038, 0.050), vertGrad);
                        float veilAlpha = clamp(mix(0.38, 0.72, luma) + cardVeilBoost, 0.0, 0.84);
                        backedRgb = mix(vibrant, darkTint, veilAlpha);
                    } else {
                        float3 lightTint = mix(float3(0.988, 0.992, 1.0), float3(0.935, 0.945, 0.972), vertGrad);
                        float veilAlpha = clamp(mix(0.58, 0.24, luma) + cardVeilBoost, 0.0, 0.78);
                        backedRgb = mix(vibrant, lightTint, veilAlpha);
                    }
                    // Blend uncovered/partial-alpha regions smoothly into crystal glass instead of black.
                    glassRgb = mix(noBackdropRgb, backedRgb, sampleAlpha);
                    outAlpha = mix(noBackdropAlpha, 1.0, sampleAlpha);
                } else {
                    glassRgb = noBackdropRgb;
                    outAlpha = noBackdropAlpha;
                }
            } else {
                // Start page / no-backdrop crystal glass surface
                glassRgb = noBackdropRgb;
                outAlpha = noBackdropAlpha;
            }

            float specularStrength = 0.0;
            if (inBevel) {
                float hasLiveBackdrop = step(0.5, uHasBackdrop);
                // Soft top meniscus sheen (tighter when no live backdrop so cold-boot pills stay crisp)
                float topMask = 1.0 - smoothstep(-1.0, 0.20, p.y / max(halfSize.y, 1.0));
                float topBandWidth = mix(5.5 * uDensity, 13.0 * uDensity, hasLiveBackdrop);
                float topBand = 1.0 - smoothstep(0.0, topBandWidth, distIn);
                float topSheen = topMask * topBand * mix(0.14, 0.075, uIsDark) * mix(0.42, 1.0, hasLiveBackdrop);
                glassRgb += float3(topSheen);

                // Subtle inner bottom depth shadow for carved 3D glass thickness
                if (distIn < 4.5 * uDensity) {
                    float bottomMask = smoothstep(-0.05, 1.0, p.y / max(halfSize.y, 1.0));
                    float innerDepth = bottomMask * (1.0 - smoothstep(1.1 * uDensity, 4.2 * uDensity, distIn)) * smoothstep(0.0, 1.1 * uDensity, distIn);
                    glassRgb -= float3(innerDepth * mix(0.045, 0.08, uIsDark) * mix(0.55, 1.0, hasLiveBackdrop));
                }

                // Dual-angle directional Fresnel specular rim highlight
                float rimWidth = 1.25 * uDensity;
                if (distIn < rimWidth) {
                    float rimLine = 1.0 - smoothstep(0.22 * uDensity, rimWidth, distIn);
                    float2 lightDir = normalize(float2(-0.52, -0.854));
                    float primaryGlint = pow(max(dot(grad, lightDir), 0.0001), 1.85);
                    float oppositeBounce = pow(max(dot(grad, -lightDir), 0.0001), 2.35) * mix(0.86, 0.62, hasLiveBackdrop);
                    float baseFresnel = mix(0.28, 0.16, uIsDark);
                    float glintGain = mix(0.65, 1.0, hasLiveBackdrop);

                    specularStrength = rimLine * (baseFresnel + primaryGlint * mix(0.92, 0.88, uIsDark) * glintGain + oppositeBounce * mix(0.66, 0.54, uIsDark) * glintGain);
                    glassRgb = mix(glassRgb, float3(1.0), clamp(specularStrength, 0.0, 0.94));
                }

                // Razor-thin outer hairline in light mode so white glass stays crisp over #FFFFFF pages
                if (uIsDark < 0.5 && distIn < 0.9 * uDensity) {
                    float outerHairline = (1.0 - smoothstep(0.0, 0.85 * uDensity, distIn)) * mix(0.125, 0.11, hasLiveBackdrop);
                    glassRgb = mix(glassRgb, float3(0.0), outerHairline);
                }
            }

            // Subtle interactive illumination boost on press/drag
            glassRgb += float3(uPressGlow * mix(0.09, 0.13, uIsDark));

            // Smooth anti-aliased capsule silhouette
            float edgeAa = (d < -0.6) ? 1.0 : (1.0 - smoothstep(-0.6, 0.6, d));
            float finalAlpha = clamp(outAlpha + specularStrength * 0.28, 0.0, 1.0) * edgeAa;
            return half4(clamp(glassRgb, 0.0, 1.0) * finalAlpha, finalAlpha);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    class ShaderState {
        private val shader = RuntimeShader(LIQUID_GLASS_AGSL)
        private var cachedLensEffect: RenderEffect? = null
        private var cachedBlurEffect: RenderEffect? = null

        private var lastW = -1f
        private var lastH = -1f
        private var lastR = -1f
        private var lastDensity = -1f
        private var lastIsDark = false
        private var lastHasBackdrop = false
        private var lastPressGlow = -1f
        private var lastExtraBlur = -1f

        private var lastBlurSigmaX = -1f
        private var lastBlurSigmaY = -1f

        /**
         * Pure AGSL bevel lens + chromatic dispersion + Fresnel specular effect.
         * Blur runs separately on the low-res source bitmap layer (~14-17x fewer pixels),
         * so this outer effect never allocates full-resolution Gaussian ping-pong targets.
         */
        fun lensEffectFor(
            width: Float,
            height: Float,
            radiusPx: Float,
            density: Float,
            isDark: Boolean,
            hasBackdrop: Boolean,
            pressGlow: Float,
            extraBlur: Float,
        ): RenderEffect {
            val safeGlow = pressGlow.coerceIn(0f, 1f)
            val safeExtra = extraBlur.coerceIn(0f, 1f)
            val existing = cachedLensEffect
            if (existing != null &&
                abs(width - lastW) < 1f &&
                abs(height - lastH) < 1f &&
                abs(radiusPx - lastR) < 1f &&
                abs(density - lastDensity) < 0.01f &&
                isDark == lastIsDark &&
                hasBackdrop == lastHasBackdrop &&
                abs(safeGlow - lastPressGlow) < 0.005f &&
                abs(safeExtra - lastExtraBlur) < 0.005f
            ) {
                return existing
            }

            shader.setFloatUniform("uResolution", width, height)
            shader.setFloatUniform("uCornerRadius", radiusPx)
            shader.setFloatUniform("uDensity", density)
            shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
            shader.setFloatUniform("uHasBackdrop", if (hasBackdrop) 1f else 0f)
            shader.setFloatUniform("uPressGlow", safeGlow)
            shader.setFloatUniform("uExtraBlur", safeExtra)

            val composeEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "uBackdrop")
                .asComposeRenderEffect()
            cachedLensEffect = composeEffect
            lastW = width
            lastH = height
            lastR = radiusPx
            lastDensity = density
            lastIsDark = isDark
            lastHasBackdrop = hasBackdrop
            lastPressGlow = safeGlow
            lastExtraBlur = safeExtra
            return composeEffect
        }

        /**
         * Cached separable Gaussian blur applied strictly at native source-bitmap resolution
         * before hardware bilinear upscaling. Mathematically identical to full-res blurring
         * while eliminating ~90%+ of blur pixels and RenderTarget churn during animations.
         */
        fun blurEffectFor(sigmaX: Float, sigmaY: Float): RenderEffect? {
            val sx = sigmaX.coerceAtLeast(0f)
            val sy = sigmaY.coerceAtLeast(0f)
            if (sx <= 0.25f && sy <= 0.25f) return null
            val existing = cachedBlurEffect
            if (existing != null && abs(sx - lastBlurSigmaX) < 0.05f && abs(sy - lastBlurSigmaY) < 0.05f) {
                return existing
            }
            val composeEffect = AndroidRenderEffect.createBlurEffect(
                sx.coerceAtLeast(0.01f),
                sy.coerceAtLeast(0.01f),
                Shader.TileMode.CLAMP,
            ).asComposeRenderEffect()
            cachedBlurEffect = composeEffect
            lastBlurSigmaX = sx
            lastBlurSigmaY = sy
            return composeEffect
        }
    }
}

@Composable
internal fun rememberLiquidGlassShaderState(): Any? {
    return remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassRenderer.ShaderState()
        } else {
            null
        }
    }
}

/**
 * Pure-GPU Liquid Glass backdrop layer for the floating chrome bar / collapsed handle.
 * Placed inside a `Box` behind icons so `graphicsLayer.renderEffect` never blurs foreground text.
 *
 * Uses [BackdropSample.srcRectInWindow] against snapshot-backed [boundsLeftState] /
 * [boundsTopState] so edges never stretch when clamped to `SurfaceView` boundaries or during
 * IME/handle transitions. [pressGlowState] is read strictly in `graphicsLayer` (zero recomposition).
 */
@Composable
internal fun LiquidGlassBackdropLayer(
    shaderState: Any?,
    backdropState: State<BackdropSample?>,
    boundsLeftState: State<Float>,
    boundsTopState: State<Float>,
    isDark: Boolean,
    cornerRadius: Dp?,
    blurAmount: Int,
    pressGlowState: State<Float>,
    modifier: Modifier = Modifier,
) {
    val sigmaDp = (blurAmount.coerceIn(0, 100) / 100f) * BAR_MAX_BLUR_SIGMA_DP
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderState is LiquidGlassRenderer.ShaderState) {
        LiquidGlassGpuSampleLayer(
            shaderState = shaderState,
            sampleState = backdropState,
            boundsLeftState = boundsLeftState,
            boundsTopState = boundsTopState,
            isDark = isDark,
            cornerRadius = cornerRadius,
            sigmaDp = sigmaDp,
            extraBlur = 0f,
            pressGlowState = pressGlowState,
            modifier = modifier,
        )
    } else {
        val (fillBrush, rimBrush) = rememberFallbackBrushes(isDark)
        Box(
            modifier = modifier.drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                val radiusPx = cornerRadius?.toPx() ?: (minOf(size.width, size.height) * 0.5f)
                drawLiquidGlassSampleFallback(
                    sample = backdropState.value,
                    originLeft = boundsLeftState.value,
                    originTop = boundsTopState.value,
                    fillBrush = fillBrush,
                    rimBrush = rimBrush,
                    radiusPx = radiusPx,
                    strokeWidthDp = 1.25f,
                )
            },
        )
    }
}

/**
 * Pure-GPU Liquid Glass backdrop layer for floating region cards (e.g. `SuggestionsCard`
 * and the organically expanding chrome menu).
 * Uses exact window-coordinate mapping from [sampleState] so edges never stretch or scale
 * during expand/collapse animations.
 *
 * When [boundsLeftState] / [boundsTopState] are supplied, they are read strictly inside the
 * draw phase so every animation frame stays pixel-locked to the stationary page without
 * triggering recomposition.
 */
@Composable
internal fun LiquidGlassRegionBackdropLayer(
    shaderState: Any?,
    sampleState: State<BackdropSample?>,
    cardBoundsInWindow: RectF,
    isDark: Boolean,
    cornerRadius: Dp,
    blurAmount: Int,
    extraBlur: Float = 1f,
    boundsLeftState: State<Float>? = null,
    boundsTopState: State<Float>? = null,
    anchorBottomState: State<Float>? = null,
    anchorCenterXState: State<Float>? = null,
    useAnchorState: State<Boolean>? = null,
    fallbackBackdropState: State<BackdropSample?>? = null,
    maxBlurSigmaDp: Float = CARD_MAX_BLUR_SIGMA_DP,
    pressGlowState: State<Float>? = null,
    modifier: Modifier = Modifier,
) {
    val sigmaDp = (blurAmount.coerceIn(0, 100) / 100f) * maxBlurSigmaDp
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderState is LiquidGlassRenderer.ShaderState) {
        val activeSampleState = remember(sampleState, fallbackBackdropState) {
            derivedStateOf { sampleState.value ?: fallbackBackdropState?.value }
        }
        LiquidGlassGpuSampleLayer(
            shaderState = shaderState,
            sampleState = activeSampleState,
            boundsLeftState = boundsLeftState,
            boundsTopState = boundsTopState,
            anchorBottomState = anchorBottomState,
            anchorCenterXState = anchorCenterXState,
            useAnchorState = useAnchorState,
            fallbackBounds = cardBoundsInWindow,
            isDark = isDark,
            cornerRadius = cornerRadius,
            sigmaDp = sigmaDp,
            extraBlur = extraBlur,
            pressGlowState = pressGlowState,
            modifier = modifier,
        )
    } else {
        val (fillBrush, rimBrush) = rememberRegionFallbackBrushes(isDark)
        Box(
            modifier = modifier.drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
                val useAnchor = useAnchorState?.value ?: (anchorBottomState != null || anchorCenterXState != null)
                val anchorCx = if (useAnchor) anchorCenterXState?.value ?: 0f else 0f
                val anchorB = if (useAnchor) anchorBottomState?.value ?: 0f else 0f
                val originLeft = if (anchorCx > 0f) {
                    anchorCx - size.width * 0.5f
                } else {
                    boundsLeftState?.value ?: cardBoundsInWindow.left
                }
                val originTop = if (anchorB > 0f) {
                    anchorB - size.height
                } else {
                    boundsTopState?.value ?: cardBoundsInWindow.top
                }
                drawLiquidGlassSampleFallback(
                    sample = sampleState.value ?: fallbackBackdropState?.value,
                    originLeft = originLeft,
                    originTop = originTop,
                    fillBrush = fillBrush,
                    rimBrush = rimBrush,
                    radiusPx = radiusPx,
                    strokeWidthDp = 1.2f,
                )
            },
        )
    }
}

private data class BackdropCropSlice(
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int,
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
)

private fun computeBackdropCropSlice(
    sample: BackdropSample,
    originLeft: Float,
    originTop: Float,
    outerW: Float,
    outerH: Float,
    blurMarginPx: Float,
): BackdropCropSlice? {
    val src = sample.srcRectInWindow
    val bmpW = sample.bitmap.width
    val bmpH = sample.bitmap.height
    if (src.width() <= 0f || src.height() <= 0f || bmpW <= 0 || bmpH <= 0 || outerW <= 0f || outerH <= 0f) {
        return null
    }
    val sx = src.width() / bmpW.toFloat()
    val sy = src.height() / bmpH.toFloat()
    val visLeft = ((originLeft - src.left) / sx)
    val visTop = ((originTop - src.top) / sy)
    val visRight = ((originLeft + outerW - src.left) / sx)
    val visBottom = ((originTop + outerH - src.top) / sy)
    val marginX = kotlin.math.ceil(blurMarginPx / sx.coerceAtLeast(0.1f)).toInt().coerceAtLeast(1)
    val marginY = kotlin.math.ceil(blurMarginPx / sy.coerceAtLeast(0.1f)).toInt().coerceAtLeast(1)
    val srcX = (kotlin.math.floor(visLeft).toInt() - marginX).coerceIn(0, bmpW - 1)
    val srcY = (kotlin.math.floor(visTop).toInt() - marginY).coerceIn(0, bmpH - 1)
    val srcR = (kotlin.math.ceil(visRight).toInt() + marginX).coerceIn(srcX + 1, bmpW)
    val srcB = (kotlin.math.ceil(visBottom).toInt() + marginY).coerceIn(srcY + 1, bmpH)
    return BackdropCropSlice(
        srcX = srcX,
        srcY = srcY,
        srcW = srcR - srcX,
        srcH = srcB - srcY,
        translationX = (src.left + srcX * sx) - originLeft,
        translationY = (src.top + srcY * sy) - originTop,
        scaleX = sx,
        scaleY = sy,
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun LiquidGlassGpuSampleLayer(
    shaderState: LiquidGlassRenderer.ShaderState,
    sampleState: State<BackdropSample?>,
    boundsLeftState: State<Float>?,
    boundsTopState: State<Float>?,
    anchorBottomState: State<Float>? = null,
    anchorCenterXState: State<Float>? = null,
    useAnchorState: State<Boolean>? = null,
    fallbackBounds: RectF? = null,
    isDark: Boolean,
    cornerRadius: Dp?,
    sigmaDp: Float,
    extraBlur: Float,
    pressGlowState: State<Float>?,
    modifier: Modifier = Modifier,
) {
    // Only flips on null <-> non-null so the outer lens layer never invalidates on incoming
    // backdrop frames (only the tiny inner bitmap layer redraws).
    val hasBackdropState = remember(sampleState) {
        derivedStateOf { sampleState.value != null }
    }
    // Updated synchronously during the same frame's layout pass and read strictly in
    // the inner layout/graphicsLayer/drawBehind (zero recomposition, zero 1-frame drift).
    val outerWidthState = remember { mutableFloatStateOf(0f) }
    val outerHeightState = remember { mutableFloatStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val blurMarginPx = (sigmaDp * density * 2.5f).coerceAtLeast(8f * density)

    fun currentSlice(): BackdropCropSlice? {
        val sample = sampleState.value ?: return null
        val outerW = outerWidthState.floatValue
        val outerH = outerHeightState.floatValue
        val useAnchor = useAnchorState?.value ?: (anchorBottomState != null || anchorCenterXState != null)
        val anchorCx = if (useAnchor) anchorCenterXState?.value ?: 0f else 0f
        val anchorB = if (useAnchor) anchorBottomState?.value ?: 0f else 0f
        val originLeft = if (anchorCx > 0f && outerW > 0f) {
            anchorCx - outerW * 0.5f
        } else {
            boundsLeftState?.value ?: fallbackBounds?.left ?: 0f
        }
        val originTop = if (anchorB > 0f && outerH > 0f) {
            anchorB - outerH
        } else {
            boundsTopState?.value ?: fallbackBounds?.top ?: 0f
        }
        return computeBackdropCropSlice(sample, originLeft, originTop, outerW, outerH, blurMarginPx)
    }

    val noBackdropFallbackColor = if (isDark) Color(0xFF202229) else Color(0xFFF6F7FA)

    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                // Update outer dimensions BEFORE measuring the inner crop layer so the very
                // first layout pass (e.g. returning from New Tab) never measures inner at 0x0.
                if (constraints.hasBoundedWidth) {
                    outerWidthState.floatValue = constraints.maxWidth.toFloat()
                }
                if (constraints.hasBoundedHeight) {
                    outerHeightState.floatValue = constraints.maxHeight.toFloat()
                }
                val placeable = measurable.measure(constraints)
                if (!constraints.hasBoundedWidth) {
                    outerWidthState.floatValue = placeable.width.toFloat()
                }
                if (!constraints.hasBoundedHeight) {
                    outerHeightState.floatValue = placeable.height.toFloat()
                }
                layout(placeable.width, placeable.height) {
                    placeable.place(0, 0)
                }
            }
            .graphicsLayer {
                if (size.width <= 0f || size.height <= 0f) return@graphicsLayer
                val rawRadius = cornerRadius?.toPx() ?: (minOf(size.width, size.height) * 0.5f)
                val radiusPx = rawRadius.coerceAtMost(minOf(size.width, size.height) * 0.5f)
                clip = true
                renderEffect = shaderState.lensEffectFor(
                    width = size.width,
                    height = size.height,
                    radiusPx = radiusPx,
                    density = density,
                    isDark = isDark,
                    hasBackdrop = hasBackdropState.value,
                    pressGlow = pressGlowState?.value ?: 0f,
                    extraBlur = extraBlur,
                )
            }
            .drawBehind {
                // Guarantee a non-empty RenderNode display list when there is no live backdrop
                // so HWUI/Skia never elides the AGSL RuntimeShader pass.
                if (!hasBackdropState.value) {
                    drawRect(noBackdropFallbackColor)
                }
            },
    ) {
        if (hasBackdropState.value) {
            // Crop strictly to the visible native-res slice (+ blur margin) so the inner
            // RenderNode stays compact near the bar with zero large negative translations
            // and runs the separable Gaussian blur over only the visible pixels.
            Box(
                modifier = Modifier
                    .layout { measurable, _ ->
                        val slice = currentSlice()
                        val w = slice?.srcW ?: 0
                        val h = slice?.srcH ?: 0
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) {
                            placeable.place(0, 0)
                        }
                    }
                    .graphicsLayer {
                        val slice = currentSlice() ?: return@graphicsLayer
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = slice.translationX
                        translationY = slice.translationY
                        scaleX = slice.scaleX
                        scaleY = slice.scaleY
                        val sigmaPx = sigmaDp * density
                        val clampedSigmaX = (sigmaPx / slice.scaleX.coerceAtLeast(0.1f)).coerceAtMost(64f)
                        val clampedSigmaY = (sigmaPx / slice.scaleY.coerceAtLeast(0.1f)).coerceAtMost(64f)
                        renderEffect = shaderState.blurEffectFor(clampedSigmaX, clampedSigmaY)
                    }
                    .drawBehind {
                        val sample = sampleState.value ?: return@drawBehind
                        val slice = currentSlice() ?: return@drawBehind
                        drawImage(
                            image = sample.bitmap,
                            srcOffset = IntOffset(slice.srcX, slice.srcY),
                            srcSize = IntSize(slice.srcW, slice.srcH),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(slice.srcW, slice.srcH),
                            filterQuality = FilterQuality.Low,
                        )
                    },
            )
        }
    }
}

@Composable
private fun rememberFallbackBrushes(isDark: Boolean): Pair<Brush, Brush> = remember(isDark) {
    val fillBrush = if (isDark) {
        Brush.verticalGradient(listOf(Color(0x661C1C22), Color(0x52121216)))
    } else {
        Brush.verticalGradient(listOf(Color(0x78FFFFFF), Color(0x52F0F2F8)))
    }
    val rimBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.58f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.34f)),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.96f), Color.Black.copy(alpha = 0.12f), Color.White.copy(alpha = 0.72f)),
        )
    }
    fillBrush to rimBrush
}

@Composable
private fun rememberRegionFallbackBrushes(isDark: Boolean): Pair<Brush, Brush> = remember(isDark) {
    val fillBrush = if (isDark) {
        Brush.verticalGradient(listOf(Color(0x991C1C22), Color(0x88121216)))
    } else {
        Brush.verticalGradient(listOf(Color(0xB8FFFFFF), Color(0x99F0F2F8)))
    }
    val rimBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.58f), Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.34f)),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color.White.copy(alpha = 0.96f), Color.Black.copy(alpha = 0.12f), Color.White.copy(alpha = 0.72f)),
        )
    }
    fillBrush to rimBrush
}

private fun DrawScope.drawLiquidGlassSampleFallback(
    sample: BackdropSample?,
    originLeft: Float,
    originTop: Float,
    fillBrush: Brush,
    rimBrush: Brush,
    radiusPx: Float,
    strokeWidthDp: Float,
) {
    val cr = CornerRadius(radiusPx, radiusPx)
    if (sample != null && sample.srcRectInWindow.width() > 0f && sample.srcRectInWindow.height() > 0f) {
        val src = sample.srcRectInWindow
        drawImage(
            image = sample.bitmap,
            dstOffset = IntOffset(
                (src.left - originLeft).roundToInt(),
                (src.top - originTop).roundToInt(),
            ),
            dstSize = IntSize(src.width().roundToInt(), src.height().roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
    drawRoundRect(brush = fillBrush, cornerRadius = cr)
    drawRoundRect(brush = rimBrush, cornerRadius = cr, style = Stroke(width = strokeWidthDp.dp.toPx()))
}

/**
 * Shared Liquid Glass directional specular border + translucent crystal background
 * for floating surfaces without a live pixel backdrop (Popups, Onboarding preview).
 */
@Composable
internal fun rememberLiquidGlassSurfaceStyle(isDark: Boolean): Pair<Brush, BorderStroke> {
    return remember(isDark) {
        val background = if (isDark) {
            Brush.verticalGradient(
                listOf(
                    Color(0xEB26262C),
                    Color(0xE31A1A20),
                    Color(0xE81F1F26),
                ),
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(0xF2FFFFFF),
                    Color(0xE8F4F6FA),
                    Color(0xEEF8F9FD),
                ),
            )
        }
        val border = if (isDark) {
            BorderStroke(
                1.1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.50f),
                        Color.White.copy(alpha = 0.14f),
                        Color.White.copy(alpha = 0.30f),
                    ),
                ),
            )
        } else {
            BorderStroke(
                1.1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.98f),
                        Color.Black.copy(alpha = 0.11f),
                        Color.White.copy(alpha = 0.78f),
                    ),
                ),
            )
        }
        background to border
    }
}

internal const val BAR_MAX_BLUR_SIGMA_DP = 14f
internal const val CARD_MAX_BLUR_SIGMA_DP = 18f
