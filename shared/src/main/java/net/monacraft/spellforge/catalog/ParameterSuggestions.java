package net.monacraft.spellforge.catalog;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

/** Real values accepted by the runtime; suggestions are optional and never auto-save. */
public final class ParameterSuggestions {
  public record Option(String value, String label) {}

  public record References(
      Map<String, String> spells,
      Map<String, String> entities,
      Map<String, String> players,
      Map<String, String> coordinates) {
    public References {
      spells = Map.copyOf(spells);
      entities = Map.copyOf(entities);
      players = Map.copyOf(players);
      coordinates = Map.copyOf(coordinates);
    }

    public static References empty() {
      return new References(Map.of(), Map.of(), Map.of(), Map.of());
    }
  }

  public record Replacement(String text, int cursor) {}

  public static List<Option> options(CircuitNode node, String key, References refs) {
    var values = new LinkedHashMap<String, String>();
    switch (key) {
      case "command" -> {
        values.put("follow", "術者を追従");
        values.put("attack", "近くの敵を攻撃");
        values.put("defend", "近くの敵を対象に防衛");
      }
      case "condition" -> {
        values.put("always", "常に発動条件を満たす");
        values.put("owner_low_hp", "術者HPがthreshold未満");
        values.put("enemy_nearby", "術者周囲に有効な敵がいる");
      }
      case "pole" -> {
        values.put("N", "N極");
        values.put("S", "S極");
      }
      case "mode" -> {
        if (node.fragmentId().equals("SPATIAL")) {
          values.put("rupture", "空間ダメージ");
          values.put("warp", "指定座標へ術者を転移");
          values.put("swap", "対象と位置交換");
        }
      }
      case "equipment_input" -> {
        for (var pair :
            List.of(
                new Option("charge", "充填率"),
                new Option("damage", "被ダメージ"),
                new Option("blocked_damage", "防御量"),
                new Option("fall_distance", "落下距離"),
                new Option("combo", "連撃数"),
                new Option("dash_distance", "突進距離"),
                new Option("target_hp_ratio", "対象HP割合"),
                new Option("bow_force", "弓の充填量"))) values.put(pair.value(), pair.label());
      }
      case "boolean_in" -> {
        values.put("true", "真");
        values.put("false", "偽");
      }
      case "duration" -> {
        values.put(Integer.toString(4 + node.level() * 3), "Lv." + node.level() + "の生成物の既定寿命（秒）");
        numbers(values, "1", "5", "10", "15", "20", "30");
      }
      case "upkeep" -> {
        values.put(decimal(1 + node.level() * .3), "Lv." + node.level() + "の生成物の既定維持MP/秒");
        numbers(values, "0.2", "1", "2", "5", "10", "50");
      }
      case "radius" -> {
        values.put("6", "生成領域の既定半径");
        numbers(values, "1", "2", "3", "4", "8", "12");
      }
      case "threshold" -> {
        values.put("0.25", "既定値・25％");
        values.put("0.1", "10％");
        values.put("0.5", "50％");
        values.put("0.75", "75％");
        values.put("1", "100％");
        values.put("0", "0％");
      }
      case "cooldown" -> {
        values.put("0.75", "信号の既定待機秒数");
        numbers(values, "0.25", "0.5", "1", "2", "5", "10", "30", "60");
      }
      case "seconds" -> {
        values.put(
            node.fragmentId().equals("ON_STATIONARY") ? "3" : "1",
            node.fragmentId().equals("ON_STATIONARY")
                ? "停止判定の既定秒数"
                : node.fragmentId().equals("PERIODIC_SIGNAL") ? "周期信号の既定秒数" : "秒数候補");
        numbers(values, "0.25", "0.5", "1", "2", "3", "5", "10", "30", "60");
      }
      case "count" -> {
        values.put("3", node.fragmentId().equals("ON_COMBO") ? "連撃条件の既定回数" : "回数候補");
        numbers(values, "1", "2", "4", "5", "8", "16");
      }
      case "number_in" -> numbers(values, "0", "1", "2", "5", "10", "100");
      case "operator_mana_cost" -> numbers(values, "0", "1", "10", "100", "1000", "8192");
      case "x", "y", "z" -> {
        if (refs.coordinates().containsKey(key)) values.put(refs.coordinates().get(key), "術者の現在座標");
        values.put("0", "座標0");
      }
      case "spell_uuid", "end_spell_uuid" ->
          refs.spells().entrySet().stream()
              .sorted(Map.Entry.comparingByValue())
              .forEach(e -> values.put(e.getKey(), e.getValue()));
      case "owner" ->
          refs.players().entrySet().stream()
              .sorted(Map.Entry.comparingByValue())
              .forEach(e -> values.put(e.getKey(), e.getValue()));
      case "uuid" -> {
        if (node.fragmentId().equals("UUID_TARGET"))
          refs.entities().entrySet().stream()
              .sorted(Map.Entry.comparingByValue())
              .forEach(e -> values.put(e.getKey(), e.getValue()));
      }
      case "mark", "restricted" -> {
        if (key.equals("restricted"))
          for (Category c : Category.values())
            values.put(c.name(), FragmentPresentation.categoryName(c) + "系統全体");
        for (var d :
            FragmentCatalog.defaults().all().stream()
                .sorted(Comparator.comparing(FragmentDefinition::id))
                .toList())
          if (key.equals("restricted") || d.category() == Category.ELEMENT)
            values.put(d.id(), FragmentPresentation.get(d.id()).plainName());
      }
      default -> {}
    }
    return values.entrySet().stream().map(e -> new Option(e.getKey(), e.getValue())).toList();
  }

  private static void numbers(Map<String, String> values, String... numbers) {
    for (String n : numbers) values.putIfAbsent(n, "数値 " + n);
  }

  private static String decimal(double n) {
    return java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
  }

  public static List<Option> matching(String key, String text, int cursor, List<Option> options) {
    int pos = Math.clamp(cursor, 0, text.length()),
        start = key.equals("restricted") ? text.lastIndexOf(',', pos - 1) + 1 : 0;
    String prefix = text.substring(start, pos).stripLeading().toLowerCase(Locale.ROOT);
    Set<String> used =
        key.equals("restricted")
            ? new HashSet<>(
                Arrays.stream(text.substring(0, start).toUpperCase(Locale.ROOT).split(","))
                    .map(String::strip)
                    .toList())
            : Set.of();
    return options.stream()
        .filter(o -> !used.contains(o.value().toUpperCase(Locale.ROOT)))
        .filter(o ->
            o.value().toLowerCase(Locale.ROOT).startsWith(prefix)
                || !prefix.isEmpty() && o.label().toLowerCase(Locale.ROOT).contains(prefix))
        .filter(o -> replace(key, text, pos, o.value()).text().length() <= 256)
        .toList();
  }

  public static Replacement replace(String key, String text, int cursor, String value) {
    if (!key.equals("restricted")) return new Replacement(value, value.length());
    int pos = Math.clamp(cursor, 0, text.length()),
        start = text.lastIndexOf(',', pos - 1) + 1,
        end = text.indexOf(',', pos);
    if (end < 0) end = text.length();
    String before =
        Arrays.stream(text.substring(0, start).split(","))
            .map(String::strip)
            .filter(v -> !v.isEmpty())
            .collect(java.util.stream.Collectors.joining(","));
    String after =
        Arrays.stream(text.substring(end).split(","))
            .map(String::strip)
            .filter(v -> !v.isEmpty())
            .collect(java.util.stream.Collectors.joining(","));
    String prefix = before.isEmpty() ? "" : before + ",";
    return new Replacement(
        prefix + value + (after.isEmpty() ? "" : "," + after), prefix.length() + value.length());
  }

  public static String hint(String key) {
    return switch (key) {
      case "spell_uuid", "end_spell_uuid" -> "Tab: 所有術式の名前・UUIDから補完";
      case "uuid" -> "Tab: 対象UUIDの候補（発動中IDは直接入力）";
      case "owner" -> "Tab: プレイヤー名からUUIDを補完";
      case "restricted" -> "Tab: 欠片ID・分類（複数はカンマ区切り）";
      case "duration" -> "Tab: 秒数候補（生成物は1～30秒）";
      case "upkeep" -> "Tab: 維持MP/秒（一般は0.2～50）";
      case "threshold" -> "Tab: 割合候補（0～1）";
      default -> "Tab: 候補 / Shift+Tab: 逆順";
    };
  }

  private ParameterSuggestions() {}
}
