package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ReadableTextTest {
  @Test
  void longJapaneseTextIsNeverShortened() {
    String text = "入力端子への複数の配線があります → 余分な配線を削除してください。".repeat(40);
    var lines = ReadableText.wrap(text, 20, String::length);
    assertEquals(text, String.join("", lines));
    assertTrue(lines.stream().allMatch(s -> s.length() <= 20));
    assertFalse(lines.stream().anyMatch(s -> s.contains("…")));
  }

  @Test
  void retainsNewlinesBlankRowsAndUnicodeCodePoints() {
    String text = "先頭😀末尾\n\n最終行🔚";
    var lines = ReadableText.wrap(text, 2, s -> s.codePointCount(0, s.length()));
    assertEquals(text.replace("\n", ""), String.join("", lines));
    assertTrue(lines.contains(""));
    assertTrue(
        lines.stream().noneMatch(s -> !s.isEmpty() && Character.isLowSurrogate(s.charAt(0))));
  }

  @Test
  void hoverOccupiesOnlyPartOfTheViewport() {
    for (int w : new int[] {320, 426, 640, 854, 1280}) {
      assertTrue(ReadableText.hoverWidth(w) <= w * .43);
      assertTrue(ReadableText.hoverWidth(w) <= 220);
    }
    for (int h : new int[] {240, 360, 720}) assertTrue(ReadableText.hoverRows(h) <= 5);
  }
}
