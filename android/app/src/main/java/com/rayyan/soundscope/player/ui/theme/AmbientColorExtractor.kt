package com.rayyan.soundscope.player.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.pow

/**
 * Lightweight, dependency-free, OOM-safe dominant ambient color extractor.
 *
 * Uses Coil's shared ImageLoader downsampled to <=48x48 software bitmaps on
 * [Dispatchers.Default], quantizes into 5-bit RGB buckets, favors lush
 * chromatic tones over borders/neutrals, and caches results in an [LruCache].
 */
object AmbientColorExtractor {

    private const val SAMPLE_SIZE_PX = 48
    private const val CACHE_CAPACITY = 256
    private const val NO_COLOR_SENTINEL = 0

    // Stores opaque ARGB int, or NO_COLOR_SENTINEL for monochrome / failed covers
    private val cache = LruCache<String, Int>(CACHE_CAPACITY)

    fun getCached(coverUri: String): Int? = cache.get(coverUri)

    suspend fun extractRawArgb(context: Context, coverUri: String): Int {
        cache.get(coverUri)?.let { return it }

        val extracted = try {
            val request = ImageRequest.Builder(context)
                .data(coverUri)
                .size(SAMPLE_SIZE_PX, SAMPLE_SIZE_PX)
                .scale(Scale.FIT)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .allowRgb565(true)
                .build()

            val result = context.imageLoader.execute(request) as? SuccessResult
            val drawable = result?.drawable
            if (drawable == null) {
                NO_COLOR_SENTINEL
            } else {
                withContext(Dispatchers.Default) {
                    val sourceBitmap = (drawable as? BitmapDrawable)?.bitmap
                    val needsSoftCopy = sourceBitmap == null ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            sourceBitmap.config == Bitmap.Config.HARDWARE)

                    val bitmap = if (needsSoftCopy) {
                        drawable.toBitmap(
                            width = SAMPLE_SIZE_PX,
                            height = SAMPLE_SIZE_PX,
                            config = Bitmap.Config.ARGB_8888
                        )
                    } else {
                        sourceBitmap!!
                    }

                    try {
                        quantizeDominantColor(bitmap)
                    } finally {
                        if (needsSoftCopy && !bitmap.isRecycled) {
                            bitmap.recycle()
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            NO_COLOR_SENTINEL
        }

        cache.put(coverUri, extracted)
        return extracted
    }

    /**
     * Clamps raw extracted RGB into a tasteful, readable ambient accent suited
     * for either Obsidian/OLED dark surfaces or Warm Paper Light surfaces.
     */
    fun adaptForTheme(rawArgb: Int, isLight: Boolean): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(rawArgb, hsl)

        if (isLight) {
            hsl[1] = hsl[1].coerceIn(0.28f, 0.62f)
            hsl[2] = hsl[2].coerceIn(0.38f, 0.52f)
        } else {
            hsl[1] = hsl[1].coerceIn(0.34f, 0.72f)
            hsl[2] = hsl[2].coerceIn(0.38f, 0.56f)
        }

        val clamped = ColorUtils.HSLToColor(hsl)
        return Color(clamped)
    }

    private class ColorBucket {
        var count = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
    }

    private fun quantizeDominantColor(bitmap: Bitmap): Int {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return NO_COLOR_SENTINEL

        val totalPixels = width * height
        val pixels = IntArray(totalPixels)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val buckets = HashMap<Int, ColorBucket>(128)
        var validPixels = 0

        // Sample stride keeps work bounded even if an oversized bitmap slips through
        val stride = if (totalPixels > SAMPLE_SIZE_PX * SAMPLE_SIZE_PX) {
            (totalPixels / (SAMPLE_SIZE_PX * SAMPLE_SIZE_PX)).coerceAtLeast(1)
        } else {
            1
        }

        var idx = 0
        while (idx < totalPixels) {
            val px = pixels[idx]
            idx += stride

            val a = (px ushr 24) and 0xFF
            if (a < 128) continue

            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val key = ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
            val bucket = buckets.getOrPut(key) { ColorBucket() }
            bucket.count++
            bucket.sumR += r
            bucket.sumG += g
            bucket.sumB += b
            validPixels++
        }

        if (validPixels == 0) return NO_COLOR_SENTINEL

        val hsl = FloatArray(3)
        var bestScore = -1f
        var bestArgb = NO_COLOR_SENTINEL
        var bestSaturation = 0f

        for (bucket in buckets.values) {
            val r = (bucket.sumR / bucket.count).toInt().coerceIn(0, 255)
            val g = (bucket.sumG / bucket.count).toInt().coerceIn(0, 255)
            val b = (bucket.sumB / bucket.count).toInt().coerceIn(0, 255)

            ColorUtils.RGBToHSL(r, g, b, hsl)
            val sat = hsl[1]
            val light = hsl[2]

            // Skip near-black / near-white sleeve borders
            if (light < 0.06f || light > 0.94f) continue

            val population = (bucket.count.toFloat() / validPixels).pow(0.65f)
            val chromaWeight = 0.14f + (sat * sat * 2.4f) + (sat * 0.75f)
            val lightWeight = (1f - abs(light - 0.48f) * 1.45f).coerceAtLeast(0.12f)
            val score = population * chromaWeight * lightWeight

            if (score > bestScore) {
                bestScore = score
                bestSaturation = sat
                bestArgb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        // Fall back gracefully to theme's warm ambient accent for monochrome/B&W sleeves
        return if (bestArgb == NO_COLOR_SENTINEL || bestSaturation < 0.08f) {
            NO_COLOR_SENTINEL
        } else {
            bestArgb
        }
    }

    internal fun isSentinel(argb: Int): Boolean = argb == NO_COLOR_SENTINEL
}

/**
 * Extracts and smoothly animates a theme-safe dominant ambient color from [coverUri].
 * Transitions over 650ms between tracks without flashing back to [fallback] mid-load.
 */
@Composable
fun rememberAmbientColor(
    coverUri: String?,
    fallback: Color = SoundScopeTheme.extendedColors.ambientFallback
): State<Color> {
    val context = LocalContext.current
    val isLight = SoundScopeTheme.extendedColors.isLight

    var rawArgb by remember {
        mutableStateOf(
            if (coverUri.isNullOrBlank()) null else AmbientColorExtractor.getCached(coverUri)
        )
    }

    LaunchedEffect(coverUri) {
        if (coverUri.isNullOrBlank()) {
            rawArgb = null
            return@LaunchedEffect
        }
        val cached = AmbientColorExtractor.getCached(coverUri)
        if (cached != null) {
            rawArgb = cached
            return@LaunchedEffect
        }
        rawArgb = AmbientColorExtractor.extractRawArgb(context, coverUri)
    }

    val targetColor = remember(rawArgb, isLight, fallback) {
        val argb = rawArgb
        if (argb == null || AmbientColorExtractor.isSentinel(argb)) {
            fallback
        } else {
            AmbientColorExtractor.adaptForTheme(argb, isLight)
        }
    }

    return animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(durationMillis = 650),
        label = "ambientColor"
    )
}
