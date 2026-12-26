package net.monacraft.spellforge.compiler;

import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Derived casts can never recursively create more constructs or schedule another periodic tree. */
public final class DerivedCircuit {
  public static Circuit withoutCreation(Circuit source, CompiledSpell compiled) {
    var nodes = new ArrayList<>(compiled.executionOrder());
    var edges = new ArrayList<>(compiled.edges());
    for (CircuitNode n : List.copyOf(nodes))
      if (ExpansionCatalog.ids(Category.SHAPE).contains(n.fragmentId())
          || n.fragmentId().startsWith("SUMMON_")
          || Set.of(
                  "PERIODIC_SIGNAL",
                  "AUTOMATION",
                  "REPEAT",
                  "PHANTOM_COPY",
                  "DELAY",
                  "TIMER",
                  "CALL",
                  "PARALLEL",
                  "DESUMMON",
                  "DISASSEMBLE",
                  "ADMIN_INTERRUPT")
              .contains(n.fragmentId())) {
        var incoming =
            edges.stream()
                .filter(
                    e -> e.targetNodeId().equals(n.nodeId()) && e.targetPortId().equals("exec_in"))
                .toList();
        var outgoing =
            edges.stream()
                .filter(
                    e -> e.sourceNodeId().equals(n.nodeId()) && e.sourcePortId().equals("exec_out"))
                .toList();
        edges.removeIf(
            e -> e.targetNodeId().equals(n.nodeId()) || e.sourceNodeId().equals(n.nodeId()));
        nodes.remove(n);
        for (var in : incoming)
          for (var out : outgoing)
            edges.add(
                new CircuitEdge(
                    UUID.randomUUID(),
                    in.sourceNodeId(),
                    in.sourcePortId(),
                    out.targetNodeId(),
                    out.targetPortId()));
      }
    if (nodes.stream()
        .noneMatch(n ->
            compiled.resolvedDefinitions().containsKey(n.nodeId())
                && compiled.resolvedDefinitions().get(n.nodeId()).category() == Category.TRIGGER)) {
      CircuitNode trigger =
          new CircuitNode(
              UUID.randomUUID(), nodes.size(), UUID.randomUUID(), "RIGHT_CLICK", 1, Map.of(), 0, 0);
      for (CircuitNode n : List.copyOf(nodes)) {
        var definition = compiled.resolvedDefinitions().get(n.nodeId());
        if (definition != null
            && definition.port("exec_in") != null
            && edges.stream()
                .noneMatch(
                    e -> e.targetNodeId().equals(n.nodeId()) && e.targetPortId().equals("exec_in")))
          edges.add(
              new CircuitEdge(
                  UUID.randomUUID(), trigger.nodeId(), "exec_out", n.nodeId(), "exec_in"));
      }
      nodes.add(trigger);
    }
    if (nodes.stream().noneMatch(n -> FragmentCatalog.SHAPES.contains(n.fragmentId()))) {
      CircuitNode trigger =
          nodes.stream()
              .filter(n ->
                  (n.fragmentId().equals("RIGHT_CLICK")
                      || compiled.resolvedDefinitions().containsKey(n.nodeId())
                          && compiled.resolvedDefinitions().get(n.nodeId()).category()
                              == Category.TRIGGER))
              .findFirst()
              .orElse(null);
      CircuitNode element =
          nodes.stream()
              .filter(n ->
                  (compiled.resolvedDefinitions().containsKey(n.nodeId())
                      && compiled.resolvedDefinitions().get(n.nodeId()).category()
                          == Category.ELEMENT))
              .findFirst()
              .orElse(null);
      if (trigger != null && element != null) {
        CircuitNode shape =
            new CircuitNode(
                UUID.randomUUID(), nodes.size(), UUID.randomUUID(), "BURST", 1, Map.of(), 0, 0);
        nodes.add(shape);
        edges.add(
            new CircuitEdge(
                UUID.randomUUID(), trigger.nodeId(), "exec_out", shape.nodeId(), "exec_in"));
        edges.add(
            new CircuitEdge(
                UUID.randomUUID(), element.nodeId(), "element", shape.nodeId(), "element"));
      }
    }
    List<CircuitNode> indexed = new ArrayList<>();
    for (var n : nodes)
      indexed.add(
          new CircuitNode(
              n.nodeId(),
              indexed.size(),
              n.fragmentInstanceId(),
              n.fragmentId(),
              n.level(),
              n.parameters(),
              n.uiX(),
              n.uiY()));
    return source.withContent(indexed, edges);
  }

  private DerivedCircuit() {}
}
