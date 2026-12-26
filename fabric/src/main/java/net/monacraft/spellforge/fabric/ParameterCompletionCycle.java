package net.monacraft.spellforge.fabric;

import java.util.*;
import net.monacraft.spellforge.catalog.ParameterSuggestions;

/** Pure completion state: cycling keeps the original prefix, not the inserted candidate. */
final class ParameterCompletionCycle {
  private final String key, original;
  private final int cursor;
  private final List<ParameterSuggestions.Option> options;
  private int index = -1;

  ParameterCompletionCycle(
      String key, String original, int cursor, List<ParameterSuggestions.Option> options) {
    this.key = key;
    this.original = original;
    this.cursor = cursor;
    this.options = List.copyOf(options);
  }

  List<ParameterSuggestions.Option> options() {
    return options;
  }

  int index() {
    return index;
  }

  ParameterSuggestions.Replacement select(int i) {
    if (options.isEmpty()) throw new IllegalStateException("No candidates");
    index = Math.floorMod(i, options.size());
    return ParameterSuggestions.replace(key, original, cursor, options.get(index).value());
  }

  ParameterSuggestions.Replacement cycle(boolean reverse) {
    return select(index < 0 ? (reverse ? options.size() - 1 : 0) : index + (reverse ? -1 : 1));
  }
}
