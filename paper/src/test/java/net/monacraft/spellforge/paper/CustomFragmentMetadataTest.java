package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.monacraft.spellforge.model.CustomFragmentInfo;
import org.junit.jupiter.api.Test;

class CustomFragmentMetadataTest {
  @Test
  void boundedChunksRetainAllNamesAndPublicStatsWithoutPrivateBodies() {
    var names = new LinkedHashMap<String, String>();
    var infos = new LinkedHashMap<String, CustomFragmentInfo>();
    for (int i = 0; i < 255; i++) {
      String id = UUID.randomUUID().toString();
      names.put(id, "名".repeat(64));
      infos.put(
          id,
          new CustomFragmentInfo(
              "名".repeat(64), "説明".repeat(128), 1, 25, 19200, 19200, 1, 83, 383, true, true, ""));
    }
    var hidden = new HashMap<String, Boolean>();
    names.keySet().forEach(id -> hidden.put(id, true));
    var batches = CustomFragmentMetadata.batches(names, infos, hidden, new Gson());
    assertTrue(batches.size() > 1);
    int n = 0;
    for (String json : batches) {
      assertTrue(json.getBytes(StandardCharsets.UTF_8).length <= 23000);
      var data = JsonParser.parseString(json).getAsJsonObject();
      assertTrue(data.get("appendNames").getAsBoolean());
      n += data.getAsJsonObject("customInfo").size();
      assertEquals(
          data.getAsJsonObject("customInfo").size(), data.getAsJsonObject("customHidden").size());
      data.getAsJsonObject("customHidden")
          .entrySet()
          .forEach(e -> assertTrue(e.getValue().getAsBoolean()));
      assertFalse(json.contains("\"body\""));
      assertFalse(json.contains("fragmentInstanceId"));
    }
    assertEquals(255, n);
  }
}
