package net.monacraft.spellforge.compiler;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.model.SpellPages;
import org.junit.jupiter.api.Test;

class SpellPagesTest {
  @Test
  void allThirtyTwoEntriesAreMappedExactlyOnceAndEmptyPagesCannotSelect() {
    Set<Integer> ids = new HashSet<>();
    for (int p = 0; p < 4; p++) {
      assertEquals(8, SpellPages.size(p, 32));
      for (int i = 0; i < 8; i++) assertTrue(ids.add(SpellPages.global(p, i, 32)));
    }
    assertEquals(32, ids.size());
    assertEquals(31, SpellPages.global(3, 7, 32));
    assertEquals(1, SpellPages.size(1, 9));
    assertEquals(-1, SpellPages.global(1, 1, 9));
    assertEquals(0, SpellPages.size(3, 9));
    assertEquals(-1, SpellPages.global(-1, 0, 32));
    assertEquals(-1, SpellPages.global(4, 0, 40));
    assertEquals(8, SpellPages.size(3, 100));
  }
}
