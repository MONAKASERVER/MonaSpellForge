package net.monacraft.spellforge.paper;

import java.util.List;
import java.util.stream.IntStream;
import net.monacraft.spellforge.model.SpellModel.*;

/** Compact text and native-list mapping; metadata must never become an actionable button. */
final class BedrockCircuitPresentation {
  static List<Integer> listIndexes() {
    return IntStream.range(0, BedrockCircuitWorkspace.BUTTONS)
        .filter(i -> i != BedrockCircuitWorkspace.WIRES && i != BedrockCircuitWorkspace.INSPECTOR)
        .boxed()
        .toList();
  }

  static String summary(
      Circuit circuit, boolean dirty, CircuitNode selected, boolean moving, boolean connecting) {
    String state =
        moving
            ? "移動先を選択"
            : connecting
                ? "接続先を選択"
                : selected == null ? "空きマスで追加 / ノードで操作" : "選択: " + selected.fragmentId();
    return (dirty ? "未保存" : "保存済み")
        + " | ノード "
        + circuit.nodes().size()
        + " / 配線 "
        + circuit.edges().size()
        + "\n"
        + state;
  }

  static String choiceValue(String key, String current, String candidate) {
    if (!key.equals("restricted")) return candidate;
    var entries = new java.util.LinkedHashSet<String>();
    for (String value : current.split(",")) if (!value.isBlank()) entries.add(value.strip());
    entries.add(candidate);
    return String.join(",", entries);
  }

  static String parameterName(String key) {
    return switch (key) {
      case "duration" -> "寿命（秒）";
      case "upkeep" -> "維持魔力／秒";
      case "radius" -> "範囲";
      case "command" -> "召喚指令";
      case "condition" -> "行動条件";
      case "threshold" -> "発動する割合";
      case "cooldown" -> "再使用待機（秒）";
      case "seconds" -> "秒数";
      case "count" -> "回数";
      case "mode" -> "転移方式";
      case "pole" -> "磁極";
      case "spell_uuid" -> "発動する保存術式";
      case "end_spell_uuid" -> "終了時の保存術式";
      case "uuid" -> "対象UUID";
      case "owner" -> "術者UUID";
      case "mark" -> "刻印の属性";
      case "restricted" -> "抑制する欠片・分類";
      case "operator_mana_cost" -> "OP用 消費MP（0～8192）";
      default -> key;
    };
  }

  private BedrockCircuitPresentation() {}
}
