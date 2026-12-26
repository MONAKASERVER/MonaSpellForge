package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentRandomTest {
  @Test
  void everyEquipmentKindIsReachableWithOneUniformBound() {
    var kinds = SpellEquipmentService.Kind.values();
    assertEquals(net.monacraft.spellforge.equipment.EquipmentDefinitions.all().size(), kinds.length);
    for (int i = 0; i < kinds.length; i++) {
      final int index = i;
      var random =
          new Random() {
            @Override
            public int nextInt(int bound) {
              assertEquals(kinds.length, bound);
              return index;
            }
          };
      assertEquals(kinds[i], SpellEquipmentService.Kind.random(random));
    }
  }
}
