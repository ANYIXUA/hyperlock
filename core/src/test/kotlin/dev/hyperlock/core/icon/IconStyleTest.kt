package dev.hyperlock.core.icon

import org.junit.Assert.assertEquals
import org.junit.Test

class IconStyleTest {
    @Test fun fitsWideArtworkAtCenterWithoutDistortion() {
        val bounds = IconStyle().artwork(200, 100, 512)
        assertEquals(IconBounds(64f, 160f, 448f, 352f), bounds)
    }

    @Test fun movesScaledArtworkInCanvasCoordinates() {
        val style = IconStyle(zoom = 2f, x = 0.5f, y = -0.5f)
        assertEquals(IconBounds(0f, -256f, 768f, 512f), style.artwork(64, 64, 512))
    }

    @Test fun settingsClampInvalidValuesAndRejectUnknownShapes() {
        val style = IconStyle.fromSettings("future", 0xFF884422.toInt(), Float.NaN, 2f, -2f)
        assertEquals(IconStyle(IconShape.ROUNDED, 0xFF884422.toInt(), 1f, 1f, -1f), style)
    }
}
