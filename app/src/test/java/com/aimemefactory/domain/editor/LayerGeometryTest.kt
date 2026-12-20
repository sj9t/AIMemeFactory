package com.aimemefactory.domain.editor

import com.aimemefactory.domain.model.MemeLayer
import com.aimemefactory.domain.model.StickerSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerGeometryTest {

    @Test
    fun `snapToCenter snaps axes independently within threshold`() {
        val nearBoth = LayerGeometry.snapToCenter(0.51f, 0.49f)
        assertEquals(0.5f, nearBoth.x, 0.0001f)
        assertEquals(0.5f, nearBoth.y, 0.0001f)
        assertTrue(nearBoth.snappedHorizontalCenter)
        assertTrue(nearBoth.snappedVerticalCenter)

        val farX = LayerGeometry.snapToCenter(0.70f, 0.505f)
        assertEquals(0.70f, farX.x, 0.0001f)
        assertEquals(0.5f, farX.y, 0.0001f)
        assertFalse(farX.snappedHorizontalCenter)
        assertTrue(farX.snappedVerticalCenter)
    }

    @Test
    fun `findTopmostLayerAt respects zIndex visibility and rotation`() {
        val bottom = MemeLayer.StickerLayer(
            id = "bottom",
            x = 0.5f,
            y = 0.5f,
            zIndex = 0,
            source = StickerSource.Bundled("fire"),
        )
        val top = MemeLayer.StickerLayer(
            id = "top",
            x = 0.5f,
            y = 0.5f,
            zIndex = 1,
            rotationDegrees = 45f,
            source = StickerSource.Bundled("crown"),
        )
        val hidden = MemeLayer.StickerLayer(
            id = "hidden",
            x = 0.5f,
            y = 0.5f,
            zIndex = 2,
            isVisible = false,
            source = StickerSource.Bundled("100"),
        )

        val hit = LayerGeometry.findTopmostLayerAt(
            layers = listOf(bottom, top, hidden),
            px = 0.5f,
            py = 0.5f,
            canvasWidthPx = 1000f,
            canvasHeightPx = 1000f,
        )
        assertNotNull(hit)
        assertEquals("top", hit?.id)

        val miss = LayerGeometry.findTopmostLayerAt(
            layers = listOf(bottom, top),
            px = 0.05f,
            py = 0.05f,
            canvasWidthPx = 1000f,
            canvasHeightPx = 1000f,
        )
        assertNull(miss)
    }

    @Test
    fun `moveLayerUp and moveLayerDown reorder zIndex cleanly`() {
        val a = MemeLayer.TextLayer(id = "a", zIndex = 0)
        val b = MemeLayer.TextLayer(id = "b", zIndex = 1)
        val c = MemeLayer.TextLayer(id = "c", zIndex = 2)

        val movedUp = LayerGeometry.moveLayerUp(listOf(a, b, c), "a").sortedBy { it.zIndex }
        assertEquals(listOf("b", "a", "c"), movedUp.map { it.id })
        assertEquals(listOf(0, 1, 2), movedUp.map { it.zIndex })

        val movedDown = LayerGeometry.moveLayerDown(movedUp, "c").sortedBy { it.zIndex }
        assertEquals(listOf("b", "c", "a"), movedDown.map { it.id })
    }
}
