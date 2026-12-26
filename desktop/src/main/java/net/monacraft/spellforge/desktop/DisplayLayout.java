package net.monacraft.spellforge.desktop;

import java.awt.Rectangle;
import java.util.*;
import java.util.List;

/** Pure geometry in desktop logical coordinates, including negative monitor origins. */
public final class DisplayLayout {
  public static List<Rectangle> arrange(List<Rectangle> screens, Rectangle game) {
    if (screens.isEmpty()) throw new IllegalArgumentException("No display");
    Rectangle main =
        screens.stream()
            .max(
                Comparator.comparingDouble(r -> {
                  Rectangle i = r.intersection(game);
                  return i.isEmpty() ? 0 : i.getWidth() * i.getHeight();
                }))
            .orElseThrow();
    List<Rectangle> other =
        screens.stream()
            .filter(r -> r != main)
            .sorted(
                Comparator.comparingDouble(r ->
                    Math.hypot(
                        r.getCenterX() - main.getCenterX(), r.getCenterY() - main.getCenterY())))
            .toList();
    if (other.size() >= 2) return List.of(inset(other.get(0)), inset(other.get(1)));
    Rectangle r = other.isEmpty() ? main : other.getFirst();
    int split = (int) (r.width * .6);
    return List.of(
        inset(new Rectangle(r.x, r.y, split, r.height)),
        inset(new Rectangle(r.x + split, r.y, r.width - split, r.height)));
  }

  static Rectangle inset(Rectangle r) {
    return new Rectangle(
        r.x + 8, r.y + 8, Math.max(240, r.width - 16), Math.max(240, r.height - 16));
  }

  public static Rectangle restore(Rectangle saved, Rectangle fallback, List<Rectangle> screens) {
    if (saved == null || saved.width < 240 || saved.height < 180) return new Rectangle(fallback);
    Rectangle title = new Rectangle(saved.x, saved.y, saved.width, 32);
    Rectangle screen =
        screens.stream()
            .filter(r -> {
              Rectangle i = r.intersection(title);
              return i.width >= 64 && i.height >= 16;
            })
            .findFirst()
            .orElse(null);
    if (screen == null) return new Rectangle(fallback);
    int w = Math.min(saved.width, screen.width), h = Math.min(saved.height, screen.height);
    return new Rectangle(
        Math.max(screen.x, Math.min(saved.x, screen.x + screen.width - w)),
        Math.max(screen.y, Math.min(saved.y, screen.y + screen.height - h)),
        w,
        h);
  }

  private DisplayLayout() {}
}
