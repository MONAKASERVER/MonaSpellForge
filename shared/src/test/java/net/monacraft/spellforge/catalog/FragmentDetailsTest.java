package net.monacraft.spellforge.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class FragmentDetailsTest {
  @Test
  void everyFragmentHasEffectPortsAndEveryLevelWithoutPlaceholder() {
    var catalog = FragmentCatalog.defaults();
    for (var d : catalog.all()) {
      var lines = FragmentDetails.lines(d, 1, true);
      String text = String.join("\n", lines);
      assertFalse(lines.getFirst().isBlank(), d.id());
      assertFalse(text.contains("詳細は"), d.id());
      assertFalse(text.contains("未知の魔術欠片"), d.id());
      assertTrue(text.contains("使い方:"), d.id());
      for (var p : d.ports()) assertTrue(text.contains(p.id() + " / "), d.id() + ":" + p.id());
      if(d.id().equals("CUSTOM_FRAGMENT")){assertTrue(text.contains("個体情報"));continue;}
      for (int level = 1; level <= d.maxLevel(); level++)
        assertTrue(text.contains("Lv." + level + " / 消費MP "), d.id());
    }
  }

  @Test
  void expansionsHaveDistinctExplicitEffectsAndImportantLimitations() {
    Set<String> effects = new HashSet<>();
    for (var e : ExpansionCatalog.ALL) {
      String text = FragmentPresentation.get(e.id()).description();
      assertTrue(text.length() > 35, e.id());
      assertTrue(effects.add(text), e.id());
    }
    assertTrue(FragmentPresentation.get("ON_DODGE").description().contains("外部連携"));
    assertTrue(FragmentPresentation.get("SUMMON_CLONE").description().contains("アレイ"));
    assertTrue(FragmentPresentation.get("RIPPLE").description().contains("5蓄積"));
  }

  @Test
  void wrappingPreservesUnicodeAndAllText() {
    String text = "魔術🎆の効果abc123と範囲は省略しません";
    var rows = FragmentDetails.wrap(text, 12);
    assertEquals(text, String.join("", rows));
    assertTrue(rows.size() > 1);
    for (var row : rows) assertTrue(row.codePoints().map(cp -> cp < 128 ? 1 : 2).sum() <= 12);
    assertThrows(IllegalArgumentException.class, () -> FragmentDetails.wrap(text, 0));
  }

  @Test
  void levelDetailsUseTheProvidedServerDefinition() {
    var base = FragmentCatalog.defaults().get("RIPPLE");
    var levels = new HashMap<>(base.levels());
    levels.put(2, new LevelParameters(2, 7, 9, 777, 33));
    var changed =
        new FragmentDefinition(
            base.id(),
            base.category(),
            base.maxLevel(),
            base.ports(),
            levels,
            base.rarity(),
            base.displayItem(),
            base.permission());
    var text = String.join("\n", FragmentDetails.lines(changed, 2, false));
    assertTrue(text.contains("消費MP 777 / 実行負荷 33"));
    assertFalse(text.contains("Lv.1 /"));
    assertThrows(IllegalArgumentException.class, () -> FragmentDetails.lines(base, 0, true));
  }

  @Test
  void markdownContainsEveryRegisteredId() {
    var catalog = FragmentCatalog.defaults();
    String text = FragmentDetails.markdown(catalog);
    assertEquals(210, text.lines().filter(l -> l.startsWith("## ")).count());
    for (String id : catalog.ids()) assertTrue(text.contains("`" + id + "`"));
    assertFalse(text.contains("詳細は拡張魔術ガイド"));
  }
}
