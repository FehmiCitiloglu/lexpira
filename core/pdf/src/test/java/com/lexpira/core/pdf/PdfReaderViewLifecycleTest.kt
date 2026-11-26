package com.lexpira.core.pdf

import android.content.Context
import android.hardware.display.DisplayManager
import android.net.Uri
import android.view.Display
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPoint
import androidx.pdf.view.PdfView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfReaderViewLifecycleTest {

    private fun visualContext(): Context {
        val app = RuntimeEnvironment.getApplication()
        val displayManager = app.getSystemService(DisplayManager::class.java)
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        return app.createDisplayContext(display)
    }

    private fun fakePdfDocument(pageCount: Int = 20): PdfDocument {
        val uri = Uri.parse("content://lexpira.test/doc-$pageCount.pdf")
        return Proxy.newProxyInstance(
            PdfDocument::class.java.classLoader,
            arrayOf(PdfDocument::class.java),
        ) { proxy, method, args ->
            when {
                method.name == "getUri" -> uri
                method.name == "getPageCount" -> pageCount
                method.name == "getFormType" -> PdfDocument.PDF_FORM_TYPE_NONE
                method.name == "getLinearizationStatus" -> PdfDocument.LINEARIZATION_STATUS_UNKNOWN
                method.name.startsWith("isFeatureSupported") -> false
                method.name == "getPageInfo" -> {
                    val pageNum = (args?.firstOrNull() as? Int) ?: 0
                    PdfDocument.PageInfo(pageNum = pageNum, height = 792, width = 612)
                }
                method.name == "addOnPdfContentInvalidatedListener" ||
                    method.name == "removeOnPdfContentInvalidatedListener" ||
                    method.name == "close" -> Unit
                method.name == "equals" -> proxy === args?.firstOrNull()
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> "FakePdfDocument(pageCount=$pageCount)"
                method.returnType == Boolean::class.javaPrimitiveType -> false
                method.returnType == Int::class.javaPrimitiveType -> 0
                method.returnType == Long::class.javaPrimitiveType -> 0L
                else -> null
            }
        } as PdfDocument
    }

    private fun pendingPageField(view: PdfReaderView): Int? =
        PdfReaderView::class.java.getDeclaredField("pendingPage").apply { isAccessible = true }.get(view) as? Int

    private fun pendingPassageField(view: PdfReaderView): PdfPoint? =
        PdfReaderView::class.java.getDeclaredField("pendingPassage").apply { isAccessible = true }.get(view) as? PdfPoint

    private fun contentLoadedField(view: PdfReaderView): Boolean =
        PdfReaderView::class.java.getDeclaredField("contentLoaded").apply { isAccessible = true }.getBoolean(view)

    private fun setContentLoadedField(view: PdfReaderView, loaded: Boolean) {
        PdfReaderView::class.java.getDeclaredField("contentLoaded").apply { isAccessible = true }.setBoolean(view, loaded)
    }

    private fun innerPdfView(view: PdfReaderView): PdfView = view.getChildAt(0) as PdfView

    @Test
    fun `recreating PdfReaderView after unbind requires rebinding the existing session and buffers page jump`() {
        val context = visualContext()
        val session = AndroidxPdfSession(fakePdfDocument(pageCount = 25))

        val firstView = PdfReaderView(context)
        assertFalse(firstView.isBound)
        assertFalse(firstView.isBoundTo(session))

        firstView.bind(session, session.mutableNavigation())
        assertTrue(firstView.isBound)
        assertTrue(firstView.isBoundTo(session))
        assertSame(session.engineDocument, innerPdfView(firstView).pdfDocument)

        // Simulate leaving READ for PAGES mode (AndroidView.onRelease unbinds old view)
        firstView.unbind()
        assertFalse(firstView.isBound)
        assertFalse(firstView.isBoundTo(session))
        assertNull(session.mutableNavigation().onGoToPage)

        // Simulate returning to READ mode (AndroidView factory creates a fresh PdfReaderView)
        val secondView = PdfReaderView(context)
        assertFalse(
            "Brand-new PdfReaderView must report unbound even though session was bound earlier",
            secondView.isBoundTo(session),
        )
        assertNull(innerPdfView(secondView).pdfDocument)

        secondView.bind(session, session.mutableNavigation())
        secondView.scrollToPage(14)

        assertTrue(secondView.isBoundTo(session))
        assertSame(session.engineDocument, innerPdfView(secondView).pdfDocument)
        assertNotNull(session.mutableNavigation().onGoToPage)
        assertEquals(
            "Target page jump must be buffered on the newly bound view until first content loads",
            14,
            pendingPageField(secondView),
        )
        assertNull(pendingPassageField(secondView))
    }

    @Test
    fun `scrollToPage and scrollToPassage clamp out of range pages and clear conflicting pending targets`() {
        val context = visualContext()
        val session = AndroidxPdfSession(fakePdfDocument(pageCount = 10))
        val view = PdfReaderView(context)
        view.bind(session, session.mutableNavigation())

        view.scrollToPassage(pageIndex = 99, x = 40f, y = 120f)
        assertEquals(9, pendingPassageField(view)?.pageNum)
        assertNull(pendingPageField(view))

        view.scrollToPage(pageIndex = 42)
        assertEquals(9, pendingPageField(view))
        assertNull(pendingPassageField(view))

        view.scrollToPage(pageIndex = -5)
        assertEquals(0, pendingPageField(view))
    }

    @Test
    fun `rebinding same PdfReaderView to same session after unbind preserves contentLoaded`() {
        val context = visualContext()
        val session = AndroidxPdfSession(fakePdfDocument(pageCount = 12))
        val view = PdfReaderView(context)
        view.bind(session, session.mutableNavigation())
        setContentLoadedField(view, true)

        view.unbind()
        assertFalse(view.isBound)

        view.bind(session, session.mutableNavigation())
        assertTrue(view.isBoundTo(session))
        assertTrue(
            "PdfView ignores setting pdfDocument=null and short-circuits identical PdfDocument assignment, so contentLoaded must stay true",
            contentLoadedField(view),
        )
    }
}
