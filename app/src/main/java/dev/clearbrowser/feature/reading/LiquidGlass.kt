package dev.clearbrowser.feature.reading

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.clearbrowser.core.engine.ChromeBackdropSampler
import kotlin.math.roundToInt

/**
 * Apple iOS 26 Liquid Glass optical renderer.
 *
 * Uses an AGSL [RuntimeShader] on Android 13+ (API 33+) to render:
 * - Rounded-capsule Signed Distance Field (SDF) bevel geometry
 * - Snell's-law convex lens edge refraction pulling live backdrop pixels around the rim
 * - Per-channel RGB chromatic dispersion at the curved glass bevel
 * - Crisp 9-tap optical diffusion (transparent crystal interior, never milky)
 * - Apple vibrancy boost + adaptive luminance veil for icon/text legibility
 * - Dual-angle directional Fresnel specular rim lighting (upper-left primary glint +
 *   opposing lower-right caustic reflection) + soft top meniscus sheen
 *
 * Falls back cleanly to a multi-layer Compose Canvas approximation on API 26-32.
 */
internal object LiquidGlassRenderer {

    private val dummyBitmap: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(0x00000000) }
    }

    private val dummyShader: BitmapShader by lazy {
        BitmapShader(dummyBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    /**
     * AGSL fragment shader modeling a thick, convex optical glass capsule/squircle.
     */
    private const val LIQUID_GLASS_AGSL = """
        uniform shader uBackdrop;
        uniform float2 uResolution;
        uniform float uCornerRadius;
        uniform float uDensity;
        uniform float uIsDark;
        uniform float uHasBackdrop;
        uniform float uPressGlow;

        float sdRoundedBox(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + float2(r);
            return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
        }

        float3 sampleDiffused(float2 coord, float radius) {
            // 13-tap dual-ring Gaussian kernel (center + 4 inner @ 0.48r + 8 outer @ 1.0r)
            // Eliminates sparse-ring ghosting on sharp webpage text and vertical photo edges.
            float3 sum = uBackdrop.eval(coord).rgb * 0.16;

            float rIn = radius * 0.48;
            float2 i1 = float2(rIn, 0.0);
            float2 i2 = float2(0.0, rIn);
            sum += uBackdrop.eval(coord + i1).rgb * 0.11;
            sum += uBackdrop.eval(coord - i1).rgb * 0.11;
            sum += uBackdrop.eval(coord + i2).rgb * 0.11;
            sum += uBackdrop.eval(coord - i2).rgb * 0.11;

            float2 o1 = float2(radius, 0.0);
            float2 o2 = float2(0.0, radius);
            float2 o3 = float2(radius * 0.7071, radius * 0.7071);
            float2 o4 = float2(radius * 0.7071, -radius * 0.7071);
            sum += uBackdrop.eval(coord + o1).rgb * 0.05;
            sum += uBackdrop.eval(coord - o1).rgb * 0.05;
            sum += uBackdrop.eval(coord + o2).rgb * 0.05;
            sum += uBackdrop.eval(coord - o2).rgb * 0.05;
            sum += uBackdrop.eval(coord + o3).rgb * 0.05;
            sum += uBackdrop.eval(coord - o3).rgb * 0.05;
            sum += uBackdrop.eval(coord + o4).rgb * 0.05;
            sum += uBackdrop.eval(coord - o4).rgb * 0.05;
            return sum;
        }

        half4 main(float2 fragCoord) {
            float2 halfSize = uResolution * 0.5;
            float2 p = fragCoord - halfSize;
            float r = min(uCornerRadius, min(halfSize.x, halfSize.y));

            float d = sdRoundedBox(p, halfSize, r);
            float distIn = max(-d, 0.0);

            // Smooth analytical outward normal via central differences
            float eps = max(0.75 * uDensity, 1.0);
            float gx = sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r);
            float gy = sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r);
            float gLen = max(length(float2(gx, gy)), 0.0001);
            float2 grad = float2(gx, gy) / gLen;

            // Physical glass bevel profile (flat optical center + steep curved outer meniscus)
            float bevelWidth = min(14.5 * uDensity, min(halfSize.x, halfSize.y) * 0.78);
            float t = clamp(distIn / max(bevelWidth, 1.0), 0.0, 1.0);
            float bevel = pow(1.0 - t, 2.5);

            float3 glassRgb;
            float outAlpha = 1.0;

            if (uHasBackdrop > 0.5) {
                // Snell's-law inward lens refraction concentrated on the curved outer meniscus
                // + gentle center lens lift so interior lines stay aligned with the page outside.
                float refractStrength = 16.5 * uDensity;
                float2 normP = p / max(halfSize, float2(1.0));
                float2 domeOffset = -normP * (0.45 * uDensity);
                float2 baseOffset = -grad * (bevel * refractStrength) + domeOffset;

                // Subtle prismatic RGB chromatic dispersion strictly on the steep curved rim
                float disp = bevel * bevel * 2.1 * uDensity;
                // Silky optical diffusion in center, jewel-sharp focus along the curved rim
                float blurRadius = mix(2.25 * uDensity, 0.75 * uDensity, bevel);

                float2 uvR = fragCoord + baseOffset - grad * disp;
                float2 uvG = fragCoord + baseOffset;
                float2 uvB = fragCoord + baseOffset + grad * disp;

                float rChan = sampleDiffused(uvR, blurRadius).r;
                float gChan = sampleDiffused(uvG, blurRadius).g;
                float bChan = sampleDiffused(uvB, blurRadius).b;
                float3 refracted = float3(rChan, gChan, bChan);

                // Apple Vibrancy: boost color saturation so refracted content stays luminous
                float luma = dot(refracted, float3(0.2126, 0.7152, 0.0722));
                float satBoost = mix(1.28, 1.38, uIsDark);
                float3 vibrant = clamp(mix(float3(luma), refracted, satBoost), 0.0, 1.0);

                // Internal caustic luminance bounce along the curved rim
                float causticBoost = bevel * (0.10 + 0.08 * (1.0 - uIsDark));
                vibrant = clamp(vibrant + vibrant * causticBoost, 0.0, 1.0);

                // Adaptive crystal veil: protects icon/text legibility across both dark & bright pages
                // while keeping vibrant colors glowing right through the lens.
                float vertGrad = clamp((p.y + halfSize.y) / max(uResolution.y, 1.0), 0.0, 1.0);
                if (uIsDark > 0.5) {
                    // Rich obsidian smoked crystal (never muddy light-gray over white pages)
                    float3 darkTint = mix(float3(0.075, 0.078, 0.095), float3(0.035, 0.038, 0.050), vertGrad);
                    float veilAlpha = mix(0.32, 0.64, luma);
                    glassRgb = mix(vibrant, darkTint, veilAlpha);
                } else {
                    // Luminous airy crystal (protective white veil over dark photos, ultra-clear over bright)
                    float3 lightTint = mix(float3(0.988, 0.992, 1.0), float3(0.935, 0.945, 0.972), vertGrad);
                    float veilAlpha = mix(0.46, 0.18, luma);
                    glassRgb = mix(vibrant, lightTint, veilAlpha);
                }
            } else {
                // Start page / no-backdrop crystal glass surface
                float vertGrad = clamp((p.y + halfSize.y) / max(uResolution.y, 1.0), 0.0, 1.0);
                if (uIsDark > 0.5) {
                    glassRgb = mix(float3(0.14, 0.145, 0.175), float3(0.08, 0.085, 0.105), vertGrad);
                    outAlpha = 0.76;
                } else {
                    glassRgb = mix(float3(0.985, 0.99, 1.0), float3(0.92, 0.93, 0.96), vertGrad);
                    outAlpha = 0.78;
                }
            }

            // Soft top meniscus sheen (glossy glass dome reflection across upper edge)
            float topMask = smoothstep(0.20, -1.0, p.y / max(halfSize.y, 1.0));
            float topBand = 1.0 - smoothstep(0.0, 13.0 * uDensity, distIn);
            float topSheen = topMask * topBand * mix(0.14, 0.075, uIsDark);
            glassRgb += float3(topSheen);

            // Subtle inner bottom depth shadow for carved 3D glass thickness
            float bottomMask = smoothstep(-0.05, 1.0, p.y / max(halfSize.y, 1.0));
            float innerDepth = bottomMask * smoothstep(4.2 * uDensity, 1.1 * uDensity, distIn) * (1.0 - smoothstep(1.1 * uDensity, 0.0, distIn));
            glassRgb -= float3(innerDepth * mix(0.045, 0.08, uIsDark));

            // Razor-sharp dual-angle directional Fresnel specular rim highlight (signature Apple Liquid Glass)
            float rimWidth = 1.25 * uDensity;
            float rimLine = smoothstep(rimWidth, 0.22 * uDensity, distIn);

            float2 lightDir = normalize(float2(-0.52, -0.854));
            float primaryGlint = pow(max(dot(grad, lightDir), 0.0), 1.85);
            float oppositeBounce = pow(max(dot(grad, -lightDir), 0.0), 2.35) * 0.62;
            float baseFresnel = mix(0.28, 0.16, uIsDark);

            float specularStrength = rimLine * (baseFresnel + primaryGlint * mix(0.92, 0.88, uIsDark) + oppositeBounce * mix(0.66, 0.54, uIsDark));
            glassRgb = mix(glassRgb, float3(1.0), clamp(specularStrength, 0.0, 0.94));

            // Razor-thin outer hairline in light mode so white glass stays crisp over #FFFFFF pages
            if (uIsDark < 0.5) {
                float outerHairline = smoothstep(0.85 * uDensity, 0.0, distIn) * 0.095;
                glassRgb = mix(glassRgb, float3(0.0), outerHairline);
            }

            // Subtle interactive illumination boost on press/drag
            glassRgb += float3(uPressGlow * mix(0.09, 0.13, uIsDark));

            // Smooth anti-aliased capsule silhouette
            float edgeAa = 1.0 - smoothstep(-0.6, 0.6, d);
            float finalAlpha = clamp(outAlpha + specularStrength * 0.28, 0.0, 1.0) * edgeAa;
            return half4(clamp(glassRgb, 0.0, 1.0) * finalAlpha, finalAlpha);
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    class ShaderState {
        val shader = RuntimeShader(LIQUID_GLASS_AGSL)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = this@ShaderState.shader
        }
        val matrix = Matrix()
        var cachedBitmap: Bitmap? = null
        var cachedBitmapShader: BitmapShader? = null

        fun bitmapShaderFor(bitmap: Bitmap?): BitmapShader {
            if (bitmap == null || bitmap.isRecycled) {
                cachedBitmap = null
                cachedBitmapShader = null
                return dummyShader
            }
            if (cachedBitmap === bitmap && cachedBitmapShader != null) {
                return cachedBitmapShader!!
            }
            val bs = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            cachedBitmap = bitmap
            cachedBitmapShader = bs
            return bs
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
 * Draws Apple's Liquid Glass optical lens surface behind a composable, reading [backdropState]
 * strictly in the draw phase so live 60fps backdrop updates trigger zero recompositions.
 */
internal fun Modifier.drawLiquidGlassSurface(
    shaderState: Any?,
    backdropState: State<ImageBitmap?>,
    isDark: Boolean,
    cornerRadius: Dp?,
    expandedWidthPx: Float,
    blurOffsetX: Float,
    hideOffsetYPx: Float,
    pressGlow: Float = 0f,
): Modifier = this.drawBehind {
    if (size.width <= 0f || size.height <= 0f) return@drawBehind
    val radiusPx = cornerRadius?.toPx() ?: (minOf(size.width, size.height) * 0.5f)
    val backdropImg = backdropState.value

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderState is LiquidGlassRenderer.ShaderState) {
        drawLiquidGlassAgsl(
            state = shaderState,
            backdrop = backdropImg,
            isDark = isDark,
            radiusPx = radiusPx,
            expandedWidthPx = expandedWidthPx,
            blurOffsetX = blurOffsetX,
            hideOffsetYPx = hideOffsetYPx,
            pressGlow = pressGlow,
        )
    } else {
        drawLiquidGlassFallback(
            backdrop = backdropImg,
            isDark = isDark,
            radiusPx = radiusPx,
            expandedWidthPx = expandedWidthPx,
            blurOffsetX = blurOffsetX,
            hideOffsetYPx = hideOffsetYPx,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawLiquidGlassAgsl(
    state: LiquidGlassRenderer.ShaderState,
    backdrop: ImageBitmap?,
    isDark: Boolean,
    radiusPx: Float,
    expandedWidthPx: Float,
    blurOffsetX: Float,
    hideOffsetYPx: Float,
    pressGlow: Float,
) {
    val androidBmp = backdrop?.asAndroidBitmap()?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
    val bs = state.bitmapShaderFor(androidBmp)
    if (androidBmp != null && expandedWidthPx > 0f) {
        val padPx = ChromeBackdropSampler.LIQUID_BACKDROP_PAD_DP * density
        val paddedW = expandedWidthPx + padPx * 2f
        val paddedH = size.height + padPx * 2f
        state.matrix.reset()
        state.matrix.setScale(paddedW / androidBmp.width.toFloat(), paddedH / androidBmp.height.toFloat())
        state.matrix.postTranslate(blurOffsetX - padPx, -hideOffsetYPx - padPx)
        bs.setLocalMatrix(state.matrix)
    }

    val runtimeShader = state.shader
    runtimeShader.setInputShader("uBackdrop", bs)
    runtimeShader.setFloatUniform("uResolution", size.width, size.height)
    runtimeShader.setFloatUniform("uCornerRadius", radiusPx)
    runtimeShader.setFloatUniform("uDensity", density)
    runtimeShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
    runtimeShader.setFloatUniform("uHasBackdrop", if (androidBmp != null) 1f else 0f)
    runtimeShader.setFloatUniform("uPressGlow", pressGlow.coerceIn(0f, 1f))

    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.drawRoundRect(
            0f,
            0f,
            size.width,
            size.height,
            radiusPx,
            radiusPx,
            state.paint,
        )
    }
}

private fun DrawScope.drawLiquidGlassFallback(
    backdrop: ImageBitmap?,
    isDark: Boolean,
    radiusPx: Float,
    expandedWidthPx: Float,
    blurOffsetX: Float,
    hideOffsetYPx: Float,
) {
    val cr = CornerRadius(radiusPx, radiusPx)
    if (backdrop != null && expandedWidthPx > 0f) {
        val padPx = ChromeBackdropSampler.LIQUID_BACKDROP_PAD_DP * density
        drawImage(
            image = backdrop,
            dstOffset = IntOffset((blurOffsetX - padPx).roundToInt(), (-hideOffsetYPx - padPx).roundToInt()),
            dstSize = IntSize((expandedWidthPx + padPx * 2f).roundToInt(), (size.height + padPx * 2f).roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }
    val fillBrush = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0x661C1C22),
                Color(0x52121216),
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0x78FFFFFF),
                Color(0x52F0F2F8),
            ),
        )
    }
    drawRoundRect(brush = fillBrush, cornerRadius = cr)

    // Directional dual-angle Fresnel specular border approximation
    val rimBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.58f),
                Color.White.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.34f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.96f),
                Color.Black.copy(alpha = 0.12f),
                Color.White.copy(alpha = 0.72f),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    }
    drawRoundRect(
        brush = rimBrush,
        cornerRadius = cr,
        style = Stroke(width = 1.25.dp.toPx()),
    )
}

/**
 * Shared Liquid Glass directional specular border + translucent crystal background
 * for floating surfaces without a live pixel backdrop (SuggestionsCard, Popups, Onboarding preview).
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
