package net.monacraft.spellforge.paper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Selection is tied to an equipment instance and circuit, so edits cannot shift it to another spell. */
final class EquipmentSelections {
    private final Map<UUID, LinkedHashMap<String, String>> players = new HashMap<>();
    int index(UUID owner, String instance, List<String> slots) {
        String selected = players.getOrDefault(owner, new LinkedHashMap<>()).get(instance);
        if (selected != null) for (int i = 0; i < slots.size(); i++) if (id(slots.get(i)).equals(selected)) return i;
        return 0;
    }
    void select(UUID owner, String instance, List<String> slots, int index) {
        if (index < 0 || index >= slots.size()) return;
        var items = players.computeIfAbsent(owner, ignored -> new LinkedHashMap<>());
        items.put(instance, id(slots.get(index)));
        if (items.size() > 128) items.remove(items.keySet().iterator().next());
    }
    void remove(UUID owner) { players.remove(owner); }
    void clear() { players.clear(); }
    private static String id(String entry) { return entry.split("@", 2)[0]; }
}
