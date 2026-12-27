package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.model.SpellPages;

/** Immutable mapping from a native form button to its captured, server-owned circuit UUID. */
record BedrockSpellPage(int page, int total, List<Entry> entries) {
  record Entry(UUID circuitId, String name, int number, boolean selected) {}

  BedrockSpellPage {
    entries = List.copyOf(entries);
  }

  static BedrockSpellPage of(List<Circuit> active, UUID selected, int requested) {
    int page = Math.clamp(requested, 0, SpellPages.PAGES - 1),
        total = Math.min(active.size(), SpellPages.MAX);
    var entries = new ArrayList<Entry>();
    for (int local = 0; local < SpellPages.size(page, total); local++) {
      int global = SpellPages.global(page, local, total);
      Circuit c = active.get(global);
      entries.add(new Entry(c.circuitId(), c.name(), global + 1, c.circuitId().equals(selected)));
    }
    return new BedrockSpellPage(page, total, entries);
  }
}
