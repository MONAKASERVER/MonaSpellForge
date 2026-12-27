package net.monacraft.spellforge.paper;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.monacraft.spellforge.model.CustomFragmentInfo;

/** Split private-body-free summaries to stay within the plugin channel's payload bound. */
final class CustomFragmentMetadata {
  static List<String> batches(
      Map<String, String> names, Map<String, CustomFragmentInfo> infos, Gson gson) {
    return batches(names, infos, Map.of(), gson);
  }

  static List<String> batches(
      Map<String, String> names,
      Map<String, CustomFragmentInfo> infos,
      Map<String, Boolean> hidden,
      Gson gson) {
    var keys = new LinkedHashSet<>(names.keySet());
    keys.addAll(infos.keySet());
    keys.addAll(hidden.keySet());
    var result = new ArrayList<String>();
    JsonObject batch = empty();
    for (String key : keys) {
      add(batch, key, names, infos, hidden, gson);
      if (batch.toString().getBytes(StandardCharsets.UTF_8).length > 23000) {
        batch.getAsJsonObject("customNames").remove(key);
        batch.getAsJsonObject("customInfo").remove(key);
        batch.getAsJsonObject("customHidden").remove(key);
        if (batch.getAsJsonObject("customNames").size()
                + batch.getAsJsonObject("customInfo").size()
                + batch.getAsJsonObject("customHidden").size()
            > 0) result.add(batch.toString());
        batch = empty();
        add(batch, key, names, infos, hidden, gson);
        if (batch.toString().getBytes(StandardCharsets.UTF_8).length > 23000)
          throw new IllegalArgumentException("創造欠片の説明が長すぎます");
      }
    }
    if (batch.getAsJsonObject("customNames").size()
            + batch.getAsJsonObject("customInfo").size()
            + batch.getAsJsonObject("customHidden").size()
        > 0) result.add(batch.toString());
    return result;
  }

  private static JsonObject empty() {
    var x = new JsonObject();
    x.addProperty("appendNames", true);
    x.add("customNames", new JsonObject());
    x.add("customInfo", new JsonObject());
    x.add("customHidden", new JsonObject());
    return x;
  }

  private static void add(
      JsonObject batch,
      String key,
      Map<String, String> names,
      Map<String, CustomFragmentInfo> infos,
      Map<String, Boolean> hidden,
      Gson gson) {
    if (hidden.containsKey(key))
      batch.getAsJsonObject("customHidden").addProperty(key, hidden.get(key));
    if (names.containsKey(key))
      batch.getAsJsonObject("customNames").addProperty(key, names.get(key));
    if (infos.containsKey(key))
      batch.getAsJsonObject("customInfo").add(key, gson.toJsonTree(infos.get(key)));
  }
}
