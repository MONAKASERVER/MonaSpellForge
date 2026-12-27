package net.monacraft.spellforge.paper;

import java.util.*;
import java.util.function.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** EXEC interpreter for compressed circuits. Macro scopes join before returning to the caller. */
final class MacroFlowRuntime {
  private record Token(UUID node, Set<UUID> visited) {}

  private final Plugin plugin;
  private final Player player;
  private final CompiledSpell spell;
  private final Consumer<CompiledSpell> effect;
  private final Consumer<CircuitNode> control;
  private final BiConsumer<Boolean, String> completed;
  private final Consumer<BukkitTask> track;
  private final BooleanSupplier alive;
  private final Map<UUID, CircuitNode> nodes = new HashMap<>();
  private final ArrayDeque<Token> ready = new ArrayDeque<>();
  private final Map<String, Integer> pendingScopes = new HashMap<>();
  private final Map<String, Map<UUID, Token>> returns = new HashMap<>();
  private int pending, budget, steps;
  private boolean done, draining;

  MacroFlowRuntime(
      Plugin plugin,
      Player player,
      CompiledSpell spell,
      Consumer<CompiledSpell> effect,
      Consumer<CircuitNode> control,
      BiConsumer<Boolean, String> completed,
      Consumer<BukkitTask> track,
      BooleanSupplier alive) {
    this.plugin = plugin;
    this.player = player;
    this.spell = spell;
    this.effect = effect;
    this.control = control;
    this.completed = completed;
    this.track = track;
    this.alive = alive;
    budget = player.isOp() ? 1_000_000 : 512;
    for (var n : spell.executionOrder()) nodes.put(n.nodeId(), n);
  }

  void start(String trigger) {
    for (var n : spell.executionOrder())
      if ((spell.resolvedDefinitions().get(n.nodeId()).category() == Category.TRIGGER
              || n.fragmentId().equals("PERIODIC_SIGNAL"))
          && (trigger.equals("MANUAL") || n.fragmentId().equals(trigger)))
        submit(new Token(n.nodeId(), Set.of()));
    drain();
  }

  private String scope(UUID id) {
    return nodes.get(id).parameters().getOrDefault("macro_instance", "");
  }

  private List<String> scopes(String path) {
    List<String> list = new ArrayList<>();
    String current = "";
    for (String part : path.split("/")) {
      if (part.isEmpty()) continue;
      current = current.isEmpty() ? part : current + "/" + part;
      list.add(current);
    }
    return list;
  }

  private void submit(Token token) {
    pending++;
    for (String path : scopes(scope(token.node))) pendingScopes.merge(path, 1, Integer::sum);
    ready.add(token);
  }

  private void route(Token current, UUID target, Set<UUID> visited) {
    String from = scope(current.node), to = scope(target);
    if (!from.isEmpty() && !to.equals(from) && !to.startsWith(from + "/")) {
      var path = scopes(from);
      String exit = path.getLast();
      Set<UUID> outside = new HashSet<>(visited);
      outside.removeIf(id -> scope(id).equals(exit) || scope(id).startsWith(exit + "/"));
      returns
          .computeIfAbsent(exit, k -> new LinkedHashMap<>())
          .put(target, new Token(target, Set.copyOf(outside)));
    } else submit(new Token(target, Set.copyOf(visited)));
  }

  private void advance(Token token, Set<UUID> visited) {
    for (var edge : spell.edges())
      if (edge.sourceNodeId().equals(token.node)
          && edge.sourcePortId().startsWith("exec")
          && edge.targetPortId().equals("exec_in")) route(token, edge.targetNodeId(), visited);
  }

  private void finish(Token token) {
    pending--;
    var paths = scopes(scope(token.node));
    Collections.reverse(paths);
    for (String path : paths) {
      int remaining = pendingScopes.merge(path, -1, Integer::sum);
      if (remaining == 0) {
        pendingScopes.remove(path);
        var exits = returns.remove(path);
        if (exits != null)
          for (Token next : exits.values()) {
            String parent = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
            if (!parent.isEmpty()
                && !scope(next.node).equals(parent)
                && !scope(next.node).startsWith(parent + "/"))
              returns.computeIfAbsent(parent, k -> new LinkedHashMap<>()).put(next.node, next);
            else submit(next);
          }
      }
    }
  }

  private void drain() {
    if (draining || done) return;
    draining = true;
    try {
      steps = 0;
      while (!ready.isEmpty() && !done) {
        if (!player.isOnline() || !alive.getAsBoolean()) {
          stop(false, "CANCELLED");
          break;
        }
        if (++steps > 128) {
          track.accept(Bukkit.getScheduler().runTask(plugin, this::drain));
          break;
        }
        Token token = ready.removeFirst();
        CircuitNode node = nodes.get(token.node);
        if (!player.isOp() && Boolean.parseBoolean(node.parameters().get("requires_operator"))) {
          stop(false, "OP_REVOKED");
          break;
        }
        budget -=
            spell.resolvedDefinitions().get(node.nodeId()).levels().get(node.level()).runtimeCost();
        if (budget < 0) {
          stop(false, "RUNTIME_BUDGET");
          break;
        }
        Set<UUID> visited = new LinkedHashSet<>(token.visited);
        visited.add(node.nodeId());
        String id = node.fragmentId();
        if (id.equals("DELAY") || id.equals("TIMER") || id.equals("DELAYED_DETONATION")) {
          long ticks =
              (long) (Math.max(.05, Math.min(30, number(node, "seconds", node.level()))) * 20);
          track.accept(
              Bukkit.getScheduler()
                  .runTaskLater(
                      plugin,
                      () -> {
                        if (done) return;
                        try {
                          advance(token, visited);
                          finish(token);
                          drain();
                        } catch (RuntimeException e) {
                          stop(false, e.toString());
                        }
                      },
                      ticks));
          continue;
        }
        if (id.equals("IF")
            && !Boolean.parseBoolean(node.parameters().getOrDefault("condition", "true"))) {
          finish(token);
          continue;
        }
        if (spell.resolvedDefinitions().get(node.nodeId()).category() == Category.SHAPE)
          effect.accept(slice(node, visited));
        else if (id.startsWith("SUMMON_")
            || Set.of("DESUMMON", "DISASSEMBLE", "ADMIN_INTERRUPT", "SPELL_APPRAISAL").contains(id))
          control.accept(node);
        int repetitions =
            id.equals("REPEAT")
                ? Math.max(1, Math.min(8, (int) number(node, "count", node.level() + 1)))
                : 1;
        for (int i = 0; i < repetitions; i++) advance(token, visited);
        finish(token);
      }
      if (pending == 0 && !done) stop(true, "SUCCESS");
    } catch (RuntimeException failure) {
      stop(false, failure.toString());
    } finally {
      draining = false;
    }
  }

  private CompiledSpell slice(CircuitNode shape, Set<UUID> visited) {
    Set<UUID> keep = new LinkedHashSet<>(visited);
    ArrayDeque<UUID> data = new ArrayDeque<>(List.of(shape.nodeId()));
    while (!data.isEmpty()) {
      UUID id = data.removeFirst();
      for (var edge : spell.edges())
        if (edge.targetNodeId().equals(id)
            && !edge.targetPortId().equals("exec_in")
            && keep.add(edge.sourceNodeId())) data.add(edge.sourceNodeId());
    }
    for (var n : spell.executionOrder())
      if (n.fragmentId().startsWith("SUMMON_")) keep.add(n.nodeId());
    // Modifiers describe the whole saved circuit even when wired after the shape.
    // Keep the caller's modifiers and this macro's modifiers; never borrow another macro's.
    String shapeScope = scope(shape.nodeId());
    for (var n : spell.executionOrder())
      if (spell.resolvedDefinitions().get(n.nodeId()).category() == Category.MODIFIER
          && (scope(n.nodeId()).isEmpty() || scope(n.nodeId()).equals(shapeScope)))
        keep.add(n.nodeId());
    UUID selectedElement =
        spell.edges().stream()
            .filter(
                e -> e.targetNodeId().equals(shape.nodeId()) && e.targetPortId().equals("element"))
            .map(CircuitEdge::sourceNodeId)
            .findFirst()
            .orElse(null);
    List<CircuitNode> selected =
        spell.executionOrder().stream()
            .filter(n -> keep.contains(n.nodeId()))
            .filter(n ->
                spell.resolvedDefinitions().get(n.nodeId()).category() != Category.MODIFIER
                    || scope(n.nodeId()).isEmpty()
                    || scope(n.nodeId()).equals(shapeScope))
            .filter(n ->
                spell.resolvedDefinitions().get(n.nodeId()).category() != Category.ELEMENT
                    || n.nodeId().equals(selectedElement))
            .filter(n ->
                spell.resolvedDefinitions().get(n.nodeId()).category() != Category.SHAPE
                    || n.nodeId().equals(shape.nodeId()))
            .filter(n ->
                !Set.of("REPEAT", "DELAY", "TIMER", "PERIODIC_SIGNAL", "AUTOMATION", "PHANTOM_COPY")
                    .contains(n.fragmentId()))
            .toList();
    Map<UUID, FragmentDefinition> definitions = new HashMap<>();
    for (var n : selected) definitions.put(n.nodeId(), spell.resolvedDefinitions().get(n.nodeId()));
    return new CompiledSpell(
        spell.circuitId(),
        spell.revision(),
        selected,
        definitions,
        originalScopeMana(shape),
        Math.min(512, spell.runtimeCost()),
        spell.edges().stream()
            .filter(e ->
                definitions.containsKey(e.sourceNodeId())
                    && definitions.containsKey(e.targetNodeId()))
            .toList());
  }

  private double originalScopeMana(CircuitNode shape) {
    String group = scope(shape.nodeId());
    if (group.isEmpty()) return spell.manaCost();
    for (var n : spell.executionOrder())
      if (group.equals(scope(n.nodeId())) && n.parameters().containsKey("macro_source_mana")) {
        double cost = Double.parseDouble(n.parameters().get("macro_source_mana"));
        if (Double.isFinite(cost) && cost >= 0) return cost;
      }
    return spell.manaCost();
  }

  private void stop(boolean success, String code) {
    if (done) return;
    done = true;
    ready.clear();
    completed.accept(success, code);
  }

  private static double number(CircuitNode node, String key, double fallback) {
    try {
      double v = Double.parseDouble(node.parameters().get(key));
      return Double.isFinite(v) ? v : fallback;
    } catch (Exception e) {
      return fallback;
    }
  }
}
