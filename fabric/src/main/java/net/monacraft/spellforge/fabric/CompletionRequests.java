package net.monacraft.spellforge.fabric;

import java.util.*;

/** Correlates background library replies so they never navigate away from an input screen. */
final class CompletionRequests {
  private final LinkedHashSet<UUID> pending = new LinkedHashSet<>();

  UUID begin() {
    UUID id = UUID.randomUUID();
    pending.add(id);
    while (pending.size() > 128) pending.removeFirst();
    return id;
  }

  boolean consume(UUID id) {
    return pending.remove(id);
  }

  void clear() {
    pending.clear();
  }
}
