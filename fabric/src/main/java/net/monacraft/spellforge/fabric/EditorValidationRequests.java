package net.monacraft.spellforge.fabric;

import java.util.*;

final class EditorValidationRequests {
  private final Map<UUID, String> pending = new LinkedHashMap<>();

  void begin(UUID id, String snapshot) {
    pending.put(id, snapshot);
    while (pending.size() > 16) pending.remove(pending.keySet().iterator().next());
  }

  boolean accepts(UUID id, String current) {
    String source = pending.remove(id);
    return source != null && source.equals(current);
  }
}
