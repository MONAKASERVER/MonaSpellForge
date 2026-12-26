package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;

class BedrockCircuitWorkspaceTest {
  private final FragmentDefinition definition =
      new FragmentDefinition(
          "TEST_NODE",
          Category.LOGIC,
          1,
          List.of(
              new PortDefinition("out", PortType.EXEC, Direction.OUTPUT, Multiplicity.MANY),
              new PortDefinition("in", PortType.EXEC, Direction.INPUT, Multiplicity.ONE),
              new PortDefinition("number", PortType.NUMBER, Direction.INPUT, Multiplicity.ONE)),
          Map.of(1, new LevelParameters(1, 1, 1, 1, 1)),
          "COMMON",
          "STONE",
          "");

  CircuitNode node(int slot) {
    return new CircuitNode(
        UUID.randomUUID(), slot, UUID.randomUUID(), "TEST_NODE", 1, Map.of(), slot % 5, slot / 5);
  }

  Circuit circuit(List<CircuitNode> nodes, List<CircuitEdge> edges) {
    return Circuit.empty(UUID.randomUUID()).withContent(nodes, edges);
  }

  @Test
  void movingAndSwappingPreserveIdentityAndEdges() {
    var a = node(0);
    var b = node(8);
    var e = new CircuitEdge(UUID.randomUUID(), a.nodeId(), "out", b.nodeId(), "in");
    var w = new BedrockCircuitWorkspace(circuit(List.of(a, b), List.of(e)));
    w.selected = a.nodeId();
    w.move(8);
    assertEquals(8, w.selected().slotIndex());
    assertEquals(a.fragmentInstanceId(), w.selected().fragmentInstanceId());
    assertEquals(0, w.circuit().nodes().get(1).slotIndex());
    assertEquals(List.of(e), w.circuit().edges());
    assertTrue(w.dirty());
    w.undo();
    assertEquals(0, w.selected().slotIndex());
    assertFalse(w.dirty());
    w.redo();
    assertEquals(8, w.selected().slotIndex());
  }

  @Test
  void removingAndUndoDoNotLoseEmbeddedReferences() {
    var a = node(0);
    var b = node(1);
    var e = new CircuitEdge(UUID.randomUUID(), a.nodeId(), "out", b.nodeId(), "in");
    var original = circuit(List.of(a, b), List.of(e));
    var w = new BedrockCircuitWorkspace(original);
    w.selected = a.nodeId();
    w.removeSelected();
    assertEquals(List.of(b), w.circuit().nodes());
    assertTrue(w.circuit().edges().isEmpty());
    w.undo();
    assertEquals(original, w.circuit());
  }

  @Test
  void rejectsWrongTypeDuplicatesOccupiedInputAndCycles() {
    var a = node(0);
    var b = node(1);
    var c = node(2);
    var w = new BedrockCircuitWorkspace(circuit(List.of(a, b, c), List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () -> w.connect(a.nodeId(), "out", b.nodeId(), "number", id -> definition));
    w.connect(a.nodeId(), "out", b.nodeId(), "in", id -> definition);
    assertThrows(
        IllegalArgumentException.class,
        () -> w.connect(a.nodeId(), "out", b.nodeId(), "in", id -> definition));
    assertThrows(
        IllegalArgumentException.class,
        () -> w.connect(c.nodeId(), "out", b.nodeId(), "in", id -> definition));
    assertThrows(
        IllegalArgumentException.class,
        () -> w.connect(b.nodeId(), "out", a.nodeId(), "in", id -> definition));
    assertEquals(1, w.circuit().edges().size());
  }

  @Test
  void boundedUndoHistoryAndCheckpointKeepSaveRevision() {
    var a = node(0);
    var w = new BedrockCircuitWorkspace(circuit(List.of(a), List.of()));
    w.selected = a.nodeId();
    for (int i = 0; i < 30; i++) w.move((i + 1) % 25);
    assertEquals(20, w.undoCount());
    var c = w.circuit();
    var saved =
        new Circuit(
            c.circuitId(),
            c.ownerId(),
            c.name(),
            12,
            c.schemaVersion(),
            c.nodes(),
            c.edges(),
            c.createdAt(),
            c.updatedAt());
    w.checkpoint(saved);
    w.undo();
    assertEquals(12, w.circuit().revision());
    assertFalse(w.dirty());
    assertEquals(0, w.undoCount());
    assertThrows(IllegalArgumentException.class, () -> w.change(Circuit.empty(UUID.randomUUID())));
  }

  @Test
  void allGridRoutesStayWithinFiniteTokenVocabulary() {
    for (int from = 0; from < 25; from++)
      for (int to = 0; to < 25; to++) {
        if (from == to) continue;
        var a = node(from);
        var b = node(to);
        var e = new CircuitEdge(UUID.randomUUID(), a.nodeId(), "out", b.nodeId(), "in");
        String text =
            BedrockCircuitWorkspace.wires(
                circuit(List.of(a, b), List.of(e)), id -> definition, a.nodeId());
        assertTrue(text.contains("|O" + from + "_2|"));
        assertTrue(text.contains("|I" + to + "_2|"));
        assertTrue(text.length() < 5000);
        for (String token : text.substring("配線状態|".length()).split("\\|")) {
          assertTrue(
              token.matches(
                  "[IO](?:[0-9]|1[0-9]|2[0-4])_[012]|H[0-4]_[0-5]_[012]|V[0-5]_[0-9]_[012]"),
              token);
        }
      }
  }

  @Test
  void staleRedoIsDiscardedOnNewEdit() {
    var a = node(0);
    var w = new BedrockCircuitWorkspace(circuit(List.of(a), List.of()));
    w.selected = a.nodeId();
    w.move(1);
    w.move(2);
    w.undo();
    assertEquals(1, w.redoCount());
    w.move(3);
    assertEquals(0, w.redoCount());
    w.redo();
    assertEquals(3, w.selected().slotIndex());
  }
}
