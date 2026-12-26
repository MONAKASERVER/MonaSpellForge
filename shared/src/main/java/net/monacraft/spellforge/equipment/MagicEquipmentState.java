package net.monacraft.spellforge.equipment;

import java.util.*;
import net.monacraft.spellforge.equipment.EquipmentDefinitions.Slot;

/**
 * Only references to existing owned items are persisted. Never serializes or creates an ItemStack.
 */
public record MagicEquipmentState(
    Map<Slot, String> slots,
    Map<String, EquipmentSettings> settings,
    Map<String, Map<Slot, String>> sets,
    double reservedMana,
    boolean resonance) {
  public MagicEquipmentState {
    slots = slots == null ? Map.of() : Map.copyOf(slots);
    settings = settings == null ? Map.of() : Map.copyOf(settings);
    sets =
        sets == null
            ? Map.of()
            : sets.entrySet().stream()
                .collect(
                    java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey, e -> Map.copyOf(e.getValue())));
    validateSlots(slots);
    if (settings.size() > 256
        || sets.size() > 8
        || !Double.isFinite(reservedMana)
        || reservedMana < 0
        || reservedMana > 1000000) throw new IllegalArgumentException("装備設定の上限を超えています");
    settings.forEach((id, value) -> {
      UUID.fromString(id);
      Objects.requireNonNull(value);
    });
    sets.forEach((name, value) -> {
      if (name.isBlank()
          || name.length() > 24
          || name.codePoints().anyMatch(Character::isISOControl))
        throw new IllegalArgumentException("セット名は1～24文字です");
      validateSlots(value);
    });
  }

  private static void validateSlots(Map<Slot, String> map) {
    if (new HashSet<>(map.values()).size() != map.size())
      throw new IllegalArgumentException("同じ装備は複数枠へ装着できません");
    map.forEach((slot, id) -> {
      Objects.requireNonNull(slot);
      UUID.fromString(id);
    });
  }

  public static MagicEquipmentState empty() {
    return new MagicEquipmentState(Map.of(), Map.of(), Map.of(), 0, true);
  }

  public EquipmentSettings profile(String instance) {
    return settings.getOrDefault(instance, EquipmentSettings.defaults());
  }

  public MagicEquipmentState equip(Slot slot, String instance) {
    var next = new EnumMap<Slot, String>(Slot.class);
    next.putAll(slots);
    if (instance == null || instance.isBlank()) next.remove(slot);
    else {
      next.values().removeIf(instance::equals);
      next.put(slot, instance);
    }
    return new MagicEquipmentState(next, settings, sets, reservedMana, resonance);
  }

  public MagicEquipmentState configure(String instance, EquipmentSettings profile) {
    var next = new HashMap<>(settings);
    next.put(instance, profile);
    return new MagicEquipmentState(slots, next, sets, reservedMana, resonance);
  }

  public MagicEquipmentState saveSet(String name) {
    var next = new LinkedHashMap<>(sets);
    next.put(name, slots);
    return new MagicEquipmentState(slots, settings, next, reservedMana, resonance);
  }

  public MagicEquipmentState applySet(String name) {
    var next = sets.get(name);
    if (next == null) throw new IllegalArgumentException("セットが見つかりません");
    return new MagicEquipmentState(next, settings, sets, reservedMana, resonance);
  }

  public MagicEquipmentState removeSet(String name) {
    var next = new LinkedHashMap<>(sets);
    next.remove(name);
    return new MagicEquipmentState(slots, settings, next, reservedMana, resonance);
  }
}
