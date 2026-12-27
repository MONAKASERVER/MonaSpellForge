package net.monacraft.spellforge.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class RandomFragmentPoolTest {
  @Test
  void everyTierAndLevelExcludesXmonaMacrosAndOperators() {
    var catalog = FragmentCatalog.defaults();
    for (String tier : List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY"))
      for (int level = 1; level <= 5; level++)
        for (var definition : RandomFragmentPool.candidates(catalog, tier, level)) {
          assertFalse(FragmentCatalog.XMONA_TIER2_IDS.contains(definition.id()), definition.id());
          assertFalse(ExpansionCatalog.operatorOnly(definition.id()), definition.id());
          assertNotEquals("CUSTOM_FRAGMENT", definition.id());
          assertNotEquals("TRUE_DAMAGE", definition.id());
          assertEquals(tier, definition.rarity());
          assertTrue(definition.maxLevel() >= level);
        }
    assertFalse(RandomFragmentPool.candidates(catalog, "legendary", 5).isEmpty());
    assertNotNull(
        catalog.get("ABSOLUTE_ZERO"), "manual issuance and existing spells remain available");
  }

  @Test
  void rarityOverridesCannotPutXmonaBackInTheRewardPool() {
    var catalog =
        FragmentCatalog.defaults()
            .withRarities(Map.of("ABSOLUTE_ZERO", "COMMON", "CORE_OVERDRIVE", "RARE"));
    assertFalse(
        RandomFragmentPool.candidates(catalog, "COMMON", 1).stream()
            .anyMatch(d -> d.id().equals("ABSOLUTE_ZERO")));
    assertFalse(
        RandomFragmentPool.candidates(catalog, "RARE", 1).stream()
            .anyMatch(d -> d.id().equals("CORE_OVERDRIVE")));
  }

  @Test
  void invalidRequestsHaveNoRewards() {
    var c = FragmentCatalog.defaults();
    assertTrue(RandomFragmentPool.candidates(c, null, 1).isEmpty());
    assertTrue(RandomFragmentPool.candidates(c, "COMMON", 0).isEmpty());
    assertTrue(RandomFragmentPool.candidates(c, "COMMON", 6).isEmpty());
  }

  @Test
  void trueDamageStaysExcludedAfterAnyRarityOverrideAtEveryLevel() {
    for (String tier : List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "SPECIAL")) {
      var catalog = FragmentCatalog.defaults().withRarities(Map.of("TRUE_DAMAGE", tier));
      assertNotNull(catalog.get("TRUE_DAMAGE"), "manual issuance must remain available");
      for (int level = 1; level <= 5; level++)
        assertTrue(
            RandomFragmentPool.candidates(catalog, tier, level).stream()
                .noneMatch(d -> d.id().equals("TRUE_DAMAGE")),
            tier + " Lv." + level);
    }
  }

  @Test
  void otherPublicRewardsKeepTheirEligibility() {
    var catalog = FragmentCatalog.defaults();
    for (String tier : List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY"))
      for (int level = 1; level <= 5; level++) {
        final int lv = level;
        var expected =
            catalog.all().stream()
                .filter(d -> !FragmentCatalog.XMONA_TIER2_IDS.contains(d.id()))
                .filter(d -> !Set.of("CUSTOM_FRAGMENT", "TRUE_DAMAGE").contains(d.id()))
                .filter(d -> !ExpansionCatalog.operatorOnly(d.id()))
                .filter(d -> d.rarity().equals(tier) && d.maxLevel() >= lv)
                .map(d -> d.id())
                .collect(java.util.stream.Collectors.toSet());
        var actual =
            RandomFragmentPool.candidates(catalog, tier, level).stream()
                .map(d -> d.id())
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(expected, actual, tier + " Lv." + level);
      }
  }
}
