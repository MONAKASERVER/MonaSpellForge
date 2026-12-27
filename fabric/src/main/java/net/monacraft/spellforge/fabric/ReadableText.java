package net.monacraft.spellforge.fabric;

import java.util.*;
import java.util.function.ToIntFunction;

/** Lossless Unicode wrapping for full reports; compact hovers are bounded separately. */
final class ReadableText {
  static List<String> wrap(String text, int width, ToIntFunction<String> measure) {
    var lines = new ArrayList<String>();
    for (String paragraph : Objects.requireNonNullElse(text, "").split("\\R", -1)) {
      var row = new StringBuilder();
      for (int cp : paragraph.codePoints().toArray()) {
        String part = new String(Character.toChars(cp));
        if (!row.isEmpty() && measure.applyAsInt(row + part) > Math.max(1, width)) {
          lines.add(row.toString());
          row.setLength(0);
        }
        row.append(part);
      }
      lines.add(row.toString());
    }
    return List.copyOf(lines);
  }

  static int hoverWidth(int screen) {
    return Math.max(40, Math.min(220, (int) (screen * .42)));
  }

  static int hoverRows(int height) {
    return Math.max(1, Math.min(5, (Math.max(30, height / 3) - 25) / 13));
  }

  private ReadableText() {}
}
