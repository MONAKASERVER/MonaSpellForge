package net.monacraft.spellforge.equipment;

import java.util.*;

/** Server/client equipment metadata. Circuit slots always count independent saved circuits. */
public final class EquipmentDefinitions {
  public record Definition(
      String id,
      String name,
      int circuits,
      int stones,
      String role,
      Set<Stone> compatible,
      Set<String> triggers) {}

  public enum Stone {
    MANA,
    SPELL,
    AMPLIFIER,
    REACTIVE,
    RESONANCE,
    ANCHOR,
    MAINTENANCE,
    SEAL
  }

  public enum Slot {
    HEAD("頭部", Set.of("HELMET")),
    CHEST("胸部", Set.of("CHESTPLATE")),
    LEGS("脚部", Set.of("LEGGINGS")),
    FEET("足部", Set.of("BOOTS")),
    NECK("首", Set.of("AMULET")),
    RIGHT_ARM("右腕", Set.of("BRACELET")),
    LEFT_ARM("左腕", Set.of("BRACELET")),
    RING_I("指輪Ⅰ", Set.of("RING")),
    RING_II("指輪Ⅱ", Set.of("RING")),
    SPECIAL(
        "特殊", Set.of("PHILOSOPHERS_STONE", "CRYSTAL", "COMPASS", "CHRONOMETER", "MIRROR", "CAGE"));
    public final String label;
    public final Set<String> kinds;

    Slot(String label, Set<String> kinds) {
      this.label = label;
      this.kinds = kinds;
    }

    public boolean accepts(String kind) {
      return kinds.contains(kind.toUpperCase(Locale.ROOT));
    }
  }

  private static final Map<String, Definition> ALL = new LinkedHashMap<>();

  static {
    add("WAND", "杖", 2, 1, "精密・連射", "MANA,SPELL", "MANUAL");
    add("STAFF", "長杖", 3, 2, "充填・高出力", "MANA,AMPLIFIER", "MANUAL");
    add("GRIMOIRE", "魔導書", 5, 2, "多術式・連携", "MANA,RESONANCE,SEAL", "MANUAL");
    add("SCEPTER", "王笏", 3, 2, "味方支援", "MANA,AMPLIFIER", "MANUAL");
    add("ORB", "魔導球", 2, 2, "浮遊・自律", "MANA,RESONANCE,MAINTENANCE", "PERIODIC_SIGNAL");
    add("GAUNTLET", "魔導籠手", 2, 1, "格闘・連撃", "MANA", "ON_HIT,ON_COMBO,MANUAL");
    add("DAGGER", "短剣", 2, 1, "刻印・連撃", "MANA,SPELL", "ON_HIT,ON_COMBO");
    add("SCYTHE", "鎌", 3, 1, "範囲・吸収", "MANA", "ON_HIT");
    add("BOW", "魔導弓", 2, 1, "遠距離・軌道", "MANA,SPELL", "ON_SHOOT,PROJECTILE_HIT");
    add("RING", "指輪", 1, 1, "常時補助", "MANA,REACTIVE", "DAMAGE_TAKEN,ON_LOW_HP,ON_LOW_MANA");
    add("AMULET", "護符", 1, 2, "緊急防御", "MANA,REACTIVE", "LETHAL_DAMAGE,ON_LOW_HP,DAMAGE_TAKEN");
    add("SHIELD", "魔導盾", 2, 1, "防御・反撃", "MANA,REACTIVE", "ON_BLOCK");
    add("HELMET", "魔導兜", 1, 1, "観測・索敵", "MANA", "DAMAGE_TAKEN,PERIODIC_SIGNAL");
    add(
        "CHESTPLATE",
        "魔導胸甲",
        2,
        2,
        "耐久・反応",
        "MANA,REACTIVE",
        "DAMAGE_TAKEN,ON_LOW_HP,ON_BARRIER_BREAK");
    add("LEGGINGS", "魔導脚甲", 1, 1, "姿勢・機動防御", "MANA,REACTIVE", "ON_SPRINT_START,DAMAGE_TAKEN");
    add("BOOTS", "魔導靴", 1, 1, "移動・着地", "MANA,ANCHOR", "LAND,ON_JUMP,ON_SPRINT_START");
    add("BRACELET", "腕輪", 1, 1, "座標・移動", "MANA,ANCHOR", "MANUAL,LAND");
    add(
        "TALISMAN",
        "札",
        1,
        1,
        "設置・条件発動",
        "MANA,SPELL",
        "ON_ENEMY_ENTER,ON_ALLY_ENTER,ON_OWNER_ENTER");
    add("TOTEM", "魔導祭器", 3, 2, "陣地・継続支援", "MANA,MAINTENANCE", "PERIODIC_SIGNAL");
    add(
        "PHILOSOPHERS_STONE",
        "賢者の石",
        5,
        3,
        "製造・変換・保存",
        "MANA,SEAL",
        "MANUAL,DAMAGE_TAKEN,ON_LOW_HP");
    add("SPEAR", "魔導槍", 2, 1, "突進・貫通", "MANA", "ON_HIT,MANUAL");
    add("SPELLCASTER", "魔導銃", 2, 2, "魔石装填・術式弾", "MANA,SPELL", "MANUAL");
    add("MIRROR", "魔導鏡", 2, 1, "反射・記録", "MANA,REACTIVE", "ON_BLOCK,DAMAGE_TAKEN");
    add("COMPASS", "魔導羅針盤", 1, 1, "方向・座標案内", "MANA,ANCHOR", "MANUAL,PERIODIC_SIGNAL");
    add("CHRONOMETER", "魔導時計", 2, 1, "遅延・周期制御", "MANA,MAINTENANCE", "PERIODIC_SIGNAL");
    add("CAGE", "魔導籠", 2, 1, "所有召喚体の保管", "MANA,SEAL", "MANUAL");
    add("RITUAL_TABLET", "魔導盤", 4, 2, "設置・術式連携", "MANA,MAINTENANCE", "PERIODIC_SIGNAL");
    add("CRYSTAL", "魔導結晶", 1, 1, "条件発動・消耗", "MANA,SPELL,REACTIVE", "DAMAGE_TAKEN,ON_LOW_HP,MANUAL");
  }

  private static void add(
      String id,
      String name,
      int circuits,
      int stones,
      String role,
      String compatible,
      String triggers) {
    Set<Stone> allowed = new HashSet<>();
    for (String s : compatible.split(",")) allowed.add(Stone.valueOf(s));
    ALL.put(
        id,
        new Definition(
            id, name, circuits, stones, role, Set.copyOf(allowed), Set.of(triggers.split(","))));
  }

  public static Definition get(String id) {
    if (id.equalsIgnoreCase("SWORD"))
      return new Definition(
          "SWORD",
          "剣",
          1,
          1,
          "近接・魔術両立",
          Set.of(Stone.MANA, Stone.SPELL),
          Set.of("MANUAL", "ON_HIT"));
    Definition value = ALL.get(id.toUpperCase(Locale.ROOT));
    if (value == null) throw new IllegalArgumentException("Unknown equipment: " + id);
    return value;
  }

  public static Collection<Definition> all() {
    return Collections.unmodifiableCollection(ALL.values());
  }

  public static int circuits(String id, int stage) {
    if (!id.equalsIgnoreCase("PHILOSOPHERS_STONE")) return get(id).circuits;
    return switch (stage) {
      case 1 -> 0;
      case 2 -> 1;
      case 3 -> 2;
      case 4 -> 4;
      default -> 5;
    };
  }

  public static String talismanMode(EquipmentSettings settings) {
    String trigger = settings.text("trigger.0", "");
    if (trigger.equals("ON_ENEMY_ENTER")) return "ENEMY";
    if (trigger.equals("ON_ALLY_ENTER")) return "ALLY";
    if (trigger.equals("ON_OWNER_ENTER")) return "OWNER";
    String mode = settings.text("mode", "OWNER");
    return Set.of("ENEMY", "ALLY", "OWNER").contains(mode) ? mode : "OWNER";
  }

  public static String defaultTrigger(String id, int slot, int total) {
    return switch (id.toUpperCase(Locale.ROOT)) {
      case "RING", "CHESTPLATE", "HELMET", "MIRROR", "CRYSTAL", "PHILOSOPHERS_STONE" ->
          "DAMAGE_TAKEN";
      case "AMULET" -> "LETHAL_DAMAGE";
      case "LEGGINGS" -> "ON_SPRINT_START";
      case "SHIELD" -> "ON_BLOCK";
      case "BOOTS" -> "LAND";
      case "ORB", "TOTEM", "CHRONOMETER", "RITUAL_TABLET" -> "PERIODIC_SIGNAL";
      case "TALISMAN" -> "ON_OWNER_ENTER";
      case "BOW" -> total > 1 && slot == 0 ? "ON_SHOOT" : "PROJECTILE_HIT";
      case "DAGGER", "SCYTHE", "GAUNTLET", "SPEAR" -> "ON_HIT";
      default -> "MANUAL";
    };
  }

  public static double defaultCooldown(String id) {
    return switch (id.toUpperCase(Locale.ROOT)) {
      case "WAND" -> .15;
      case "GAUNTLET" -> .6;
      case "DAGGER" -> 1.5;
      case "SCYTHE" -> 4;
      case "AMULET" -> 30;
      case "BOOTS" -> 1;
      case "RING" -> 5;
      case "PHILOSOPHERS_STONE" -> 10;
      case "CHESTPLATE", "HELMET", "SHIELD" -> 8;
      default -> 1;
    };
  }

  private EquipmentDefinitions() {}
}
