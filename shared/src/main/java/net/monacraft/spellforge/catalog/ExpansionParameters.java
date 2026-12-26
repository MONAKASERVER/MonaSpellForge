package net.monacraft.spellforge.catalog;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;

public final class ExpansionParameters {
  public static List<String> keys(String id) {
    if(id.equals("ARCSYS_CORE"))return List.of("number_in","boolean_in","equipment_input");
    if (id.equals("MAGNETIC")) return List.of("pole");
    if (id.equals("SPATIAL") || id.equals("POSITION_TARGET")) return List.of("mode", "x", "y", "z");
    if (id.equals("MARKED_TARGET")) return List.of("mark");
    if (id.equals("UUID_TARGET")
        || id.equals("ADMIN_INTERRUPT")
        || id.equals("SPELL_INSTANCE_TARGET")) return List.of("uuid", "owner");
    if (id.startsWith("ON_")) return List.of("threshold", "seconds", "count", "radius", "cooldown");
    if (ExpansionCatalog.ids(Category.SHAPE).contains(id) || id.startsWith("SUMMON_"))
      return List.of(
          "duration",
          "upkeep",
          "radius",
          "command",
          "condition",
          "threshold",
          "spell_uuid",
          "end_spell_uuid",
          "restricted",
          "x",
          "y",
          "z");
    return List.of("seconds", "count", "radius");
  }

  public static String validate(CircuitNode node) {
    for (var e : node.parameters().entrySet()) {
      String k = e.getKey(), v = e.getValue();
      if (v == null || v.length() > 256 || v.codePoints().anyMatch(Character::isISOControl))
        return "入力値が不正です: " + k;
      if (v.isBlank()) continue;
      if(k.equals("equipment_input")&&!Set.of("charge","damage","blocked_damage","fall_distance","combo","dash_distance","target_hp_ratio","bow_force").contains(v))return "装備入力名が不正です";
      if (Set.of(
              "threshold",
              "seconds",
              "count",
              "radius",
              "cooldown",
              "duration",
              "upkeep",
              "x",
              "y",
              "z")
          .contains(k)) {
        try {
          double n = Double.parseDouble(v);
          if (!Double.isFinite(n)
              || Math.abs(n) > 30000000
              || !Set.of("x", "y", "z").contains(k) && n < 0
              || k.equals("threshold") && n > 1
              || Set.of("radius", "duration", "seconds", "cooldown", "count").contains(k) && n > 64)
            return "数値が範囲外です: " + k;
        } catch (NumberFormatException ex) {
          return "数値を入力してください: " + k;
        }
      }
      if (k.equals("pole") && !Set.of("N", "S").contains(v.toUpperCase(Locale.ROOT)))
        return "磁極はNまたはSです";
      if (Set.of("uuid", "owner", "spell_uuid", "end_spell_uuid").contains(k))
        try {
          UUID.fromString(v);
        } catch (Exception ex) {
          return "UUIDが不正です: " + k;
        }
    }
    return null;
  }

  private ExpansionParameters() {}
}
