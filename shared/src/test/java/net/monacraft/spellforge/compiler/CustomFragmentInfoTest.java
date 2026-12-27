package net.monacraft.spellforge.compiler;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class CustomFragmentInfoTest {
  @Test
  void reportsSourcePowerAndDiscountedManaRatherThanCatalogPlaceholder() {
    var r = StarterCircuitTemplates.ALL.getFirst();
    var c =
        StarterCircuitTemplates.create(
            r,
            UUID.randomUUID(),
            r.fragments().stream().map(id -> new OwnedFragment(UUID.randomUUID(), id, 1)).toList());
    var compiled = new CircuitCompiler(FragmentCatalog.defaults()).compile(c);
    var info = CustomFragmentInfo.from("original", "effect", 1, c, compiled, false);
    assertTrue(info.power() > 1);
    assertEquals(SpellMetrics.calculate(compiled.spell()).attackPower(), info.power());
    assertEquals(CompressionRules.discounted(compiled.spell().manaCost()), info.mana());
    assertEquals(compiled.spell().runtimeCost(), info.runtimeCost());
    assertTrue(info.lines().stream().anyMatch(s -> s.contains("威力目安")));
  }

  @Test
  void genericCustomDefinitionDoesNotInventOnePowerNineMana() {
    var lines = FragmentDetails.lines(FragmentCatalog.defaults().get("CUSTOM_FRAGMENT"), 1, true);
    assertTrue(lines.stream().anyMatch(s -> s.contains("個体情報")));
    assertFalse(lines.stream().anyMatch(s -> s.contains("消費MP 9")));
  }
}
