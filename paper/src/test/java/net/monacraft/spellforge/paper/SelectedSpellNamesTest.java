package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.junit.jupiter.api.Test;

class SelectedSpellNamesTest {
  UUID owner = UUID.randomUUID();
  Map<UUID, Circuit> circuits = new HashMap<>();
  AtomicLong time = new AtomicLong();
  AtomicInteger reads = new AtomicInteger();
  SelectedSpellNames names =
      new SelectedSpellNames(
          id -> {
            reads.incrementAndGet();
            return Optional.ofNullable(circuits.get(id));
          },
          time::get);

  Circuit circuit(String name) {
    Circuit c = Circuit.empty(owner);
    c =
        new Circuit(
            c.circuitId(), owner, name, 1, 1, List.of(), List.of(), c.createdAt(), c.updatedAt());
    circuits.put(c.circuitId(), c);
    return c;
  }

  @Test
  void switchesImmediatelyAndCachesRepeatedHudTicks() {
    Circuit a = circuit("炎"), b = circuit("氷");
    assertEquals("炎", names.name(owner, a.circuitId() + "@1"));
    assertEquals("炎", names.name(owner, a.circuitId() + "@1"));
    assertEquals(1, reads.get());
    assertEquals("氷", names.name(owner, b.circuitId() + "@1"));
    assertEquals(2, reads.get());
    time.set(TimeUnit.SECONDS.toNanos(3));
    names.name(owner, b.circuitId() + "@1");
    assertEquals(3, reads.get());
  }

  @Test
  void rejectsWrongOwnerStaleRevisionAndMalformedBindings() {
    Circuit a = circuit("炎");
    assertEquals("使用不可", names.name(UUID.randomUUID(), a.circuitId() + "@1"));
    assertEquals("再登録が必要", names.name(owner, a.circuitId() + "@2"));
    assertEquals("使用不可", names.name(owner, "broken"));
    assertEquals("使用不可", names.name(owner, UUID.randomUUID() + "@1"));
    assertEquals("未登録", names.name(owner, null));
  }

  @Test
  void failedNameLookupDoesNotStopTheHud() {
    SelectedSpellNames unavailable =
        new SelectedSpellNames(
            id -> {
              throw new IllegalStateException("database unavailable");
            },
            time::get);
    assertEquals("取得失敗", unavailable.name(owner, UUID.randomUUID() + "@1"));
  }

  @Test
  void logoutClearsCache() {
    Circuit a = circuit("炎");
    String key = a.circuitId() + "@1";
    names.name(owner, key);
    names.remove(owner);
    names.name(owner, key);
    assertEquals(2, reads.get());
    names.clear();
    names.name(owner, key);
    assertEquals(3, reads.get());
  }
}
