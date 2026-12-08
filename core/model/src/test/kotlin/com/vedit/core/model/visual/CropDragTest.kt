package com.vedit.core.model.visual

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CropDragTest {
    private val eps = 1e-9

    private fun assertCrop(expected: CropRect, actual: CropRect) {
        assertEquals(expected.left, actual.left, eps); assertEquals(expected.top, actual.top, eps)
        assertEquals(expected.right, actual.right, eps); assertEquals(expected.bottom, actual.bottom, eps)
    }

    @Test fun `free corner drag keeps the opposite corner`() {
        val c = CropDrag.dragCorner(CropRect.FULL, CropCorner.TOP_LEFT, Pt(0.2, 0.3), 1920, 1080)
        assertCrop(CropRect(0.2, 0.3, 1.0, 1.0), c)
    }

    @Test fun `aspect corner drag keeps 1 to 1 in pixels`() {
        val c = CropDrag.dragCorner(CropRect.FULL, CropCorner.BOTTOM_RIGHT, Pt(0.5, 0.9), 1920, 1080, 1, 1)
        assertEquals(0.5 * 1920, c.width * 1920, 1e-6)
        assertEquals(c.width * 1920, c.height * 1080, 1e-6)
        assertEquals(0.0, c.left, eps); assertEquals(0.0, c.top, eps)
    }

    @Test fun `aspect drag that would leave the picture shrinks the width`() {
        // 9:16 on a landscape picture: full height limits the width.
        val c = CropDrag.dragCorner(CropRect.FULL, CropCorner.BOTTOM_RIGHT, Pt(1.0, 1.0), 1920, 1080, 9, 16)
        assertEquals(1.0, c.height, eps)
        assertEquals(9.0 / 16, c.width * 1920 / 1080, 1e-9)
    }

    @Test fun `corners are found within slop and not beyond`() {
        val crop = CropRect(0.1, 0.1, 0.9, 0.9)
        assertEquals(CropCorner.BOTTOM_RIGHT, CropDrag.cornerAt(crop, Pt(0.88, 0.92), 0.05, 0.05))
        assertNull(CropDrag.cornerAt(crop, Pt(0.5, 0.5), 0.05, 0.05))
    }

    @Test fun `move stays inside the picture`() {
        val c = CropDrag.move(CropRect(0.1, 0.1, 0.6, 0.6), 0.9, -0.5)
        assertCrop(CropRect(0.5, 0.0, 1.0, 0.5), c)
    }

    @Test fun `minimum size is kept`() {
        val c = CropDrag.dragCorner(CropRect.FULL, CropCorner.TOP_LEFT, Pt(1.0, 1.0), 100, 100)
        assertEquals(CropRect.MIN_SIZE, c.width, 1e-9)
    }
}
