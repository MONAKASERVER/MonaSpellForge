package net.monacraft.spellforge.catalog;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Explicit runtime descriptions; missing entries fail rather than showing a placeholder. */
final class ExpansionDescriptions {
  private static final Map<String, String> VALUES = load();

  static String get(String id) {
    String value = VALUES.get(id);
    if (value == null) throw new IllegalArgumentException("Missing fragment description: " + id);
    return value;
  }

  private static Map<String, String> load() {
    var values = new LinkedHashMap<String, String>();
    try (var stream =
        ExpansionDescriptions.class.getResourceAsStream("expansion-descriptions.tsv")) {
      if (stream == null) throw new IllegalStateException("Missing expansion descriptions");
      try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
        for (String line; (line = reader.readLine()) != null; ) {
          if (line.isBlank() || line.startsWith("#")) continue;
          var parts = line.split("\t", 2);
          if (parts.length != 2
              || parts[1].isBlank()
              || values.putIfAbsent(parts[0], parts[1]) != null)
            throw new IllegalStateException("Invalid or duplicate description");
        }
      }
    } catch (IOException error) {
      throw new ExceptionInInitializerError(error);
    }
    var ids = new HashSet<String>();
    ExpansionCatalog.ALL.forEach(e -> ids.add(e.id()));
    if (!values.keySet().equals(ids))
      throw new IllegalStateException("Description catalog mismatch");
    return Map.copyOf(values);
  }

  private ExpansionDescriptions() {}
}
