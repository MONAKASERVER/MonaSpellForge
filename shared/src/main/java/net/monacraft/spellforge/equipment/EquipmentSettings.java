package net.monacraft.spellforge.equipment;

import java.util.*;

/**
 * Explicit allowlist, shared by GUI and server. No commands, permissions, or arbitrary data keys.
 */
public record EquipmentSettings(Map<String, String> values) {
  public EquipmentSettings {
    values = values == null ? Map.of() : Map.copyOf(values);
    if (values.size() > 48) throw new IllegalArgumentException("設定が多すぎます");
    for (var e : values.entrySet()) validate(e.getKey(), e.getValue());
  }

  public static EquipmentSettings defaults() {
    return new EquipmentSettings(Map.of());
  }

  public EquipmentSettings with(String key, String value) {
    Map<String, String> next = new HashMap<>(values);
    if (value == null || value.isBlank()) next.remove(key);
    else next.put(key, value.strip());
    return new EquipmentSettings(next);
  }

  public String text(String key, String fallback) {
    return values.getOrDefault(key, fallback);
  }

  public double number(String key, double fallback) {
    try {
      return Double.parseDouble(values.get(key));
    } catch (Exception e) {
      return fallback;
    }
  }

  public boolean flag(String key, boolean fallback) {
    return values.containsKey(key) ? Boolean.parseBoolean(values.get(key)) : fallback;
  }

  public static final Map<String, String> LABELS =
      Map.ofEntries(
          Map.entry("enabled", "自動発動"),
          Map.entry("priority", "発動優先度"),
          Map.entry("cooldown", "再使用待機（秒）"),
          Map.entry("reserve", "予約魔力"),
          Map.entry("threshold", "HP・MP割合（0～1）"),
          Map.entry("interval", "発動周期（秒）"),
          Map.entry("duration", "稼働時間（秒）"),
          Map.entry("radius", "検知範囲"),
          Map.entry("distance", "移動・追従上限距離"),
          Map.entry("charges", "発動回数"),
          Map.entry("consumable", "消耗品"),
          Map.entry("through_walls", "壁越し観測"),
          Map.entry("mode", "操作モード"),
          Map.entry("upkeep", "維持MP"),
          Map.entry("buffer", "蓄積MP"),
          Map.entry("durability", "耐久値"),
          Map.entry("transfer", "装備譲渡を許可"),
          Map.entry("resonance", "共鳴を有効化"),
          Map.entry("chain", "連携する術式枠（1～5）"));
  private static final Map<String, double[]> RANGES =
      Map.ofEntries(
          Map.entry("priority", new double[] {0, 100}),
          Map.entry("cooldown", new double[] {.1, 300}),
          Map.entry("reserve", new double[] {0, 1000000}),
          Map.entry("threshold", new double[] {.01, 1}),
          Map.entry("interval", new double[] {1, 60}),
          Map.entry("duration", new double[] {2, 600}),
          Map.entry("radius", new double[] {1, 24}),
          Map.entry("distance", new double[] {1, 256}),
          Map.entry("charges", new double[] {1, 100}),
          Map.entry("upkeep", new double[] {0, 1000}),
          Map.entry("buffer", new double[] {0, 100000}),
          Map.entry("durability", new double[] {1, 10000}));
  private static final Set<String> FLAGS =
      Set.of("enabled", "consumable", "through_walls", "transfer", "resonance");
  private static final Set<String> MODES =
      Set.of(
          "DEFAULT",
          "ATTACK",
          "SUPPORT",
          "OWNER",
          "ALLY",
          "ENEMY",
          "ORBIT",
          "PLACED",
          "SUPPLIED",
          "BUFFERED",
          "ONCE",
          "REUSABLE",
          "RIGHT",
          "HIT",
          "DELAY",
          "RECORD",
          "REFLECT");

  public static void validate(String key, String value) {
    if (key == null
        || value == null
        || value.length() > 256
        || value.codePoints().anyMatch(Character::isISOControl))
      throw new IllegalArgumentException("設定値が不正です");
    if (RANGES.containsKey(key)) {
      double n;
      try {
        n = Double.parseDouble(value);
      } catch (Exception e) {
        throw new IllegalArgumentException("数値を指定してください");
      }
      double[] r = RANGES.get(key);
      if (!Double.isFinite(n) || n < r[0] || n > r[1])
        throw new IllegalArgumentException(key + ": " + r[0] + "～" + r[1]);
      return;
    }
    if (FLAGS.contains(key)) {
      if (!Set.of("true", "false").contains(value))
        throw new IllegalArgumentException("true/falseを指定してください");
      return;
    }
    if (key.equals("mode")) {
      if (!MODES.contains(value)) throw new IllegalArgumentException("操作モードが不正です");
      return;
    }
    if (key.equals("chain")) {
      if (!value.matches("[1-5](,[1-5]){0,4}")
          || new HashSet<>(List.of(value.split(","))).size() != value.split(",").length)
        throw new IllegalArgumentException("連携枠は重複のない1～5をカンマで指定してください");
      return;
    }
    if (key.matches("trigger[.][0-4]")) {
      if (!value.matches("[A-Z][A-Z0-9_]{1,40}")) throw new IllegalArgumentException("発動条件が不正です");
      return;
    }
    if (key.matches("stone[.][0-2]")) {
      UUID.fromString(value);
      return;
    }
    throw new IllegalArgumentException("未対応の設定: " + key);
  }
}
