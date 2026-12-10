package com.bitnib.studio.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapePreviewRasterizerTest {

    @Test
    fun lineRasterizesBresenhamDiagonal() {
        val pts = ShapePreviewRasterizer.rasterize(
            tool = CanvasTool.LINE,
            x0 = 2, y0 = 2, x1 = 5, y1 = 5,
            brushSize = 1, spriteW = 16, spriteH = 16
        )
        assertEquals(listOf(2 to 2, 3 to 3, 4 to 4, 5 to 5), pts)
    }

    @Test
    fun rectRasterizesExactPerimeter() {
        val pts = ShapePreviewRasterizer.rasterize(
            tool = CanvasTool.RECT,
            x0 = 1, y0 = 1, x1 = 4, y1 = 4,
            brushSize = 1, spriteW = 16, spriteH = 16
        ).toSet()
        // 4x4 perimeter = 12 pixels, interior (2,2) excluded
        assertEquals(12, pts.size)
        assertTrue((1 to 1) in pts)
        assertTrue((4 to 4) in pts)
        assertFalse((2 to 2) in pts)
    }

    @Test
    fun ellipseOmitsBoundingBoxCorners() {
        val pts = ShapePreviewRasterizer.rasterize(
            tool = CanvasTool.ELLIPSE,
            x0 = 2, y0 = 2, x1 = 10, y1 = 10,
            brushSize = 1, spriteW = 16, spriteH = 16
        ).toSet()
        assertTrue(pts.isNotEmpty())
        assertFalse("Oval should not include top-left corner", (2 to 2) in pts)
        assertFalse("Oval should not include bottom-right corner", (10 to 10) in pts)
        assertTrue("Oval should include top center", (6 to 2) in pts)
        assertTrue("Oval should include left center", (2 to 6) in pts)
    }

    @Test
    fun brushSizeAndSymmetryExpandPreview() {
        val pts = ShapePreviewRasterizer.rasterize(
            tool = CanvasTool.LINE,
            x0 = 2, y0 = 2, x1 = 2, y1 = 2,
            brushSize = 3, spriteW = 16, spriteH = 16,
            symH = true
        ).toSet()
        // 3x3 brush at (2,2) + mirrored 3x3 brush at (13,2) = 18 unique pixels
        assertEquals(18, pts.size)
        assertTrue((1 to 1) in pts)
        assertTrue((13 to 2) in pts)
    }
}
