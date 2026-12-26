package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class BedrockFormGateTest {
  @Test
  void duplicateAndOldRepliesCannotExecuteTwice() {
    var gate = new BedrockFormGate();
    var owner = UUID.randomUUID();
    var old = gate.open(owner, 0);
    var next = gate.open(owner, 1);
    assertFalse(gate.consume(old, 2));
    assertTrue(gate.consume(next, 2));
    assertFalse(gate.consume(next, 2));
  }

  @Test
  void logoutAndExpiryRevokeCallbacks() {
    var gate = new BedrockFormGate();
    var p = UUID.randomUUID();
    var ticket = gate.open(p, 0);
    gate.remove(p);
    assertFalse(gate.consume(ticket, 1));
    ticket = gate.open(p, 2);
    assertFalse(gate.consume(ticket, 120003));
  }

  @Test
  void playerSessionsAreIndependent() {
    var gate = new BedrockFormGate();
    var a = gate.open(UUID.randomUUID(), 0);
    var b = gate.open(UUID.randomUUID(), 0);
    assertTrue(gate.consume(a, 1));
    assertTrue(gate.consume(b, 1));
  }
}
