package net.monacraft.spellforge.compiler;

import java.util.*;
import java.util.function.Function;
import net.monacraft.spellforge.model.SpellModel.*;

/**
 * Expands immutable macro snapshots, including EXEC boundary wiring; nested macros are rejected.
 */
public final class CustomFragmentExpander {
  private static final Set<String> TRIGGER_IDS;

  static {
    var ids = new HashSet<String>();
    for (var d : net.monacraft.spellforge.catalog.FragmentCatalog.defaults().all())
      if (d.category() == Category.TRIGGER || d.id().equals("PERIODIC_SIGNAL")) ids.add(d.id());
    TRIGGER_IDS = Set.copyOf(ids);
  }

  public static boolean isTrigger(String id){return TRIGGER_IDS.contains(id);}

  public static Circuit expand(Circuit outer, Function<CircuitNode, Circuit> resolve) {
    return expand(outer, resolve, 0, new HashSet<>());
  }

  private static Circuit expand(
      Circuit outer, Function<CircuitNode, Circuit> resolve, int depth, Set<UUID> path) {
    List<CircuitNode> nodes = new ArrayList<>(outer.nodes());
    List<CircuitEdge> edges = new ArrayList<>(outer.edges());
    for (CircuitNode macro : outer.nodes())
      if (macro.fragmentId().equals("CUSTOM_FRAGMENT")) {
        if (depth >= 1) throw new IllegalArgumentException("CUSTOM_DEPTH: カスタム欠片の入れ子はできません");
        Circuit body = Objects.requireNonNull(resolve.apply(macro), "カスタム欠片の使用許可がありません");
        CompressionRules.requireBody(body);
        if (!path.add(body.circuitId())) throw new IllegalArgumentException("CUSTOM_CYCLE: 循環参照です");
        body = expand(body, resolve, depth + 1, path);
        path.remove(body.circuitId());
        boolean privileged =
            body.nodes().stream()
                .anyMatch(n ->
                    net.monacraft.spellforge.catalog.ExpansionCatalog.operatorOnly(n.fragmentId())
                        || Boolean.parseBoolean(n.parameters().get("requires_operator")));
        List<CircuitEdge>
            before = edges.stream().filter(e -> e.targetNodeId().equals(macro.nodeId())).toList(),
            after = edges.stream().filter(e -> e.sourceNodeId().equals(macro.nodeId())).toList();
        if (before.stream().anyMatch(e -> !e.targetPortId().equals("exec_in"))
            || after.stream().anyMatch(e -> !e.sourcePortId().equals("exec_out")))
          throw new IllegalArgumentException("CUSTOM_PORT: 自作欠片の接続にはexec_in / exec_outを使ってください");
        boolean called = !before.isEmpty();
        Set<UUID> triggers = new HashSet<>();
        for (CircuitNode n : body.nodes())
          if (TRIGGER_IDS.contains(n.fragmentId())) triggers.add(n.nodeId());
        Map<UUID, UUID> ids = new HashMap<>();
        for (CircuitNode n : body.nodes())
          if (!called || !triggers.contains(n.nodeId()))
            ids.put(
                n.nodeId(),
                UUID.nameUUIDFromBytes(
                    (macro.nodeId() + ":" + n.nodeId())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Set<UUID> entries = new LinkedHashSet<>(), exits = new LinkedHashSet<>();
        for (CircuitEdge e : body.edges())
          if (triggers.contains(e.sourceNodeId()) && ids.containsKey(e.targetNodeId()))
            entries.add(e.targetNodeId());
        Set<UUID> executable = new HashSet<>(triggers);
        ArrayDeque<UUID> execQueue = new ArrayDeque<>(triggers);
        while (!execQueue.isEmpty()) {
          UUID next = execQueue.removeFirst();
          for (CircuitEdge edge : body.edges())
            if (edge.sourceNodeId().equals(next)
                && edge.sourcePortId().startsWith("exec")
                && edge.targetPortId().equals("exec_in")
                && executable.add(edge.targetNodeId())) execQueue.add(edge.targetNodeId());
        }
        for (CircuitNode n : body.nodes())
          if (ids.containsKey(n.nodeId())
              && executable.contains(n.nodeId())
              && body.edges().stream()
                  .noneMatch(e ->
                      e.sourceNodeId().equals(n.nodeId()) && e.sourcePortId().equals("exec_out")))
            exits.add(n.nodeId());
        nodes.removeIf(n -> n.nodeId().equals(macro.nodeId()));
        for (CircuitNode n : body.nodes())
          if (ids.containsKey(n.nodeId()))
            nodes.add(
                new CircuitNode(
                    ids.get(n.nodeId()),
                    nodes.size(),
                    n.fragmentInstanceId(),
                    n.fragmentId(),
                    n.level(),
                    mark(n.parameters(), privileged, macro.nodeId()),
                    n.uiX(),
                    n.uiY()));
        edges.removeIf(e ->
            e.sourceNodeId().equals(macro.nodeId()) || e.targetNodeId().equals(macro.nodeId()));
        for (CircuitEdge e : body.edges())
          if (ids.containsKey(e.sourceNodeId()) && ids.containsKey(e.targetNodeId()))
            edges.add(
                new CircuitEdge(
                    UUID.randomUUID(),
                    ids.get(e.sourceNodeId()),
                    e.sourcePortId(),
                    ids.get(e.targetNodeId()),
                    e.targetPortId()));
        for (CircuitEdge e : before)
          for (UUID entry : entries)
            edges.add(
                new CircuitEdge(
                    UUID.randomUUID(),
                    e.sourceNodeId(),
                    e.sourcePortId(),
                    ids.get(entry),
                    "exec_in"));
        List<UUID> exitNodes = exits.stream().map(ids::get).toList();
        if (exitNodes.size() > 1 && !after.isEmpty()) {
          UUID joined =
              UUID.nameUUIDFromBytes(
                  (macro.nodeId() + ":return").getBytes(java.nio.charset.StandardCharsets.UTF_8));
          nodes.add(
              new CircuitNode(
                  joined,
                  nodes.size(),
                  UUID.randomUUID(),
                  "MERGE_ALL",
                  1,
                  mark(Map.of(), privileged, macro.nodeId()),
                  0,
                  0));
          for (UUID exit : exitNodes)
            edges.add(new CircuitEdge(UUID.randomUUID(), exit, "exec_out", joined, "exec_in"));
          exitNodes = List.of(joined);
        }
        for (CircuitEdge e : after)
          for (UUID exit : exitNodes)
            edges.add(
                new CircuitEdge(
                    UUID.randomUUID(), exit, "exec_out", e.targetNodeId(), e.targetPortId()));
        if (nodes.size() > 2048 || edges.size() > 8192)
          throw new IllegalArgumentException("CUSTOM_SIZE: 展開上限を超えました");
      }
    // Re-index after replacement so compact outer slots never collide with expanded nodes.
    List<CircuitNode> indexed = new ArrayList<>();
    for (CircuitNode n : nodes)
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
    return outer.withContent(indexed, edges);
  }

  private static Map<String, String> mark(
      Map<String, String> input, boolean privileged, UUID macro) {
    var copy = new HashMap<>(input);
    copy.put(
        "macro_instance",
        macro + (input.containsKey("macro_instance") ? "/" + input.get("macro_instance") : ""));
    if (privileged) copy.put("requires_operator", "true");
    return copy;
  }

  private CustomFragmentExpander() {}
}
