package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MultiActiveSpellTest {
  @TempDir Path temp;

  @Test
  void thirtyTwoSlotsPersistSelectionRejectForeignIdsAndReuseFreedSlots() throws Exception {
    UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID();
    var saved = new ArrayList<Circuit>();
    try (var db = new SpellDatabase(temp.resolve("db"))) {
      for (int i = 0; i < 35; i++) saved.add(db.save(Circuit.empty(owner), 0));
      assertEquals(32, db.activeCircuits(owner).size());
      assertFalse(db.setCircuitActive(saved.get(32).circuitId(), owner, true));
      assertFalse(db.selectCircuit(stranger, saved.getFirst().circuitId()));
      assertFalse(db.selectCircuit(owner, saved.get(32).circuitId()));
      assertTrue(db.selectCircuit(owner, saved.get(17).circuitId()));
      assertEquals(saved.get(17).circuitId(), db.activeCircuit(owner).orElseThrow().circuitId());
      db.save(saved.get(10), 1);
      assertEquals(32, db.activeCircuits(owner).size());
      assertTrue(db.setCircuitActive(saved.get(3).circuitId(), owner, false));
      assertTrue(db.setCircuitActive(saved.get(32).circuitId(), owner, true));
      assertEquals(saved.get(32).circuitId(), db.activeCircuits(owner).get(3).circuitId());
      assertTrue(db.selectCircuit(owner, saved.get(17).circuitId()));
    }
    try (var db = new SpellDatabase(temp.resolve("db"))) {
      assertEquals(32, db.activeCircuits(owner).size());
      assertEquals(saved.get(17).circuitId(), db.activeCircuit(owner).orElseThrow().circuitId());
      db.setCircuitActive(saved.get(17).circuitId(), owner, false);
      assertNotEquals(saved.get(17).circuitId(), db.activeCircuit(owner).orElseThrow().circuitId());
    }
  }

  @Test
  void savingIncompleteDraftDoesNotSelectOrDisablePreviouslyEnabledSpells() throws Exception {
    UUID owner = UUID.randomUUID();
    try (var db = new SpellDatabase(temp.resolve("draft"))) {
      var first = db.save(Circuit.empty(owner), 0);
      var second = db.save(Circuit.empty(owner), 0);
      db.selectCircuit(owner, first.circuitId());
      var draft = db.saveEmbedded(Circuit.empty(owner), 0, Set.of(), List.of(), false);
      assertFalse(db.circuitActive(owner, draft.circuitId()));
      assertEquals(2, db.activeCircuits(owner).size());
      assertEquals(first.circuitId(), db.activeCircuit(owner).orElseThrow().circuitId());
    }
  }
}
