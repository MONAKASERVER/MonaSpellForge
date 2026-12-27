package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.stream.IntStream;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.junit.jupiter.api.Test;

class BedrockSpellPageTest {
  @Test
  void mapsFourPagesToDistinctCapturedCircuitIds() {
    UUID owner = UUID.randomUUID();
    var list = IntStream.range(0, 32).mapToObj(i -> Circuit.empty(owner)).toList();
    var seen = new HashSet<UUID>();
    for (int page = 0; page < 4; page++) {
      var view = BedrockSpellPage.of(list, list.get(25).circuitId(), page);
      assertEquals(8, view.entries().size());
      for (int i = 0; i < 8; i++) {
        var entry = view.entries().get(i);
        assertEquals(list.get(page * 8 + i).circuitId(), entry.circuitId());
        assertEquals(page * 8 + i + 1, entry.number());
        assertEquals(page * 8 + i == 25, entry.selected());
        assertTrue(seen.add(entry.circuitId()));
      }
    }
    assertEquals(32, seen.size());
  }

  @Test
  void emptySparseAndOutOfRangePagesAreSafe() {
    var list = List.of(Circuit.empty(UUID.randomUUID()));
    assertTrue(BedrockSpellPage.of(List.of(), null, 0).entries().isEmpty());
    assertEquals(1, BedrockSpellPage.of(list, null, -10).entries().size());
    assertTrue(BedrockSpellPage.of(list, null, 99).entries().isEmpty());
    assertThrows(
        UnsupportedOperationException.class,
        () -> BedrockSpellPage.of(list, null, 0).entries().clear());
  }
}
