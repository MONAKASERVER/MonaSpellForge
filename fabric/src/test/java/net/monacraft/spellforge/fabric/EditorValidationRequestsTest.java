package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class EditorValidationRequestsTest {
  @Test
  void resultForOldGraphCannotMarkEditedGraphValid() {
    var requests = new EditorValidationRequests();
    UUID id = UUID.randomUUID();
    requests.begin(id, "old graph");
    assertFalse(requests.accepts(id, "edited graph"));
  }

  @Test
  void matchingResultsAreConsumedOnceEvenOutOfOrder() {
    var requests = new EditorValidationRequests();
    UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    requests.begin(a, "a");
    requests.begin(b, "b");
    assertTrue(requests.accepts(b, "b"));
    assertTrue(requests.accepts(a, "a"));
    assertFalse(requests.accepts(a, "a"));
  }
}
