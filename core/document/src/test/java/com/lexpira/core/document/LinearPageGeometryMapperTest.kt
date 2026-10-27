package com.lexpira.core.document

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinearPageGeometryMapperTest {

    private val transform = ViewportTransform(
        zoom = 1f,
        scrollX = 0f,
        scrollY = 0f,
        pageOriginX = 10f,
        pageOriginY = 20f,
        pageWidthPoints = 600f,
        pageHeightPoints = 800f,
        baseScale = 2f,
    )

    @Test
    fun `viewport to page maps with origin and base scale`() {
        val point = LinearPageGeometryMapper.viewportToPage(transform, viewportX = 50f, viewportY = 80f)
        assertEquals(20f, point!!.x, 0.001f)
        assertEquals(30f, point.y, 0.001f)
    }

    @Test
    fun `zoom and scroll are applied`() {
        val zoomed = transform.copy(zoom = 2f, scrollX = 100f, scrollY = 40f)
        // viewport (200, 120): content = (300, 160); page = ((300-10)/4, (160-20)/4)
        val point = LinearPageGeometryMapper.viewportToPage(zoomed, 200f, 120f)
        assertEquals(72.5f, point!!.x, 0.001f)
        assertEquals(35f, point.y, 0.001f)
    }

    @Test
    fun `points outside the page return null instead of guessing`() {
        assertNull(LinearPageGeometryMapper.viewportToPage(transform, 5f, 80f))
        assertNull(LinearPageGeometryMapper.viewportToPage(transform, 50f, 10f))
        assertNull(LinearPageGeometryMapper.viewportToPage(transform, 5000f, 80f))
    }

    @Test
    fun `round trip viewport to page to viewport is stable`() {
        val page = LinearPageGeometryMapper.viewportToPage(transform, 300f, 400f)!!
        val back = LinearPageGeometryMapper.pageToViewport(transform, page.x, page.y)
        assertEquals(300f, back.x, 0.01f)
        assertEquals(400f, back.y, 0.01f)
    }

    @Test
    fun `zero or negative scale never produces coordinates`() {
        assertNull(LinearPageGeometryMapper.viewportToPage(transform.copy(zoom = 0f), 50f, 50f))
    }
}
