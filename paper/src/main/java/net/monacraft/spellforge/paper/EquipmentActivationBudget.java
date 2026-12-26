package net.monacraft.spellforge.paper;

import java.util.*;

/** Shared by every equipment effect in one tick, including chains and resonance. */
final class EquipmentActivationBudget {
  private final int perPlayer, global;
  private int tick = Integer.MIN_VALUE, total;
  private final Map<UUID, Integer> used = new HashMap<>();

  EquipmentActivationBudget(int perPlayer, int global) {
    this.perPlayer = Math.max(1, perPlayer);
    this.global = Math.max(this.perPlayer, global);
  }

  boolean consume(UUID owner, int currentTick, int cost, boolean operator) {
    if (cost < 0) return false;
    if (operator) return true;
    if (currentTick != tick) {
      tick = currentTick;
      total = 0;
      used.clear();
    }
    long next = (long) used.getOrDefault(owner, 0) + cost;
    if (next > perPlayer || (long) total + cost > global) return false;
    used.put(owner, (int) next);
    total += cost;
    return true;
  }
}
