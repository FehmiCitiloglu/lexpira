package com.lexpira.core.ink

import android.graphics.Bitmap
import android.graphics.Color
import androidx.ink.brush.TextureBitmapStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Provides seamless procedural grain textures for textured brushes (pencil graphite tooth,
 * calligraphic brush fibers) across both live wet rendering and dry/export renderers.
 *
 * All textures use pure white RGB with modulated alpha so [androidx.ink.brush.BrushPaint.BlendMode.MODULATE]
 * preserves any stroke ink color (including dark-mode contrast-lifted chalk inks).
 */
class LexpiraTextureBitmapStore : TextureBitmapStore {

    private val cache = ConcurrentHashMap<String, Bitmap>()

    override operator fun get(clientTextureId: String): Bitmap? =
        cache[clientTextureId] ?: createTexture(clientTextureId)?.also { generated ->
            cache.putIfAbsent(clientTextureId, generated)
        }

    /** Warms all known brush textures off the hot drawing path. */
    fun preloadAll() {
        get(TEXTURE_PENCIL_GRAPHITE)
        get(TEXTURE_BRUSH_FIBERS)
    }

    private fun createTexture(id: String): Bitmap? = when (id) {
        TEXTURE_PENCIL_GRAPHITE -> buildGraphiteTexture(size = 128)
        TEXTURE_BRUSH_FIBERS -> buildBrushFiberTexture(size = 128)
        else -> null
    }

    private fun buildGraphiteTexture(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val twoPi = (2.0 * PI).toFloat()
        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                // Seamless periodic paper tooth (subtle diagonal paper ridges + cold-press pockets).
                val ridgeA = 0.5f + 0.5f * sin(twoPi * (u * 3f + v * 2f))
                val ridgeB = 0.5f + 0.5f * cos(twoPi * (u * 5f - v * 4f) + 0.8f)
                val fineTooth = hash01(x, y, seed = 0x51F15EED)
                val microGrain = hash01(x shr 1, y shr 1, seed = 0x7A9E31B5)
                val tooth = 0.25f * ridgeA + 0.20f * ridgeB + 0.35f * fineTooth + 0.20f * microGrain
                // Shape contrast so valleys remain lightly visible and peaks grab rich graphite.
                val alpha = (56f + tooth * 188f).toInt().coerceIn(48, 244)
                pixels[y * size + x] = Color.argb(alpha, 255, 255, 255)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun buildBrushFiberTexture(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val twoPi = (2.0 * PI).toFloat()
        for (y in 0 until size) {
            val v = y.toFloat() / size
            val bristle = 0.5f + 0.5f * sin(twoPi * v * 11f)
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val flow = 0.5f + 0.5f * cos(twoPi * (u * 2f + v * 7f))
                val speck = hash01(x, y, seed = 0x29F31C07)
                val density = 0.40f * bristle + 0.25f * flow + 0.35f * speck
                val alpha = (150f + density * 105f).toInt().coerceIn(145, 255)
                pixels[y * size + x] = Color.argb(alpha, 255, 255, 255)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun hash01(x: Int, y: Int, seed: Int): Float {
        var h = seed xor (x * 374761393) xor (y * 668265263)
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h ushr 8 and 0xFFFFFF) / 16777215f
    }

    companion object {
        const val TEXTURE_PENCIL_GRAPHITE = "lexpira.texture.pencil_graphite"
        const val TEXTURE_BRUSH_FIBERS = "lexpira.texture.brush_fibers"

        val shared: LexpiraTextureBitmapStore by lazy { LexpiraTextureBitmapStore() }
    }
}
