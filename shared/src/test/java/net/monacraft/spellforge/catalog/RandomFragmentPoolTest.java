package net.monacraft.spellforge.catalog;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RandomFragmentPoolTest {
  @Test void everyTierAndLevelExcludesXmonaMacrosAndOperators() {
    var catalog=FragmentCatalog.defaults();
    for(String tier:List.of("COMMON","UNCOMMON","RARE","EPIC","LEGENDARY"))
      for(int level=1;level<=5;level++)for(var definition:RandomFragmentPool.candidates(catalog,tier,level)) {
        assertFalse(FragmentCatalog.XMONA_TIER2_IDS.contains(definition.id()),definition.id());
        assertFalse(ExpansionCatalog.operatorOnly(definition.id()),definition.id());
        assertNotEquals("CUSTOM_FRAGMENT",definition.id());
        assertEquals(tier,definition.rarity());assertTrue(definition.maxLevel()>=level);
      }
    assertFalse(RandomFragmentPool.candidates(catalog,"legendary",5).isEmpty());
    assertNotNull(catalog.get("ABSOLUTE_ZERO"),"manual issuance and existing spells remain available");
  }
  @Test void rarityOverridesCannotPutXmonaBackInTheRewardPool() {
    var catalog=FragmentCatalog.defaults().withRarities(Map.of("ABSOLUTE_ZERO","COMMON","CORE_OVERDRIVE","RARE"));
    assertFalse(RandomFragmentPool.candidates(catalog,"COMMON",1).stream().anyMatch(d->d.id().equals("ABSOLUTE_ZERO")));
    assertFalse(RandomFragmentPool.candidates(catalog,"RARE",1).stream().anyMatch(d->d.id().equals("CORE_OVERDRIVE")));
  }
  @Test void invalidRequestsHaveNoRewards(){var c=FragmentCatalog.defaults();assertTrue(RandomFragmentPool.candidates(c,null,1).isEmpty());assertTrue(RandomFragmentPool.candidates(c,"COMMON",0).isEmpty());assertTrue(RandomFragmentPool.candidates(c,"COMMON",6).isEmpty());}
}
