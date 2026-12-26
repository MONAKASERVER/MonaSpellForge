package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class BedrockCircuitPresentationTest {
  @Test
  void nativeListExcludesWireAndInspectorPayloadsWithoutChangingActions() {
    var indexes = BedrockCircuitPresentation.listIndexes();
    assertEquals(37, indexes.size());
    assertEquals(37, new HashSet<>(indexes).size());
    assertFalse(indexes.contains(25));
    assertFalse(indexes.contains(26));
    assertEquals(0, indexes.getFirst());
    assertEquals(38, indexes.getLast());
    for (int slot = 0; slot < 25; slot++) assertEquals(slot, indexes.get(slot));
    for (int action = 0; action < 12; action++) assertEquals(27 + action, indexes.get(25 + action));
  }

  @Test
  void compactSummaryShowsSaveStateAndCurrentModeInTwoLines() {
    var c = Circuit.empty(UUID.randomUUID());
    assertTrue(BedrockCircuitPresentation.summary(c, true, null, false, false).startsWith("未保存"));
    assertTrue(BedrockCircuitPresentation.summary(c, false, null, true, false).contains("移動先"));
    assertTrue(BedrockCircuitPresentation.summary(c, false, null, false, true).contains("接続先"));
    assertEquals(
        2, BedrockCircuitPresentation.summary(c, false, null, false, false).lines().count());
  }

  @Test
  void switchingInputModesDoesNotChangeDraftOrHistory() {
    var c = Circuit.empty(UUID.randomUUID());
    var w = new BedrockCircuitWorkspace(c);
    w.change(
        new Circuit(
            c.circuitId(),
            c.ownerId(),
            "変更",
            c.revision(),
            c.schemaVersion(),
            c.nodes(),
            c.edges(),
            c.createdAt(),
            c.updatedAt()));
    w.listMode = true;
    w.cancel();
    w.listMode = false;
    w.cancel();
    assertTrue(w.dirty());
    assertEquals(1, w.undoCount());
    assertEquals("変更", w.circuit().name());
    w.undo();
    assertEquals(c, w.circuit());
  }

  @Test
  void choosingRestrictionsAppendsAndNormalizesInsteadOfDiscardingExistingEntries() {
    assertEquals("FIRE,ICE", BedrockCircuitPresentation.choiceValue("restricted", " FIRE ", "ICE"));
    assertEquals(
        "FIRE,ICE", BedrockCircuitPresentation.choiceValue("restricted", "FIRE, ICE", "ICE"));
    assertEquals("FIRE", BedrockCircuitPresentation.choiceValue("restricted", "", "FIRE"));
    assertEquals("follow", BedrockCircuitPresentation.choiceValue("command", "attack", "follow"));
  }
}
