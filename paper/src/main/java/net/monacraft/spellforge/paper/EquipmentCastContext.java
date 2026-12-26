package net.monacraft.spellforge.paper;

import java.util.*;
import org.bukkit.Location;

/**
 * Server-created event context, never decoded from client parameters or persisted inside a circuit.
 */
record EquipmentCastContext(
    double power,
    double range,
    double speed,
    double manaMultiplier,
    Location origin,
    UUID target,
    boolean support,
    boolean emergency,
    double reserve,
    Map<String, Double> inputs,
    EquipmentFunding funding) {
  EquipmentCastContext(
      double power,
      double range,
      double speed,
      double manaMultiplier,
      Location origin,
      UUID target,
      boolean support,
      boolean emergency,
      double reserve,
      Map<String, Double> inputs) {
    this(
        power,
        range,
        speed,
        manaMultiplier,
        origin,
        target,
        support,
        emergency,
        reserve,
        inputs,
        null);
  }

  EquipmentCastContext {
    if (!Double.isFinite(power)
        || power < .1
        || power > 4
        || !Double.isFinite(range)
        || range < .1
        || range > 3
        || !Double.isFinite(speed)
        || speed < .1
        || speed > 4
        || !Double.isFinite(manaMultiplier)
        || manaMultiplier < .1
        || manaMultiplier > 10
        || !Double.isFinite(reserve)
        || reserve < 0
        || reserve > 1000000) throw new IllegalArgumentException("Invalid equipment cast context");
    origin = origin == null ? null : origin.clone();
    inputs = inputs == null ? Map.of() : Map.copyOf(inputs);
    if (inputs.size() > 16
        || inputs.entrySet().stream()
            .anyMatch(e ->
                !e.getKey().matches("[a-z_]{1,32}")
                    || e.getValue() == null
                    || !Double.isFinite(e.getValue())))
      throw new IllegalArgumentException("Invalid equipment input");
  }

  @Override
  public Location origin() {
    return origin == null ? null : origin.clone();
  }

  EquipmentCastContext withFunding(EquipmentFunding source) {
    return new EquipmentCastContext(
        power,
        range,
        speed,
        manaMultiplier,
        origin,
        target,
        support,
        emergency,
        reserve,
        inputs,
        source);
  }

  static EquipmentCastContext basic() {
    return new EquipmentCastContext(1, 1, 1, 1, null, null, false, false, 0, Map.of());
  }
}
