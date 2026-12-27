package com.oam.zenithmovies.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.opengl.GLES20
import android.os.Build
import android.view.TextureView
import android.view.View
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Effect
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.oam.zenithmovies.core.haptics.ZenithHaptics
import com.oam.zenithmovies.ui.common.LiquidGlassCardItem
import com.oam.zenithmovies.ui.common.LiquidGlassIconButton
import com.oam.zenithmovies.ui.common.LiquidGlassModalOverlay
import com.oam.zenithmovies.ui.common.LiquidGlassPillButton
import com.oam.zenithmovies.ui.screens.player.playerOptionDialogCardModifier
import com.oam.zenithmovies.ui.theme.ZenithTheme
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VideoSharpenLevel(
    val id: String,
    val label: String,
    val casSharpness: Float
) {
    SUBTLE("subtle", "Subtle", 0.32f),
    BALANCED("balanced", "Balanced", 0.56f),
    CRISP("crisp", "Crisp", 0.82f);

    companion object {
        fun fromId(id: String?): VideoSharpenLevel =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BALANCED
    }
}

enum class CinemaAmbilightLevel(
    val id: String,
    val label: String,
    val backdropAlpha: Float,
    val edgeBloomAlpha: Float,
    val saturationBoost: Float
) {
    SOFT("soft", "Soft", 0.42f, 0.08f, 1.15f),
    CINEMA("cinema", "Cinema", 0.68f, 0.14f, 1.32f),
    VIVID("vivid", "Vivid", 0.88f, 0.20f, 1.48f);

    companion object {
        fun fromId(id: String?): CinemaAmbilightLevel =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CINEMA
    }
}

data class AmbilightEdgeColors(
    val topArgb: Int = 0xFF000000.toInt(),
    val bottomArgb: Int = 0xFF000000.toInt(),
    val leftArgb: Int = 0xFF000000.toInt(),
    val rightArgb: Int = 0xFF000000.toInt()
) {
    val isDark: Boolean
        get() = topArgb == 0xFF000000.toInt() &&
            bottomArgb == 0xFF000000.toInt() &&
            leftArgb == 0xFF000000.toInt() &&
            rightArgb == 0xFF000000.toInt()
}

/**
 * Pure GPU Shader Math & Real-Time Frame-Border Color Sampling utilities.
 * Contains both AMD FidelityFX CAS-inspired GLSL (OpenGL ES 2.0) and AGSL (Android 13+ RuntimeShader)
 * fragment shaders, plus letterbox-aware border color extraction.
 */
object VideoShaderMath {

    /**
     * Android 13+ (API 33+) AGSL RuntimeShader implementing AMD CAS-style contrast-adaptive sharpening
     * directly on TextureView without restarting ExoPlayer.
     */
    const val CAS_AGSL_SHADER: String = """
        uniform shader uInput;
        uniform float uSharpness;
        uniform float uStepPx;

        half luma(half3 c) {
            return dot(c, half3(0.299, 0.587, 0.114));
        }

        half4 main(float2 fragCoord) {
            half4 center = uInput.eval(fragCoord);
            half3 c = center.rgb;
            half3 n = uInput.eval(fragCoord + float2(0.0, -uStepPx)).rgb;
            half3 s = uInput.eval(fragCoord + float2(0.0, uStepPx)).rgb;
            half3 e = uInput.eval(fragCoord + float2(uStepPx, 0.0)).rgb;
            half3 w = uInput.eval(fragCoord + float2(-uStepPx, 0.0)).rgb;

            half lc = luma(c);
            half ln = luma(n);
            half ls = luma(s);
            half le = luma(e);
            half lw = luma(w);

            half minL = min(lc, min(min(ln, ls), min(le, lw)));
            half maxL = max(lc, max(max(ln, ls), max(le, lw)));

            // CAS adaptive amplitude attenuates flat blocks & avoids halo clipping on bright/dark extremes
            half amp = clamp(min(minL, 1.0 - maxL) / max(maxL, 0.001), 0.0, 1.0);
            amp = sqrt(amp);
            half peak = mix(-0.125, -0.20, clamp(uSharpness, 0.0, 1.0));
            half weight = amp * peak;

            half3 avgNeighbors = n + s + e + w;
            half rcpWeight = 1.0 / (1.0 + 4.0 * weight);
            half3 sharpened = clamp((c + weight * avgNeighbors) * rcpWeight, 0.0, 1.0);
            half3 outRgb = mix(c, sharpened, clamp(uSharpness, 0.0, 1.0));
            return half4(outRgb, center.a);
        }
    """

    /**
     * OpenGL ES 2.0 vertex shader compatible with Media3 GlProgram.
     */
    const val CAS_GL_VERTEX_SHADER: String = """
        attribute vec4 aFramePosition;
        varying vec2 vTexSamplingCoord;
        void main() {
            gl_Position = aFramePosition;
            vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
        }
    """

    /**
     * OpenGL ES 2.0 fragment shader implementing AMD CAS contrast-adaptive sharpening
     * for devices on API 24-32 via Media3 Effect pipeline.
     */
    const val CAS_GL_FRAGMENT_SHADER: String = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform vec2 uTexelSize;
        uniform float uSharpness;
        varying vec2 vTexSamplingCoord;

        float luma(vec3 c) {
            return dot(c, vec3(0.299, 0.587, 0.114));
        }

        void main() {
            vec4 center = texture2D(uTexSampler, vTexSamplingCoord);
            vec3 c = center.rgb;
            vec3 n = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, -uTexelSize.y)).rgb;
            vec3 s = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, uTexelSize.y)).rgb;
            vec3 e = texture2D(uTexSampler, vTexSamplingCoord + vec2(uTexelSize.x, 0.0)).rgb;
            vec3 w = texture2D(uTexSampler, vTexSamplingCoord + vec2(-uTexelSize.x, 0.0)).rgb;

            float lc = luma(c);
            float ln = luma(n);
            float ls = luma(s);
            float le = luma(e);
            float lw = luma(w);

            float minL = min(lc, min(min(ln, ls), min(le, lw)));
            float maxL = max(lc, max(max(ln, ls), max(le, lw)));

            float amp = clamp(min(minL, 1.0 - maxL) / max(maxL, 0.001), 0.0, 1.0);
            amp = sqrt(amp);
            float peak = mix(-0.125, -0.20, clamp(uSharpness, 0.0, 1.0));
            float weight = amp * peak;

            vec3 avgNeighbors = n + s + e + w;
            float rcpWeight = 1.0 / (1.0 + 4.0 * weight);
            vec3 sharpened = clamp((c + weight * avgNeighbors) * rcpWeight, 0.0, 1.0);
            vec3 outRgb = mix(c, sharpened, clamp(uSharpness, 0.0, 1.0));
            gl_FragColor = vec4(outRgb, center.a);
        }
    """

    /**
     * Extracts smoothed Top, Bottom, Left, and Right active border colors from a downsampled ARGB pixel grid,
     * automatically skipping hardcoded cinema letterbox/pillarbox black bars.
     */
    fun extractAmbilightEdges(
        pixels: IntArray,
        width: Int,
        height: Int,
        saturationBoost: Float = 1.32f
    ): AmbilightEdgeColors {
        if (width < 4 || height < 4 || pixels.size < width * height) {
            return AmbilightEdgeColors()
        }

        fun pixelLuma(argb: Int): Int {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return ((r * 77 + g * 150 + b * 29) ushr 8)
        }

        // Detect top & bottom black letterbox bars (scan up to 30% inward)
        val maxRowScan = (height * 0.30f).roundToInt().coerceIn(0, height / 3)
        var topRow = 0
        while (topRow < maxRowScan) {
            var rowPeak = 0
            val offset = topRow * width
            for (x in 1 until width - 1) {
                val luma = pixelLuma(pixels[offset + x])
                if (luma > rowPeak) rowPeak = luma
            }
            if (rowPeak >= 16) break
            topRow++
        }

        var bottomRow = height - 1
        while (bottomRow > height - 1 - maxRowScan) {
            var rowPeak = 0
            val offset = bottomRow * width
            for (x in 1 until width - 1) {
                val luma = pixelLuma(pixels[offset + x])
                if (luma > rowPeak) rowPeak = luma
            }
            if (rowPeak >= 16) break
            bottomRow--
        }

        if (bottomRow <= topRow) {
            topRow = 0
            bottomRow = height - 1
        }

        // Detect left & right black pillarbox bars (scan up to 22% inward)
        val maxColScan = (width * 0.22f).roundToInt().coerceIn(0, width / 3)
        var leftCol = 0
        while (leftCol < maxColScan) {
            var colPeak = 0
            for (y in topRow..bottomRow) {
                val luma = pixelLuma(pixels[y * width + leftCol])
                if (luma > colPeak) colPeak = luma
            }
            if (colPeak >= 16) break
            leftCol++
        }

        var rightCol = width - 1
        while (rightCol > width - 1 - maxColScan) {
            var colPeak = 0
            for (y in topRow..bottomRow) {
                val luma = pixelLuma(pixels[y * width + rightCol])
                if (luma > colPeak) colPeak = luma
            }
            if (colPeak >= 16) break
            rightCol--
        }

        if (rightCol <= leftCol) {
            leftCol = 0
            rightCol = width - 1
        }

        fun averageBand(yStart: Int, yEnd: Int, xStart: Int, xEnd: Int): Int {
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var weightSum = 0L
            val ys = yStart.coerceIn(0, height - 1)
            val ye = yEnd.coerceIn(ys, height - 1)
            val xs = xStart.coerceIn(0, width - 1)
            val xe = xEnd.coerceIn(xs, width - 1)

            for (y in ys..ye) {
                val rowOff = y * width
                for (x in xs..xe) {
                    val c = pixels[rowOff + x]
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    val luma = (r * 77 + g * 150 + b * 29) ushr 8
                    val chroma = max(r, max(g, b)) - min(r, min(g, b))
                    // Prefer colorful/lit border pixels over near-black background pixels
                    val w = if (luma < 10) 1L else (2L + (chroma / 24).toLong())
                    rSum += r * w
                    gSum += g * w
                    bSum += b * w
                    weightSum += w
                }
            }
            if (weightSum <= 0L) return 0xFF000000.toInt()
            val avgR = (rSum / weightSum).toInt().coerceIn(0, 255)
            val avgG = (gSum / weightSum).toInt().coerceIn(0, 255)
            val avgB = (bSum / weightSum).toInt().coerceIn(0, 255)
            return boostCinemaGlowColor(avgR, avgG, avgB, saturationBoost)
        }

        val bandRows = max(1, (bottomRow - topRow + 1) / 4)
        val bandCols = max(1, (rightCol - leftCol + 1) / 4)

        val topArgb = averageBand(topRow, topRow + bandRows - 1, leftCol, rightCol)
        val bottomArgb = averageBand(bottomRow - bandRows + 1, bottomRow, leftCol, rightCol)
        val leftArgb = averageBand(topRow, bottomRow, leftCol, leftCol + bandCols - 1)
        val rightArgb = averageBand(topRow, bottomRow, rightCol - bandCols + 1, rightCol)

        return AmbilightEdgeColors(
            topArgb = topArgb,
            bottomArgb = bottomArgb,
            leftArgb = leftArgb,
            rightArgb = rightArgb
        )
    }

    internal fun boostCinemaGlowColor(
        r: Int,
        g: Int,
        b: Int,
        saturationBoost: Float
    ): Int {
        val avg = (r + g + b) / 3f
        val peak = max(r, max(g, b))
        // Keep genuine near-black night/fade-to-black scenes dark so Ambilight never looks washed out
        if (peak < 14) return 0xFF000000.toInt()

        val boostedR = (avg + (r - avg) * saturationBoost).roundToInt().coerceIn(0, 255)
        val boostedG = (avg + (g - avg) * saturationBoost).roundToInt().coerceIn(0, 255)
        val boostedB = (avg + (b - avg) * saturationBoost).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (boostedR shl 16) or (boostedG shl 8) or boostedB
    }

    fun smoothAmbilightEdges(
        previous: AmbilightEdgeColors,
        target: AmbilightEdgeColors,
        alpha: Float = 0.24f
    ): AmbilightEdgeColors {
        val f = alpha.coerceIn(0.05f, 1.0f)
        fun lerpArgb(a: Int, b: Int): Int {
            val ar = (a ushr 16) and 0xFF
            val ag = (a ushr 8) and 0xFF
            val ab = a and 0xFF
            val br = (b ushr 16) and 0xFF
            val bg = (b ushr 8) and 0xFF
            val bb = b and 0xFF
            val rr = (ar + (br - ar) * f).roundToInt().coerceIn(0, 255)
            val rg = (ag + (bg - ag) * f).roundToInt().coerceIn(0, 255)
            val rb = (ab + (bb - ab) * f).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (rr shl 16) or (rg shl 8) or rb
        }
        return AmbilightEdgeColors(
            topArgb = lerpArgb(previous.topArgb, target.topArgb),
            bottomArgb = lerpArgb(previous.bottomArgb, target.bottomArgb),
            leftArgb = lerpArgb(previous.leftArgb, target.leftArgb),
            rightArgb = lerpArgb(previous.rightArgb, target.rightArgb)
        )
    }
}

/**
 * Media3 GlEffect implementing AMD CAS-style contrast-adaptive sharpening in OpenGL ES 2.0
 * for Android 7-12 (API 24-32). Devices on Android 13+ (API 33+) apply the AGSL RuntimeShader
 * directly on the TextureView for zero-rebuffer instant toggling.
 */
@OptIn(UnstableApi::class)
class CasSharpenGlEffect(
    private val sharpness: Float = VideoSharpenLevel.BALANCED.casSharpness
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = sharpness <= 0.01f

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CasSharpenGlShaderProgram(useHdr, sharpness)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CasSharpenGlEffect) return false
        return kotlin.math.abs(other.sharpness - sharpness) < 0.005f
    }

    override fun hashCode(): Int = sharpness.hashCode()
}

@OptIn(UnstableApi::class)
private class CasSharpenGlShaderProgram(
    useHdr: Boolean,
    private val sharpness: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var texWidth: Int = 1
    private var texHeight: Int = 1

    private fun ensureProgram(): GlProgram {
        glProgram?.let { return it }
        val program = GlProgram(
            VideoShaderMath.CAS_GL_VERTEX_SHADER,
            VideoShaderMath.CAS_GL_FRAGMENT_SHADER
        )
        program.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        glProgram = program
        return program
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texWidth = inputWidth.coerceAtLeast(1)
        texHeight = inputHeight.coerceAtLeast(1)
        ensureProgram()
        return Size(texWidth, texHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = ensureProgram()
        program.use()
        program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        program.setFloatsUniform("uTexelSize", floatArrayOf(1f / texWidth.toFloat(), 1f / texHeight.toFloat()))
        program.setFloatUniform("uSharpness", sharpness.coerceIn(0f, 1f))
        program.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        glProgram?.delete()
        glProgram = null
    }
}

/**
 * Applies or clears the Android 13+ AGSL GPU sharpening RuntimeShader directly on TextureView,
 * and returns a Media3 GlEffect list for devices running API 24-32.
 */
object VideoShaderEnhancer {

    const val SAMPLE_GRID_WIDTH = 24
    const val SAMPLE_GRID_HEIGHT = 14

    fun supportsInstantSurfaceShader(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun buildMedia3Effects(
        sharpenEnabled: Boolean,
        sharpenLevel: VideoSharpenLevel
    ): List<Effect> {
        if (!sharpenEnabled || supportsInstantSurfaceShader()) return emptyList()
        return listOf(CasSharpenGlEffect(sharpenLevel.casSharpness))
    }

    fun applySurfaceSharpenEffect(
        videoSurfaceView: View?,
        enabled: Boolean,
        level: VideoSharpenLevel
    ) {
        if (videoSurfaceView == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            applyRuntimeShaderApi33(videoSurfaceView, enabled, level)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyRuntimeShaderApi33(
        view: View,
        enabled: Boolean,
        level: VideoSharpenLevel
    ) {
        val tagKey = 0x5A454E53 // "ZENS" unique view tag key for active sharpen state
        val wasApplied = view.getTag(tagKey) == true
        if (!enabled) {
            if (wasApplied) {
                view.setRenderEffect(null)
                view.setTag(tagKey, false)
            }
            return
        }
        runCatching {
            val shader = RuntimeShader(VideoShaderMath.CAS_AGSL_SHADER).apply {
                setFloatUniform("uSharpness", level.casSharpness)
                setFloatUniform("uStepPx", 1.25f)
            }
            view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "uInput"))
            view.setTag(tagKey, true)
        }.onFailure {
            if (wasApplied) {
                view.setRenderEffect(null)
                view.setTag(tagKey, false)
            }
        }
    }

    fun sampleTextureViewEdges(
        textureView: TextureView?,
        reusableBitmap: Bitmap,
        pixelBuffer: IntArray,
        previousEdges: AmbilightEdgeColors,
        level: CinemaAmbilightLevel
    ): AmbilightEdgeColors? {
        val tv = textureView ?: return null
        if (!tv.isAvailable || tv.width <= 0 || tv.height <= 0) return null
        return runCatching {
            val captured = tv.getBitmap(reusableBitmap)
            captured.getPixels(
                pixelBuffer,
                0,
                SAMPLE_GRID_WIDTH,
                0,
                0,
                SAMPLE_GRID_WIDTH,
                SAMPLE_GRID_HEIGHT
            )
            val raw = VideoShaderMath.extractAmbilightEdges(
                pixels = pixelBuffer,
                width = SAMPLE_GRID_WIDTH,
                height = SAMPLE_GRID_HEIGHT,
                saturationBoost = level.saturationBoost
            )
            VideoShaderMath.smoothAmbilightEdges(previousEdges, raw, alpha = 0.25f)
        }.getOrNull()
    }
}

/**
 * Real-time GPU Ambilight Backdrop rendered cleanly behind the PlayerView letterbox bars.
 */
@Composable
fun CinemaAmbilightGlowBackdrop(
    enabled: Boolean,
    edgeColorsState: State<AmbilightEdgeColors>,
    level: CinemaAmbilightLevel,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val edgeColors = edgeColorsState.value
    val topAnimated by animateColorAsState(
        targetValue = Color(edgeColors.topArgb),
        animationSpec = tween(durationMillis = 320),
        label = "ambilightTop"
    )
    val bottomAnimated by animateColorAsState(
        targetValue = Color(edgeColors.bottomArgb),
        animationSpec = tween(durationMillis = 320),
        label = "ambilightBottom"
    )
    val leftAnimated by animateColorAsState(
        targetValue = Color(edgeColors.leftArgb),
        animationSpec = tween(durationMillis = 320),
        label = "ambilightLeft"
    )
    val rightAnimated by animateColorAsState(
        targetValue = Color(edgeColors.rightArgb),
        animationSpec = tween(durationMillis = 320),
        label = "ambilightRight"
    )

    val glowAlpha = level.backdropAlpha
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Top letterbox ambient wash
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to topAnimated.copy(alpha = glowAlpha),
                0.38f to topAnimated.copy(alpha = glowAlpha * 0.28f),
                0.65f to Color.Transparent
            )
        )
        // Bottom letterbox ambient wash
        drawRect(
            brush = Brush.verticalGradient(
                0.35f to Color.Transparent,
                0.62f to bottomAnimated.copy(alpha = glowAlpha * 0.28f),
                1.0f to bottomAnimated.copy(alpha = glowAlpha)
            )
        )
        // Left & right pillarbox ambient washes
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to leftAnimated.copy(alpha = glowAlpha * 0.85f),
                0.32f to leftAnimated.copy(alpha = glowAlpha * 0.22f),
                0.68f to rightAnimated.copy(alpha = glowAlpha * 0.22f),
                1.0f to rightAnimated.copy(alpha = glowAlpha * 0.85f)
            )
        )
        // Soft center radial bloom blending top/bottom edges
        val centerMix = lerp(topAnimated, bottomAnimated, 0.5f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    centerMix.copy(alpha = glowAlpha * 0.16f),
                    Color.Transparent
                ),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = max(w, h) * 0.65f
            ),
            radius = max(w, h) * 0.65f,
            center = Offset(w * 0.5f, h * 0.5f)
        )
    }
}

/**
 * Subtle peripheral border halo above full-screen 16:9 video so Ambilight glow feels active
 * even when there are no top/bottom letterbox bars, without dulling center contrast.
 */
@Composable
fun CinemaAmbilightEdgeBloomOverlay(
    enabled: Boolean,
    edgeColorsState: State<AmbilightEdgeColors>,
    level: CinemaAmbilightLevel,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val edgeColors = edgeColorsState.value
    if (edgeColors.isDark) return
    val topAnimated by animateColorAsState(Color(edgeColors.topArgb), tween(320), label = "bloomTop")
    val bottomAnimated by animateColorAsState(Color(edgeColors.bottomArgb), tween(320), label = "bloomBot")
    val leftAnimated by animateColorAsState(Color(edgeColors.leftArgb), tween(320), label = "bloomLeft")
    val rightAnimated by animateColorAsState(Color(edgeColors.rightArgb), tween(320), label = "bloomRight")
    val bloomAlpha = level.edgeBloomAlpha

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                0.0f to topAnimated.copy(alpha = bloomAlpha),
                0.08f to Color.Transparent,
                0.92f to Color.Transparent,
                1.0f to bottomAnimated.copy(alpha = bloomAlpha)
            )
        )
        drawRect(
            brush = Brush.horizontalGradient(
                0.0f to leftAnimated.copy(alpha = bloomAlpha * 0.8f),
                0.07f to Color.Transparent,
                0.93f to Color.Transparent,
                1.0f to rightAnimated.copy(alpha = bloomAlpha * 0.8f)
            )
        )
    }
}

/**
 * Liquid Glass modal dialog inside PlayerActivity allowing instant activation & tuning of
 * Real-Time GPU Video Sharpening (AMD CAS) and Cinema Ambilight Glow.
 */
@Composable
fun VideoAiEnhancementsDialog(
    sharpenEnabled: Boolean,
    sharpenLevel: VideoSharpenLevel,
    ambilightEnabled: Boolean,
    ambilightLevel: CinemaAmbilightLevel,
    performanceModeEnabled: Boolean,
    backdrop: LayerBackdrop? = null,
    onToggleSharpen: (Boolean) -> Unit,
    onSelectSharpenLevel: (VideoSharpenLevel) -> Unit,
    onToggleAmbilight: (Boolean) -> Unit,
    onSelectAmbilightLevel: (CinemaAmbilightLevel) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val zenithColors = ZenithTheme.colors
    val isDark = zenithColors.isDark
    val modalTextPrimary = if (isDark) Color.White else zenithColors.textPrimary
    val modalTextSecondary = if (isDark) Color(0xFFA8A8BE) else zenithColors.textSecondary
    val accent = zenithColors.accent

    LiquidGlassModalOverlay(
        backdrop = backdrop,
        onDismiss = onDismiss,
        cardModifier = playerOptionDialogCardModifier()
    ) { innerBackdrop ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "AI Video Studio",
                        color = modalTextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                LiquidGlassIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "Close",
                    backdrop = innerBackdrop,
                    onClick = {
                        ZenithHaptics.click(context, isPlayer = true)
                        onDismiss()
                    },
                    size = 34.dp,
                    iconSize = 18.dp,
                    tint = modalTextPrimary,
                    surfaceTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.56f) else zenithColors.glassSurfaceTint,
                    fallbackTint = if (isDark) Color(0xFF1C1E2B).copy(alpha = 0.88f) else zenithColors.glassFallbackTint,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }

            if (performanceModeEnabled) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFFB74D).copy(alpha = if (isDark) 0.14f else 0.18f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Performance Mode is ON — GPU shaders work on demand, though extra battery may be used.",
                        color = if (isDark) Color(0xFFFFD180) else Color(0xFFB45309),
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // Card 1: Real-Time GPU Video Sharpening (AMD CAS)
            LiquidGlassCardItem(
                backdrop = innerBackdrop,
                shape = RoundedCornerShape(16.dp),
                isSelected = sharpenEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = accent.copy(alpha = 0.18f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.HighQuality,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "GPU Video Sharpening (CAS)",
                                    color = modalTextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Contrast-adaptive shader crisps 480p/720p details in real time",
                                    color = modalTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = sharpenEnabled,
                            onCheckedChange = {
                                ZenithHaptics.tick(context)
                                onToggleSharpen(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = accent
                            )
                        )
                    }

                    if (sharpenEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VideoSharpenLevel.entries.forEach { preset ->
                                val selected = preset == sharpenLevel
                                LiquidGlassPillButton(
                                    backdrop = innerBackdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        onSelectSharpenLevel(preset)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    isPrimaryGlass = selected,
                                    surfaceTint = when {
                                        selected && isDark -> accent.copy(alpha = 0.42f)
                                        selected -> accent
                                        isDark -> Color(0xFF1F2232).copy(alpha = 0.45f)
                                        else -> zenithColors.chipUnselected
                                    },
                                    fallbackTint = when {
                                        selected && isDark -> accent.copy(alpha = 0.72f)
                                        selected -> accent
                                        isDark -> Color(0xFF1F2232).copy(alpha = 0.85f)
                                        else -> zenithColors.surfaceVariant
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = preset.label,
                                        color = if (selected) Color.White else if (isDark) Color(0xFFC2C2D6) else modalTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: Cinema Ambilight Glow
            LiquidGlassCardItem(
                backdrop = innerBackdrop,
                shape = RoundedCornerShape(16.dp),
                isSelected = ambilightEnabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = accent.copy(alpha = 0.18f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.LightMode,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Cinema Ambilight Glow",
                                    color = modalTextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Samples live frame edges behind widescreen letterbox bars",
                                    color = modalTextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        Switch(
                            checked = ambilightEnabled,
                            onCheckedChange = {
                                ZenithHaptics.tick(context)
                                onToggleAmbilight(it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = accent
                            )
                        )
                    }

                    if (ambilightEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CinemaAmbilightLevel.entries.forEach { preset ->
                                val selected = preset == ambilightLevel
                                LiquidGlassPillButton(
                                    backdrop = innerBackdrop,
                                    onClick = {
                                        ZenithHaptics.click(context, isPlayer = true)
                                        onSelectAmbilightLevel(preset)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    isPrimaryGlass = selected,
                                    surfaceTint = when {
                                        selected && isDark -> accent.copy(alpha = 0.42f)
                                        selected -> accent
                                        isDark -> Color(0xFF1F2232).copy(alpha = 0.45f)
                                        else -> zenithColors.chipUnselected
                                    },
                                    fallbackTint = when {
                                        selected && isDark -> accent.copy(alpha = 0.72f)
                                        selected -> accent
                                        isDark -> Color(0xFF1F2232).copy(alpha = 0.85f)
                                        else -> zenithColors.surfaceVariant
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = preset.label,
                                        color = if (selected) Color.White else if (isDark) Color(0xFFC2C2D6) else modalTextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
