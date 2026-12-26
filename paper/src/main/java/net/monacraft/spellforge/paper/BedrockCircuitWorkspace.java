package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Editor-only state. Never manufactures fragments or bypasses authoritative saves. */
final class BedrockCircuitWorkspace {
  static final int CELLS = 25, WIRES = 25, INSPECTOR = 26, ACTIONS = 27, BUTTONS = 39;
  private Circuit circuit;
  private Circuit baseline;
  private final Deque<Circuit> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
  UUID selected;
  int cursor;
  boolean moving;
  boolean listMode;
  String output;
  String search = "";
  Category category;

  BedrockCircuitWorkspace(Circuit circuit) {
    this.circuit = circuit;
    baseline = circuit;
  }

  Circuit circuit() {
    return circuit;
  }

  boolean dirty() {
    return !circuit.name().equals(baseline.name())
        || !circuit.nodes().equals(baseline.nodes())
        || !circuit.edges().equals(baseline.edges());
  }

  CircuitNode selected() {
    return circuit.nodes().stream()
        .filter(n -> n.nodeId().equals(selected))
        .findFirst()
        .orElse(null);
  }

  void change(Circuit next) {
    if (!next.ownerId().equals(circuit.ownerId())
        || !next.circuitId().equals(circuit.circuitId())
        || next.revision() != circuit.revision()) throw new IllegalArgumentException("別の回路です");
    undo.addLast(circuit);
    while (undo.size() > 20) undo.removeFirst();
    redo.clear();
    circuit = next;
    cleanSelection();
  }

  void checkpoint(Circuit saved) {
    if (!saved.ownerId().equals(circuit.ownerId())
        || !saved.circuitId().equals(circuit.circuitId()))
      throw new IllegalArgumentException("別の回路です");
    circuit = saved;
    baseline = saved;
    undo.clear();
    redo.clear();
    cleanSelection();
  }

  void undo() {
    if (!undo.isEmpty()) {
      redo.addLast(circuit);
      circuit = undo.removeLast();
      cleanSelection();
    }
  }

  void redo() {
    if (!redo.isEmpty()) {
      undo.addLast(circuit);
      circuit = redo.removeLast();
      cleanSelection();
    }
  }

  int undoCount() {
    return undo.size();
  }

  int redoCount() {
    return redo.size();
  }

  void cancel() {
    moving = false;
    output = null;
  }

  private void cleanSelection() {
    cancel();
    if (selected() == null) selected = null;
    else cursor = selected().slotIndex();
  }

  void move(int slot) {
    if (slot < 0 || slot >= 25 || selected() == null)
      throw new IllegalArgumentException("移動先が不正です");
    var from = selected();
    int old = from.slotIndex();
    var nodes =
        circuit.nodes().stream()
            .map(n ->
                n.nodeId().equals(from.nodeId())
                    ? at(n, slot)
                    : n.slotIndex() == slot ? at(n, old) : n)
            .toList();
    change(circuit.withContent(nodes, circuit.edges()));
  }

  private static CircuitNode at(CircuitNode n, int slot) {
    return new CircuitNode(
        n.nodeId(),
        slot,
        n.fragmentInstanceId(),
        n.fragmentId(),
        n.level(),
        n.parameters(),
        slot % 5,
        slot / 5);
  }

  void removeSelected() {
    var n = selected();
    if (n == null) return;
    change(
        circuit.withContent(
            circuit.nodes().stream().filter(x -> !x.nodeId().equals(n.nodeId())).toList(),
            circuit.edges().stream()
                .filter(e ->
                    !e.sourceNodeId().equals(n.nodeId()) && !e.targetNodeId().equals(n.nodeId()))
                .toList()));
  }

  void connect(
      UUID from,
      String outId,
      UUID to,
      String inId,
      java.util.function.Function<String, FragmentDefinition> definitions) {
    var a = circuit.nodes().stream().filter(n -> n.nodeId().equals(from)).findFirst().orElseThrow();
    var b = circuit.nodes().stream().filter(n -> n.nodeId().equals(to)).findFirst().orElseThrow();
    var out = definitions.apply(a.fragmentId()).port(outId);
    var in = definitions.apply(b.fragmentId()).port(inId);
    if (from.equals(to)
        || out == null
        || in == null
        || out.direction() != Direction.OUTPUT
        || in.direction() != Direction.INPUT
        || out.type() != in.type()) throw new IllegalArgumentException("接続できない端子です");
    if (circuit.edges().size() >= 64) throw new IllegalArgumentException("配線は64本までです");
    if (circuit.edges().stream()
        .anyMatch(e ->
            e.sourceNodeId().equals(from)
                && e.sourcePortId().equals(outId)
                && e.targetNodeId().equals(to)
                && e.targetPortId().equals(inId))) throw new IllegalArgumentException("接続済みです");
    if (in.multiplicity() != Multiplicity.MANY
        && circuit.edges().stream()
            .anyMatch(e -> e.targetNodeId().equals(to) && e.targetPortId().equals(inId)))
      throw new IllegalArgumentException("入力端子は使用済みです。先に配線を外してください");
    var pending = new ArrayDeque<UUID>();
    var seen = new HashSet<UUID>();
    pending.add(to);
    while (!pending.isEmpty()) {
      var id = pending.removeFirst();
      if (id.equals(from)) throw new IllegalArgumentException("循環配線は作れません");
      if (seen.add(id))
        for (var e : circuit.edges())
          if (e.sourceNodeId().equals(id)) pending.add(e.targetNodeId());
    }
    var edges = new ArrayList<>(circuit.edges());
    edges.add(new CircuitEdge(UUID.randomUUID(), from, outId, to, inId));
    change(circuit.withContent(circuit.nodes(), edges));
  }

  static String wires(
      Circuit c,
      java.util.function.Function<String, FragmentDefinition> definitions,
      UUID selected) {
    Map<UUID, CircuitNode> nodes = new HashMap<>();
    for (var n : c.nodes()) if (n.slotIndex() >= 0 && n.slotIndex() < 25) nodes.put(n.nodeId(), n);
    var tokens = new TreeSet<String>();
    for (var e : c.edges()) {
      var a = nodes.get(e.sourceNodeId());
      var b = nodes.get(e.targetNodeId());
      if (a == null || b == null) continue;
      var d = definitions.apply(a.fragmentId());
      var port = d == null ? null : d.port(e.sourcePortId());
      if (port == null) continue;
      int color =
          selected != null && (a.nodeId().equals(selected) || b.nodeId().equals(selected))
              ? 2
              : port.type() == PortType.EXEC ? 0 : 1;
      int ar = a.slotIndex() / 5,
          ac = a.slotIndex() % 5,
          br = b.slotIndex() / 5,
          bc = b.slotIndex() % 5;
      int lane = 2 * (Math.min(ar, br) + 1), ay = 2 * ar + 1, by = 2 * br + 1;
      tokens.add("O" + a.slotIndex() + "_" + color);
      tokens.add("I" + b.slotIndex() + "_" + color);
      for (int y = Math.min(ay, lane); y < Math.max(ay, lane); y++)
        tokens.add("V" + (ac + 1) + "_" + y + "_" + color);
      for (int x = Math.min(ac + 1, bc); x < Math.max(ac + 1, bc); x++)
        tokens.add("H" + x + "_" + (lane / 2) + "_" + color);
      for (int y = Math.min(by, lane); y < Math.max(by, lane); y++)
        tokens.add("V" + bc + "_" + y + "_" + color);
    }
    return "配線状態|" + String.join("|", tokens) + "|";
  }
}
