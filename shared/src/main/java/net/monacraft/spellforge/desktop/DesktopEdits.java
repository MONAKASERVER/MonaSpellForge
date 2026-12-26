package net.monacraft.spellforge.desktop;

import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;

/**
 * Structural/identity checks for local edits; Paper still verifies ownership, issuance and
 * permissions.
 */
public final class DesktopEdits {
  private static final FragmentCatalog CATALOG = FragmentCatalog.defaults();

  public static void validate(
      Circuit before, Circuit after, List<OwnedFragment> palette, boolean operator) {
    if (after == null
        || !before.circuitId().equals(after.circuitId())
        || !before.ownerId().equals(after.ownerId())
        || before.revision() != after.revision()
        || before.schemaVersion() != after.schemaVersion())
      throw new IllegalArgumentException("編集中の回路と一致しません");
    if (after.name().isBlank()
        || after.name().length() > 64
        || after.name().codePoints().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("名前は1～64文字です");
    int limit = operator ? 2048 : 25;
    if (after.nodes().size() > limit || after.edges().size() > (operator ? 8192 : 64))
      throw new IllegalArgumentException("ノード・配線の上限を超えています");
    FragmentCatalog catalog = CATALOG;
    Map<UUID, CircuitNode> nodes = new HashMap<>();
    Set<Integer> slots = new HashSet<>();
    Set<UUID> instances = new HashSet<>();
    Map<UUID, OwnedFragment> owned = new HashMap<>();
    for (var n : before.nodes())
      owned.put(
          n.fragmentInstanceId(),
          new OwnedFragment(n.fragmentInstanceId(), n.fragmentId(), n.level()));
    for (var f : palette) owned.putIfAbsent(f.instanceId(), f);
    for (var n : after.nodes()) {
      var def = catalog.get(n.fragmentId());
      if (nodes.putIfAbsent(n.nodeId(), n) != null
          || !slots.add(n.slotIndex())
          || n.slotIndex() < 0
          || n.slotIndex() >= limit
          || !Double.isFinite(n.uiX())
          || !Double.isFinite(n.uiY())
          || n.uiX() < -64
          || n.uiX() > 68
          || n.uiY() < -64
          || n.uiY() > 68
          || def == null
          || n.level() < 1
          || n.level() > def.maxLevel()) throw new IllegalArgumentException("ノードの値が不正です");
      if (!operator || n.fragmentId().equals("CUSTOM_FRAGMENT")) {
        var f = owned.get(n.fragmentInstanceId());
        if (!instances.add(n.fragmentInstanceId())
            || f == null
            || !f.fragmentId().equals(n.fragmentId())
            || f.level() != n.level()
            || ExpansionCatalog.operatorOnly(n.fragmentId()))
          throw new IllegalArgumentException("使用できる欠片ではありません");
      }
      if (!operator && n.parameters().keySet().stream().anyMatch(k -> k.startsWith("operator_")))
        throw new IllegalArgumentException("OP専用設定です");
      if (n.parameters().containsKey("operator_mana_cost")) {
        try {
          int mana = Integer.parseInt(n.parameters().get("operator_mana_cost"));
          if (mana < 0 || mana > 8192) throw new NumberFormatException();
        } catch (NumberFormatException e) {
          throw new IllegalArgumentException("魔力は0～8192です");
        }
      }
      String invalid = ExpansionParameters.validate(n);
      if (invalid != null) throw new IllegalArgumentException(invalid);
    }
    Set<UUID> edgeIds = new HashSet<>();
    Set<String> connections = new HashSet<>();
    Map<String, Integer> inputs = new HashMap<>();
    for (var e : after.edges()) {
      var source = nodes.get(e.sourceNodeId());
      var target = nodes.get(e.targetNodeId());
      if (source == null || target == null || !edgeIds.add(e.edgeId()))
        throw new IllegalArgumentException("配線先が不正です");
      var out = catalog.get(source.fragmentId()).port(e.sourcePortId());
      var in = catalog.get(target.fragmentId()).port(e.targetPortId());
      if (out == null
          || in == null
          || out.direction() != Direction.OUTPUT
          || in.direction() != Direction.INPUT
          || out.type() != in.type()) throw new IllegalArgumentException("同じ型の出力と入力を接続してください");
      if (!connections.add(
              e.sourceNodeId()
                  + ":"
                  + e.sourcePortId()
                  + ":"
                  + e.targetNodeId()
                  + ":"
                  + e.targetPortId())
          || in.multiplicity() != Multiplicity.MANY
              && inputs.merge(e.targetNodeId() + ":" + e.targetPortId(), 1, Integer::sum) > 1)
        throw new IllegalArgumentException("配線が重複しています");
    }
  }

  private DesktopEdits() {}
}
