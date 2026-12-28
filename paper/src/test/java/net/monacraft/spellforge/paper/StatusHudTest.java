package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class StatusHudTest {
  @Test
  void rendersRequestedColorsAndSelectedSpell() {
    Component line =
        StatusHud.line(18.5, 40, 70, 100, Component.text("選択魔術: 炎弾", NamedTextColor.AQUA), null);
    assertEquals(
        "HP: 18.5/40 | MP: 70/100 | 選択魔術: 炎弾",
        PlainTextComponentSerializer.plainText().serialize(line));
    assertEquals(
        "&cHP: 18.5/40&8 | &9MP: 70/100&8 | &b選択魔術: 炎弾",
        LegacyComponentSerializer.legacyAmpersand().serialize(line));
  }

  @Test
  void ordinaryItemsKeepOnlyVitalsAndObservationIsPreserved() {
    assertEquals(
        "HP: 20/20 | MP: 0/100",
        PlainTextComponentSerializer.plainText()
            .serialize(StatusHud.line(20, 20, 0, 100, null, null)));
    assertTrue(
        PlainTextComponentSerializer.plainText()
            .serialize(
                StatusHud.line(
                    20, 20, 100, 100, Component.text("選択魔術: 未登録"), Component.text("観測: Zombie")))
            .endsWith("選択魔術: 未登録 | 観測: Zombie"));
  }

  @Test
  void preservesLiveHudModesAndAliases() {
    assertEquals(StatusHud.HudMode.SIDEBAR, StatusHud.HudMode.parse("sb"));
    assertEquals(StatusHud.HudMode.BOSSBAR, StatusHud.HudMode.parse("bossbar"));
    assertEquals(StatusHud.HudMode.ACTIONBAR, StatusHud.HudMode.parse("actionbar"));
    assertEquals(StatusHud.HudMode.OFF, StatusHud.HudMode.parse("非表示"));
    assertNull(StatusHud.HudMode.parse("invalid"));
    assertNull(StatusHud.HudMode.parse(null));
  }
}
