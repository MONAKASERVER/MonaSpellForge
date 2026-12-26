package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class CompletionRequestsTest {
  @Test
  void acceptsOutOfOrderRepliesOnlyOnce() {
    var requests = new CompletionRequests();
    var first = requests.begin();
    var second = requests.begin();
    assertTrue(requests.consume(first));
    assertTrue(requests.consume(second));
    assertFalse(requests.consume(first));
    assertFalse(requests.consume(UUID.randomUUID()));
  }

  @Test
  void sessionResetDropsCachedRequests() {
    var requests = new CompletionRequests();
    var id = requests.begin();
    requests.clear();
    assertFalse(requests.consume(id));
  }
}
