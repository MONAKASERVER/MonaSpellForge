package net.monacraft.spellforge.paper;

import com.google.gson.Gson;
import net.monacraft.spellforge.model.SpellModel.OwnedFragment;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compacts the EditorPalette JSON to fit within SpellForgeProtocol's 24,000-byte string limit
 * (preserving at least one copy of each distinct (fragmentId, level) group first, then filling
 * remaining copies round-robin until the byte budget is reached).
 */
final class EditorPalettePayload {
    private static final byte[] PREFIX = "{\"fragments\":[".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SUFFIX = "]}".getBytes(StandardCharsets.UTF_8);

    record Key(String fragmentId, int level,String identity) {}

    record Result(String payload, int included, int total, int groups, int bytes, boolean compacted) {}

    private EditorPalettePayload() {}

    static Result fit(List<OwnedFragment> all, Gson gson, int maxBytes) {
        if (maxBytes < PREFIX.length + SUFFIX.length) {
            throw new IllegalArgumentException("Palette budget is too small");
        }
        Map<Key, ArrayDeque<OwnedFragment>> buckets = new LinkedHashMap<>();
        for (OwnedFragment f : all) {
            buckets.computeIfAbsent(new Key(f.fragmentId(), f.level(),f.fragmentId().equals("CUSTOM_FRAGMENT")?f.instanceId().toString():""), ignored -> new ArrayDeque<>()).add(f);
        }

        List<String> encoded = new ArrayList<>();
        int usedBytes = PREFIX.length + SUFFIX.length;
        int groupsIncluded = 0;

        // Pass 1: include at least one copy of every (fragmentId, level) group
        for (ArrayDeque<OwnedFragment> queue : buckets.values()) {
            OwnedFragment first = queue.peekFirst();
            if (first == null) continue;
            String json = gson.toJson(first);
            int add = json.getBytes(StandardCharsets.UTF_8).length + (encoded.isEmpty() ? 0 : 1);
            if (usedBytes + add <= maxBytes) {
                queue.pollFirst();
                encoded.add(json);
                usedBytes += add;
                groupsIncluded++;
            }
        }

        // Pass 2: fill additional copies round-robin while within byte budget
        boolean progress = true;
        while (progress) {
            progress = false;
            for (ArrayDeque<OwnedFragment> queue : buckets.values()) {
                OwnedFragment next = queue.peekFirst();
                if (next == null) continue;
                String json = gson.toJson(next);
                int add = json.getBytes(StandardCharsets.UTF_8).length + (encoded.isEmpty() ? 0 : 1);
                if (usedBytes + add <= maxBytes) {
                    queue.pollFirst();
                    encoded.add(json);
                    usedBytes += add;
                    progress = true;
                }
            }
        }

        StringBuilder sb = new StringBuilder(usedBytes + 16);
        sb.append("{\"fragments\":[");
        for (int i = 0; i < encoded.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(encoded.get(i));
        }
        sb.append("]}");
        String payload = sb.toString();
        int finalBytes = payload.getBytes(StandardCharsets.UTF_8).length;
        return new Result(payload, encoded.size(), all.size(), groupsIncluded, finalBytes, encoded.size() < all.size());
    }
}
