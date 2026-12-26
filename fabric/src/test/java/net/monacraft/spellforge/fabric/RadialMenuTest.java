package net.monacraft.spellforge.fabric;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RadialMenuTest {
    @Test void everySpellIsSelectableAndCenterDoesNotChangeSelection() {
        for (int count = 1; count <= 18; count++) {
            for (int i = 0; i < count; i++) {
                double angle = RadialMenuGeometry.angle(i, count);
                assertEquals(i, RadialMenuGeometry.index(300 + Math.cos(angle) * 84, 200 + Math.sin(angle) * 84, 300, 200, 108, count));
            }
            assertEquals(-1, RadialMenuGeometry.index(300, 200, 300, 200, 108, count));
            assertEquals(-1, RadialMenuGeometry.index(500, 200, 300, 200, 108, count));
        }
    }
    @Test void ringHasTransparentGapAndNoSquareCenterOrOpaquePie() {
        assertEquals(0, RingRasterizer.sample(.9, .9, 2, 0));
        assertEquals(0, RingRasterizer.sample(0, -.57, 2, 0));
        assertEquals(0, RingRasterizer.sample(.8, 0, 2, 0));
        assertNotEquals(RingRasterizer.sample(0, -.8, 2, 0), RingRasterizer.sample(0, -.8, 2, 1));
        assertTrue((RingRasterizer.sample(0, .8, 2, 0) >>> 24) < 220);
        int[] pixels = RingRasterizer.render(96, 5, 2);
        assertEquals(96 * 96, pixels.length); assertEquals(0, pixels[0]);
        assertNotEquals(0, pixels[48 * 96 + 48]);
    }
    @Test void ringFitsNormalAndSmallWindows() {
        for (int height : new int[]{240, 320, 400, 540, 1080}) assertTrue(RadialMenuGeometry.radius(640, height) * 2 + 36 < height);
    }
}
