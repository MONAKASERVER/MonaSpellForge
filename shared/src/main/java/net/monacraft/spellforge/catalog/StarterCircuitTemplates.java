package net.monacraft.spellforge.catalog;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Small, normally validated recipes. The server supplies real owned fragment instances. */
public final class StarterCircuitTemplates {
  public record Recipe(String id, String name, String description, List<String> fragments) {}

  public static final List<Recipe> ALL =
      List.of(
          new Recipe(
              "fire_bolt",
              "はじめての炎弾",
              "右クリックで前方へ炎弾。発動→属性→形状を学べます。",
              List.of("RIGHT_CLICK", "FIRE", "PROJECTILE")),
          new Recipe(
              "ice_beam",
              "まっすぐな氷の光線",
              "右クリックで氷の光線。形状を変えた術式の例です。",
              List.of("RIGHT_CLICK", "ICE", "BEAM")),
          new Recipe(
              "self_heal",
              "自分を回復",
              "右クリックで自分を回復。対象指定と属性端子の接続例です。",
              List.of("RIGHT_CLICK", "HEAL", "BURST", "SELF")));

  public static Circuit create(Recipe recipe, UUID owner, List<OwnedFragment> instances) {
    if (instances.size() != recipe.fragments().size())
      throw new IllegalArgumentException("必要な欠片が不足しています");
    Circuit base = Circuit.empty(owner);
    var nodes = new ArrayList<CircuitNode>();
    var edges = new ArrayList<CircuitEdge>();
    for (int i = 0; i < instances.size(); i++) {
      var f = instances.get(i);
      if (!f.fragmentId().equals(recipe.fragments().get(i)))
        throw new IllegalArgumentException("欠片の種類が一致しません");
      nodes.add(
          new CircuitNode(
              UUID.randomUUID(),
              i,
              f.instanceId(),
              f.fragmentId(),
              f.level(),
              Map.of(),
              80 + i * 210,
              130));
    }
    edges.add(edge(nodes, 0, "exec_out", 1, "exec_in"));
    edges.add(edge(nodes, 1, "exec_out", 2, "exec_in"));
    edges.add(edge(nodes, 1, "element", 2, "element"));
    if (nodes.size() > 3) edges.add(edge(nodes, 3, "entity", 2, "entity"));
    return new Circuit(
        base.circuitId(),
        owner,
        recipe.name(),
        0,
        1,
        nodes,
        edges,
        base.createdAt(),
        base.updatedAt());
  }

  private static CircuitEdge edge(List<CircuitNode> n, int a, String ap, int b, String bp) {
    return new CircuitEdge(UUID.randomUUID(), n.get(a).nodeId(), ap, n.get(b).nodeId(), bp);
  }

  private StarterCircuitTemplates() {}
}
