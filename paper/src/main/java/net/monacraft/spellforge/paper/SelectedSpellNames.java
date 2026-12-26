package net.monacraft.spellforge.paper;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.*;
import net.monacraft.spellforge.model.SpellModel.Circuit;

/** HUD-only bounded-per-online-player cache. Equipment/selection changes resolve immediately. */
final class SelectedSpellNames {
  private record Cached(String entry, long expires, String name) {}

  private final Map<UUID, Cached> cache = new HashMap<>();
  private final Function<UUID, Optional<Circuit>> lookup;
  private final LongSupplier clock;

  SelectedSpellNames(Function<UUID, Optional<Circuit>> lookup, LongSupplier clock) {
    this.lookup = lookup;
    this.clock = clock;
  }

  String name(UUID owner, String entry) {
    if (entry == null || entry.isBlank()) return "未登録";
    long now = clock.getAsLong();
    Cached previous = cache.get(owner);
    if (previous != null && previous.entry.equals(entry) && now - previous.expires < 0)
      return previous.name;
    String name = "使用不可";
    try {
      String[] parts = entry.split("@", 2);
      UUID id = UUID.fromString(parts[0]);
      long revision = Long.parseLong(parts[1]);
      Circuit circuit = lookup.apply(id).filter(c -> c.ownerId().equals(owner)).orElse(null);
      if (circuit != null) name = circuit.revision() == revision ? circuit.name() : "再登録が必要";
    } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
    } catch (RuntimeException unavailable) {
      name = "取得失敗";
    }
    cache.put(owner, new Cached(entry, now + TimeUnit.SECONDS.toNanos(2), name));
    return name;
  }

  void remove(UUID owner) {
    cache.remove(owner);
  }

  void clear() {
    cache.clear();
  }
}
