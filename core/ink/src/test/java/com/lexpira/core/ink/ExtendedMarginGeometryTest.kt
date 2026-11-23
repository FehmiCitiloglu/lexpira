package com.lexpira.core.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginPreset
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.MarginPaperPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExtendedMarginGeometryTest {

    @Test
    fun `marginWidthPoints and viewportReserveFraction match 0, 25, and 40 percent presets`() {
        val none = ExtendedMarginPref(ExtendedMarginPreset.NONE)
        val medium = ExtendedMarginPref(ExtendedMarginPreset.MEDIUM)
        val wide = ExtendedMarginPref(ExtendedMarginPreset.WIDE)

        assertEquals(0f, ExtendedMarginGeometry.marginWidthPoints(600f, none), 0.01f)
        assertEquals(150f, ExtendedMarginGeometry.marginWidthPoints(600f, medium), 0.01f)
        assertEquals(240f, ExtendedMarginGeometry.marginWidthPoints(600f, wide), 0.01f)

        assertEquals(0f, ExtendedMarginGeometry.viewportReserveFraction(none), 0.001f)
        assertEquals(0.20f, ExtendedMarginGeometry.viewportReserveFraction(medium), 0.001f)
        assertEquals(0.40f / 1.40f, ExtendedMarginGeometry.viewportReserveFraction(wide), 0.001f)
    }

    @Test
    fun `right and left margin rects map to positive and negative overflow PdfPageSpace`() {
        val rightCfg = ExtendedMarginPref(ExtendedMarginPreset.MEDIUM, ExtendedMarginSide.RIGHT)
        val rightRect = ExtendedMarginGeometry.marginRectPageSpace(600f, 800f, rightCfg)!!
        assertEquals(600f, rightRect.left, 0.01f)
        assertEquals(750f, rightRect.right, 0.01f)
        assertEquals(0f, rightRect.top, 0.01f)
        assertEquals(800f, rightRect.bottom, 0.01f)
        assertEquals(0f, ExtendedMarginGeometry.exportPageOffsetX(600f, rightCfg), 0.01f)
        assertEquals(750f, ExtendedMarginGeometry.exportExpandedPageWidth(600f, rightCfg), 0.01f)

        val leftCfg = ExtendedMarginPref(ExtendedMarginPreset.WIDE, ExtendedMarginSide.LEFT)
        val leftRect = ExtendedMarginGeometry.marginRectPageSpace(600f, 800f, leftCfg)!!
        assertEquals(-240f, leftRect.left, 0.01f)
        assertEquals(0f, leftRect.right, 0.01f)
        assertEquals(240f, ExtendedMarginGeometry.exportPageOffsetX(600f, leftCfg), 0.01f)
        assertEquals(840f, ExtendedMarginGeometry.exportExpandedPageWidth(600f, leftCfg), 0.01f)

        assertTrue(ExtendedMarginGeometry.isPointInExpandedPage(-120f, 400f, 600f, 800f, leftCfg))
        assertFalse(ExtendedMarginGeometry.isPointInExpandedPage(650f, 400f, 600f, 800f, leftCfg))
        assertNull(ExtendedMarginGeometry.marginRectPageSpace(600f, 800f, ExtendedMarginPref(ExtendedMarginPreset.NONE)))
    }

    @Test
    fun `pageIndexAtViewportMargin resolves touches in the virtual margin outside PDF content`() {
        val cfg = ExtendedMarginPref(ExtendedMarginPreset.MEDIUM, ExtendedMarginSide.RIGHT)
        val transforms = mapOf(
            0 to InkAffineTransform(scaleX = 0.5f, scaleY = 0.5f, translateX = 0f, translateY = 0f),
            1 to InkAffineTransform(scaleX = 0.5f, scaleY = 0.5f, translateX = 0f, translateY = 420f),
        )
        val sizes = mapOf(0 to (600f to 800f), 1 to (600f to 800f))
        // Page 0 PDF spans x=[0..300], y=[0..400]; right margin spans x=[300..375], y=[0..400].
        assertEquals(0, ExtendedMarginGeometry.pageIndexAtViewportMargin(340f, 150f, transforms, sizes, cfg))
        // Page 1 right margin spans x=[300..375], y=[420..820].
        assertEquals(1, ExtendedMarginGeometry.pageIndexAtViewportMargin(340f, 550f, transforms, sizes, cfg))
        // Inside PDF page (not margin) returns null from margin-specific check.
        assertNull(ExtendedMarginGeometry.pageIndexAtViewportMargin(100f, 150f, transforms, sizes, cfg))
    }

    @Test
    fun `InkOverlayView authors overflow margin stroke and CompletedStrokesView paints margin paper`() {
        val context: Context = RuntimeEnvironment.getApplication()
        var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val wet = object : WetStrokeSurface {
            override val view: View = View(context)
            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
                finishedListener = listener
            }
            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit
            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec) = InProgressStrokeId()
            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
                finishedListener?.invoke(mapOf(strokeId to null))
            }
            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) = Unit
            override fun cancelUnfinishedStrokes() = Unit
            override fun hasUnfinishedStrokes(): Boolean = false
        }

        val completed = CompletedStrokesView(context)
        val overlay = InkOverlayView(context, wet, completed)
        overlay.layout(0, 0, 500, 500)
        completed.layout(0, 0, 500, 500)

        val cfg = ExtendedMarginPref(ExtendedMarginPreset.MEDIUM, ExtendedMarginSide.RIGHT, MarginPaperPattern.RULED)
        val page0 = InkAffineTransform(scaleX = 1f, scaleY = 1f, translateX = 0f, translateY = 0f)
        overlay.extendedMarginConfig = cfg
        overlay.pageSizesPoints = mapOf(0 to (300f to 400f))
        overlay.marginPaperColorArgb = 0xFFEEE8D5.toInt()
        overlay.pageTransformsProvider = { if (it == 0) page0 else null }
        // Bridge reports null outside PDF x=[0..300] so margin hit must resolve through ExtendedMarginGeometry!
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                if (viewportX in 0f..300f && viewportY in 0f..400f) InkPagePoint(viewportX, viewportY) else null
            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float) = InkPagePoint(pageX, pageY)
            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
                if (viewportX in 0f..300f && viewportY in 0f..400f) 0 else null
        }
        overlay.updateTransforms(mapOf(0 to page0))

        // Verify CompletedStrokesView draws the tinted margin strip in [300..375, 0..400] even with 0 strokes.
        val bmp = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(Color.WHITE)
            completed.draw(this)
        }
        val marginPixel = bmp.getPixel(335, 100)
        assertTrue("Expected margin strip tinted (not pure white)", marginPixel != Color.WHITE)

        // Verify writing inside right margin (x = 320..360 > pageWidth 300) commits with overflow PdfPageSpace coords.
        val committed = mutableListOf<InkStroke>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) { committed += stroke }
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        fun ev(action: Int, x: Float, y: Float, t: Long): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.6f })
            return MotionEvent.obtain(10L, t, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        listOf(
            ev(MotionEvent.ACTION_DOWN, 320f, 120f, 10L),
            ev(MotionEvent.ACTION_MOVE, 355f, 140f, 25L),
            ev(MotionEvent.ACTION_UP, 355f, 140f, 40L),
        ).forEach { overlay.dispatchTouchEvent(it); it.recycle() }

        assertEquals(1, committed.size)
        val marginStroke = committed.single()
        assertEquals(0, marginStroke.pageIndex)
        assertTrue("Margin stroke should store overflow x > 300", marginStroke.bounds.left >= 319f)
        assertTrue(ExtendedMarginGeometry.hasOverflowMarginStrokes(committed, pageWidthPoints = 300f))
        val inferred = ExtendedMarginGeometry.effectiveExportConfig(ExtendedMarginPref(), committed, defaultPageWidthPoints = 300f)
        assertNotNull(inferred)
        assertTrue(inferred.isEnabled)
        assertEquals(ExtendedMarginSide.RIGHT, inferred.side)
    }
}
