package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WindowGeometryTest {

    @Test
    public void firstWindowMatchesReference720x1600() {
        WindowGeometry.Rect r = WindowGeometry.cascade(720, 1600, 1f, 0);
        assertEquals(31, r.x);
        assertEquals(73, r.y);
        assertEquals(540, r.width);
        assertEquals(834, r.height);
    }

    @Test
    public void cascadeMovesBy56PixelsAt2xDensity() {
        WindowGeometry.Rect first = WindowGeometry.cascade(1440, 3200, 2f, 0);
        WindowGeometry.Rect second = WindowGeometry.cascade(1440, 3200, 2f, 1);
        assertEquals(56, second.x - first.x);
        assertEquals(56, second.y - first.y);
    }

    @Test
    public void cascadeStaysInsideScreen() {
        int sw = 1080;
        int sh = 2400;
        for (int i = 0; i < 30; i++) {
            WindowGeometry.Rect r = WindowGeometry.cascade(sw, sh, 3f, i);
            assertTrue(r.x >= 0);
            assertTrue(r.y >= 0);
            assertTrue(r.x + r.width <= sw);
            assertTrue(r.y + r.height <= sh);
            assertTrue(r.height <= Math.round(sh * 0.95f));
        }
    }

    @Test
    public void smallScreensNeverProduceNegativeCoordinates() {
        int[][] sizes = {{320, 480}, {240, 320}, {160, 160}, {100, 90}, {1, 1}};
        for (int[] size : sizes) {
            for (int i = 0; i < 10; i++) {
                WindowGeometry.Rect r = WindowGeometry.cascade(size[0], size[1], 2f, i);
                assertTrue("x negative for " + size[0], r.x >= 0);
                assertTrue("y negative for " + size[1], r.y >= 0);
                assertTrue(r.width <= size[0]);
                assertTrue(r.height <= size[1]);
            }
        }
    }

    @Test
    public void resizeAndMoveAreClamped() {
        WindowGeometry.Rect r = WindowGeometry.clampResize(-50, -40, 4000, 5000, 720, 1600, 1f);
        assertEquals(0, r.x);
        assertEquals(0, r.y);
        assertEquals(720, r.width);
        assertEquals(1520, r.height);

        WindowGeometry.Rect moved = WindowGeometry.clampMove(-999, -50, 500, 500, 720, 1600, 1f);
        assertTrue(moved.x >= -452);
        assertEquals(0, moved.y);
    }

    @Test
    public void compactHeaderUses240dpThreshold() {
        assertTrue(WindowGeometry.shouldHideHeaderText(239, 1f));
        assertTrue(!WindowGeometry.shouldHideHeaderText(240, 1f));
        assertTrue(WindowGeometry.shouldHideHeaderText(479, 2f));
    }
}
