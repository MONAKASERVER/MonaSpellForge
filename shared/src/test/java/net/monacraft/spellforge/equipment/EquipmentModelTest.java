package net.monacraft.spellforge.equipment;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EquipmentModelTest {
  @Test
  void talismanConditionTakesPriorityOverAnOlderMode() {
    assertEquals("OWNER", EquipmentDefinitions.talismanMode(EquipmentSettings.defaults()));
    assertEquals(
        "ENEMY",
        EquipmentDefinitions.talismanMode(EquipmentSettings.defaults().with("mode", "ENEMY")));
    assertEquals(
        "ALLY",
        EquipmentDefinitions.talismanMode(
            EquipmentSettings.defaults().with("mode", "ENEMY").with("trigger.0", "ON_ALLY_ENTER")));
  }

  @Test
  void chargeAndComboDecayKeepEquipmentTradeoffs() {
    assertEquals(0, EquipmentDynamics.charge(40, 40));
    assertEquals(1, EquipmentDynamics.charge(1000, 0));
    assertTrue(EquipmentDynamics.staff(1).power() > EquipmentDynamics.staff(0).power());
    assertTrue(EquipmentDynamics.staff(1).mana() > EquipmentDynamics.staff(0).mana());
    assertTrue(EquipmentDynamics.wand(4, 20).mana() > EquipmentDynamics.wand(4, 0).mana());
    UUID target = UUID.randomUUID();
    var combo = new EquipmentDynamics.Combo(target, 5, 1000);
    assertEquals(5, combo.remaining(3999));
    assertTrue(combo.remaining(6000) < 5);
    assertEquals(1, EquipmentDynamics.Combo.hit(combo, UUID.randomUUID(), 2000).count());
  }

  @Test
  void stageFourHasFourIndependentCircuits() {
    assertEquals(4, EquipmentDefinitions.circuits("PHILOSOPHERS_STONE", 4));
    assertEquals(5, EquipmentDefinitions.get("GRIMOIRE").circuits());
    assertEquals(28, EquipmentDefinitions.all().size());
  }

  @Test
  void sharedSocketsRespectEquipmentIdentity() {
    assertTrue(
        EquipmentDefinitions.get("STAFF")
            .compatible()
            .contains(EquipmentDefinitions.Stone.AMPLIFIER));
    assertFalse(
        EquipmentDefinitions.get("RING").compatible().contains(EquipmentDefinitions.Stone.SPELL));
    assertTrue(EquipmentDefinitions.Slot.RING_I.accepts("RING"));
    assertFalse(EquipmentDefinitions.Slot.RING_I.accepts("WAND"));
  }

  @Test
  void movingSameItemCannotDuplicateAReference() {
    String id = UUID.randomUUID().toString();
    var state =
        MagicEquipmentState.empty()
            .equip(EquipmentDefinitions.Slot.RING_I, id)
            .equip(EquipmentDefinitions.Slot.RING_II, id);
    assertEquals(Map.of(EquipmentDefinitions.Slot.RING_II, id), state.slots());
    var set = state.saveSet("探索");
    assertEquals(
        state.slots(), set.equip(EquipmentDefinitions.Slot.RING_II, null).applySet("探索").slots());
  }

  @Test
  void rejectsCorruptLinksAndUnsafeSettings() {
    String id = UUID.randomUUID().toString();
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new MagicEquipmentState(
                Map.of(EquipmentDefinitions.Slot.RING_I, id, EquipmentDefinitions.Slot.RING_II, id),
                Map.of(),
                Map.of(),
                0,
                true));
    for (String bad : List.of("NaN", "Infinity", "-1", "1000001"))
      assertThrows(
          IllegalArgumentException.class, () -> EquipmentSettings.defaults().with("reserve", bad));
    assertThrows(
        IllegalArgumentException.class,
        () -> EquipmentSettings.defaults().with("command", "op user"));
    assertThrows(
        IllegalArgumentException.class, () -> EquipmentSettings.defaults().with("chain", "1,1"));
  }

  @Test
  void settingsAreImmutableAndValidated() {
    var settings =
        EquipmentSettings.defaults()
            .with("cooldown", "2")
            .with("trigger.0", "ON_LOW_HP")
            .with("chain", "1,3");
    assertEquals(2, settings.number("cooldown", 0));
    assertThrows(
        UnsupportedOperationException.class, () -> settings.values().put("enabled", "false"));
    assertEquals("ON_LOW_HP", settings.text("trigger.0", ""));
  }
}
