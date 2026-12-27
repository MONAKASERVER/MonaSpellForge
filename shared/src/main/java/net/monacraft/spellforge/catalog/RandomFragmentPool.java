package net.monacraft.spellforge.catalog;

import java.util.Comparator;
import java.util.List;
import net.monacraft.spellforge.model.SpellModel.FragmentDefinition;

/** Public gacha rewards. Manual issuance and existing circuits keep their full catalog. */
public final class RandomFragmentPool {
  public static List<FragmentDefinition> candidates(
      FragmentCatalog catalog, String tier, int level) {
    if (tier == null || level < 1 || level > 5) return List.of();
    return catalog.all().stream()
        .filter(definition -> !FragmentCatalog.XMONA_TIER2_IDS.contains(definition.id()))
        .filter(definition -> !definition.id().equals("CUSTOM_FRAGMENT"))
        .filter(definition -> !definition.id().equals("TRUE_DAMAGE"))
        .filter(definition -> !ExpansionCatalog.operatorOnly(definition.id()))
        .filter(definition -> definition.rarity().equalsIgnoreCase(tier.strip()))
        .filter(definition -> level <= definition.maxLevel())
        .sorted(Comparator.comparing(FragmentDefinition::id))
        .toList();
  }

  private RandomFragmentPool() {}
}
