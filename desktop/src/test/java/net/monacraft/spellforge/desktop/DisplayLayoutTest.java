package net.monacraft.spellforge.desktop;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Rectangle;
import java.util.List;
import org.junit.jupiter.api.Test;

class DisplayLayoutTest {
  @Test
  void threeMixedMonitors() {
    var left = new Rectangle(-2560, 0, 2560, 1440);
    var main = new Rectangle(0, 0, 1920, 1080);
    var right = new Rectangle(1920, -400, 3840, 2160);
    var result = DisplayLayout.arrange(List.of(left, main, right), main);
    assertEquals(2, result.size());
    assertTrue(result.stream().anyMatch(r -> r.x < 0));
    assertTrue(result.stream().anyMatch(r -> r.x > 1920));
  }

  @Test
  void twoTileOtherScreen() {
    var a = new Rectangle(0, 0, 1920, 1080);
    var b = new Rectangle(1920, 0, 1920, 1080);
    var r = DisplayLayout.arrange(List.of(a, b), a);
    assertTrue(r.stream().allMatch(b::contains));
    assertFalse(r.get(0).intersects(r.get(1)));
  }

  @Test
  void singleAndFourStillTwoWindows() {
    var r = new Rectangle(0, 0, 1920, 1080);
    assertEquals(2, DisplayLayout.arrange(List.of(r), r).size());
    assertEquals(
        2,
        DisplayLayout.arrange(
                List.of(
                    r,
                    new Rectangle(-1920, 0, 1920, 1080),
                    new Rectangle(1920, 0, 1920, 1080),
                    new Rectangle(3840, 0, 1920, 1080)),
                r)
            .size());
  }

  @Test
  void unplugAndOversizeRestore() {
    var r = new Rectangle(0, 0, 1920, 1080);
    var fallback = new Rectangle(20, 20, 800, 600);
    assertEquals(
        fallback, DisplayLayout.restore(new Rectangle(-2500, 20, 800, 600), fallback, List.of(r)));
    assertEquals(r, DisplayLayout.restore(new Rectangle(0, 0, 4000, 3000), fallback, List.of(r)));
  }
}
