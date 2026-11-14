package com.lexpira.core.pdf

import android.graphics.RectF
import android.util.SparseArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewportPageResolverTest {
    @Test fun `a preceding page sliver does not trap forward navigation`() {
        val pages = SparseArray<RectF>().apply {
            put(0, RectF(0f, -1000f, 900f, 180f))
            put(1, RectF(0f, 190f, 900f, 1370f))
            put(2, RectF(0f, 1380f, 900f, 2560f))
        }
        assertEquals(1, dominantVisiblePage(pages, 900, 1500, 0))
        pages.put(1, RectF(0f, -1000f, 900f, 180f))
        pages.put(2, RectF(0f, 190f, 900f, 1370f))
        assertEquals(2, dominantVisiblePage(pages, 900, 1500, 1))
    }

    @Test fun `unmeasured or offscreen content preserves the SDK fallback`() {
        val pages = SparseArray<RectF>().apply { put(2, RectF(0f, 100f, 900f, 1100f)) }
        assertEquals(2, dominantVisiblePage(pages, 0, 0, 2))
        assertEquals(3, dominantVisiblePage(SparseArray(), 900, 1500, 3))
    }
}
