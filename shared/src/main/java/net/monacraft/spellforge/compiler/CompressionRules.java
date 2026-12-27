package net.monacraft.spellforge.compiler;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Server and editor share these boundaries; a compact fragment never contains another macro. */
public final class CompressionRules {
  public static final int MAX_NODES = 25;
  public static final double MANA_FACTOR = .65;

  public static void requireBody(Circuit body) {
    if (body.nodes().isEmpty() || body.nodes().size() > MAX_NODES)
      throw new IllegalArgumentException("圧縮できる回路は1～25ノードです");
    if (body.nodes().stream().anyMatch(n -> n.fragmentId().equals("CUSTOM_FRAGMENT")))
      throw new IllegalArgumentException("カスタム欠片の入れ子はできません");
    if (body.nodes().stream().anyMatch(n -> n.fragmentId().equals("ARCSYS_CORE")))
      throw new IllegalArgumentException("DBに紐付く演算核は圧縮できません");
  }

  public static double discounted(double mana) {
    if (!Double.isFinite(mana) || mana < 0) throw new IllegalArgumentException("消費魔力が不正です");
    return Math.ceil(mana * MANA_FACTOR);
  }

  public static Circuit clean(Circuit c) {
    return new Circuit(
        c.circuitId(),
        c.ownerId(),
        c.name(),
        c.revision(),
        c.schemaVersion(),
        c.nodes().stream()
            .map(n -> {
              var p = new HashMap<>(n.parameters());
              p.keySet().removeIf(k -> k.startsWith("macro_"));
              return new CircuitNode(
                  n.nodeId(),
                  n.slotIndex(),
                  n.fragmentInstanceId(),
                  n.fragmentId(),
                  n.level(),
                  p,
                  n.uiX(),
                  n.uiY());
            })
            .toList(),
        c.edges(),
        c.createdAt(),
        c.updatedAt());
  }

  private CompressionRules() {}
}
