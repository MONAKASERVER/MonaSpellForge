package net.monacraft.spellforge.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class ParameterSuggestionsTest {
  CircuitNode node(String id) {
    return new CircuitNode(UUID.randomUUID(), 0, UUID.randomUUID(), id, 1, Map.of(), 0, 0);
  }

  List<ParameterSuggestions.Option> options(String key) {
    return ParameterSuggestions.options(
        node("SUMMON_BEHAVIOR"), key, ParameterSuggestions.References.empty());
  }

  @Test
  void runtimeEnumsHaveLabelsAndFilterByEnglishOrJapanese() {
    assertEquals(
        List.of("follow", "attack", "defend"),
        options("command").stream().map(ParameterSuggestions.Option::value).toList());
    assertEquals(
        "follow",
        ParameterSuggestions.matching("command", "FO", 2, options("command")).getFirst().value());
    assertEquals(
        "follow",
        ParameterSuggestions.matching("command", "追従", 2, options("command")).getFirst().value());
    assertEquals(
        List.of("always", "owner_low_hp", "enemy_nearby"),
        options("condition").stream().map(ParameterSuggestions.Option::value).toList());
  }

  @Test
  void numericCandidatesPassExistingValidation() {
    for (String key :
        List.of(
            "duration",
            "upkeep",
            "radius",
            "threshold",
            "cooldown",
            "seconds",
            "count",
            "number_in"))
      for (var option : options(key)) {
        var n = node("SUMMON_BEHAVIOR");
        var edited =
            new CircuitNode(
                n.nodeId(),
                0,
                n.fragmentInstanceId(),
                n.fragmentId(),
                1,
                Map.of(key, option.value()),
                0,
                0);
        assertNull(ExpansionParameters.validate(edited), key + "=" + option.value());
      }
  }

  @Test
  void savedSpellNamesCompleteToActualOwnedUuid() {
    String uuid = UUID.randomUUID().toString();
    var refs =
        new ParameterSuggestions.References(Map.of(uuid, "雷の護衛"), Map.of(), Map.of(), Map.of());
    var opts = ParameterSuggestions.options(node("SUMMON_ON_END"), "end_spell_uuid", refs);
    assertEquals(
        uuid, ParameterSuggestions.matching("end_spell_uuid", "雷", 1, opts).getFirst().value());
    assertTrue(
        ParameterSuggestions.options(
                node("SUMMON_ON_END"), "end_spell_uuid", ParameterSuggestions.References.empty())
            .isEmpty());
    assertTrue(
        ParameterSuggestions.options(node("ADMIN_INTERRUPT"), "uuid", refs).isEmpty(),
        "never suggest saved circuit UUIDs as active-cast UUIDs");
  }

  @Test
  void commaCompletionReplacesOnlyCursorTokenAndPreservesSuffix() {
    var replaced =
        ParameterSuggestions.replace("restricted", "FIRE, PROJ,TARGET", 10, "PROJECTILE");
    assertEquals("FIRE,PROJECTILE,TARGET", replaced.text());
    assertEquals("FIRE,PROJECTILE".length(), replaced.cursor());
    assertTrue(
        ParameterSuggestions.matching("restricted", " FIRE, ", 7, options("restricted")).stream()
            .noneMatch(o -> o.value().equals("FIRE")));
    assertDoesNotThrow(
        () -> ParameterSuggestions.matching("restricted", ",", 0, options("restricted")));
  }

  @Test
  void controlFragmentsExposeOnlyConsumedSettings() {
    assertEquals(List.of("end_spell_uuid"), ExpansionParameters.keys("SUMMON_ON_END"));
    assertEquals(List.of("spell_uuid"), ExpansionParameters.keys("SUMMON_CAST"));
    assertEquals(
        List.of("command", "condition", "threshold"), ExpansionParameters.keys("SUMMON_BEHAVIOR"));
    assertTrue(ExpansionParameters.keys("SUMMON_LINK").isEmpty());
  }
}
