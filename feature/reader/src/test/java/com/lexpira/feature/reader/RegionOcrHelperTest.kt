package com.lexpira.feature.reader

import android.graphics.Bitmap
import android.graphics.Color
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.LassoRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RegionOcrHelperTest {

    @Test
    fun `computeTileSpec pads small selection and caps giant posters safely`() {
        val spec = RegionOcrHelper.computeTileSpec(
            pageWidthPt = 612f,
            pageHeightPt = 792f,
            bounds = InkPageRect(100f, 200f, 220f, 240f),
        )
        assertNotNull(spec)
        spec!!
        assertEquals(3.5f, spec.scale, 0.01f)
        assertTrue(spec.tileLeft <= kotlin.math.floor(94f * spec.scale).toInt())
        assertTrue(spec.tileRight <= spec.fullScaledWidth)
        assertTrue(spec.tileBottom <= spec.fullScaledHeight)

        // Poster size safely caps full side <= 8192 and tile side <= 2400.
        val hugeSpec = RegionOcrHelper.computeTileSpec(
            pageWidthPt = 4000f,
            pageHeightPt = 5000f,
            bounds = InkPageRect(100f, 100f, 3500f, 4500f),
        )
        assertNotNull(hugeSpec)
        hugeSpec!!
        assertTrue(hugeSpec.fullScaledHeight <= 8192)
        assertTrue(hugeSpec.tileWidthPx <= 2400)
        assertTrue(hugeSpec.tileHeightPx <= 2400)

        assertNull(RegionOcrHelper.computeTileSpec(0f, 792f, InkPageRect(0f, 0f, 10f, 10f)))
    }

    @Test
    fun `ensureMinOcrBitmap pads tiny crop at origin on white background`() {
        val tiny = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, Color.BLACK)
        }
        val padded = RegionOcrHelper.ensureMinOcrBitmap(tiny, scale = 2f)
        assertTrue(padded.ownsBitmap)
        assertEquals(64, padded.bitmap.width)
        assertEquals(64, padded.bitmap.height)
        assertEquals(32f, padded.widthPoints, 0.01f)
        assertEquals(32f, padded.heightPoints, 0.01f)
        assertEquals(Color.BLACK, padded.bitmap.getPixel(0, 0))
        assertEquals(Color.WHITE, padded.bitmap.getPixel(63, 63))
        padded.bitmap.recycle()
        tiny.recycle()
    }

    @Test
    fun `mapAndFilterResult shifts coordinates filters polygon and preserves substring indices`() {
        // Polygon covers page rect around [60..140, 110..170]
        val region = LassoRegion.fromPoints(
            pageIndex = 1,
            points = listOf(
                InkPagePoint(60f, 110f),
                InkPagePoint(140f, 110f),
                InkPagePoint(140f, 170f),
                InkPagePoint(60f, 170f),
            ),
        )!!
        // Tile origin at (50f, 100f): tile-local word coords + (50, 100) => page coords.
        val rawText = "Alpha Beta\nGamma Delta"
        val tileWords = listOf(
            // Page x=52..58 -> outside lasso
            OcrWord("Alpha", 0, 5, left = 2f, top = 15f, right = 8f, bottom = 28f),
            // Page x=70..110, y=115..128 -> inside line 1
            OcrWord("Beta", 6, 10, left = 20f, top = 15f, right = 60f, bottom = 28f),
            // Page x=70..120, y=145..158 -> inside line 2
            OcrWord("Gamma", 11, 16, left = 20f, top = 45f, right = 70f, bottom = 58f),
            // Page x=180..220 -> outside lasso
            OcrWord("Delta", 17, 22, left = 130f, top = 45f, right = 170f, bottom = 58f),
        )
        val mapped = RegionOcrHelper.mapAndFilterResult(
            region = region,
            tileResult = OcrPage(rawText, tileWords),
            originPageX = 50f,
            originPageY = 100f,
        )

        assertEquals(listOf("Beta", "Gamma"), mapped.words.map { it.text })
        assertEquals("Beta\nGamma", mapped.text)
        assertEquals(70f, mapped.words[0].left, 0.01f)
        assertEquals(115f, mapped.words[0].top, 0.01f)
        for (w in mapped.words) {
            assertEquals(w.text, mapped.text.substring(w.start, w.end))
        }
    }

    @Test
    fun `mapAndFilterResult falls back to all tile words when polygon misses every word`() {
        val emptyPoly = LassoRegion.fromPoints(
            pageIndex = 0,
            points = listOf(InkPagePoint(0f, 0f), InkPagePoint(5f, 0f), InkPagePoint(5f, 5f)),
        )!!
        val word = OcrWord("Fallback", 0, 8, left = 30f, top = 30f, right = 70f, bottom = 45f)
        val mapped = RegionOcrHelper.mapAndFilterResult(
            region = emptyPoly,
            tileResult = OcrPage("Fallback", listOf(word)),
            originPageX = 10f,
            originPageY = 20f,
        )
        assertEquals(1, mapped.words.size)
        assertEquals(40f, mapped.words[0].left, 0.01f)
        assertEquals(50f, mapped.words[0].top, 0.01f)
    }
}
