package net.monacraft.spellforge.equipment;

import java.util.UUID;

/** Pure tuning functions; runtime effects always use the shared spell budgets and real mana. */
public final class EquipmentDynamics {
  public record Focus(double power, double range, double speed, double mana) {}

  public static Focus wand(int nodes, int rapidShots) {
    double cost = nodes <= 12 ? .85 : 1.15;
    return new Focus(1, 1, 1.3, cost * (1 + Math.min(20, Math.max(0, rapidShots)) * .06));
  }

  public static double charge(int heldTicks, int lostTicks) {
    return Math.max(0, Math.min(1, (heldTicks - Math.max(0, lostTicks)) / 60.0));
  }

  public static Focus staff(double fraction) {
    double t = Math.max(0, Math.min(1, fraction));
    return new Focus(1 + 1.5 * t, 1 + .5 * t, 1 + .75 * t, 1 + 1.8 * t);
  }

  public record Combo(UUID target, int count, long lastHit) {
    public static Combo hit(Combo previous, UUID target, long now) {
      int retained =
          previous != null && previous.target.equals(target) ? previous.remaining(now) : 0;
      int count = Math.min(10, retained + 1);
      return new Combo(target, count, now);
    }

    public int remaining(long now) {
      return Math.max(0, count - (int) Math.max(0, (now - lastHit - 3000) / 1000));
    }
  }

  public static Focus dagger(int combo) {
    return new Focus(
        Math.min(1.4, .6 + Math.max(0, combo) * .08), 1, 1, .8 + Math.max(0, combo) * .04);
  }

  private EquipmentDynamics() {}
}
