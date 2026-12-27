package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class EditorSessionsTest {
  @Test
  void reopeningWindowsAndHelloUseOneConnectionToken() {
    var sessions = new EditorSessions();
    var id = UUID.randomUUID();
    String first = sessions.open(id);
    assertEquals(first, sessions.open(id));
    assertEquals(first, sessions.current(id));
  }

  @Test
  void disconnectRemovesOldTokenAndNextConnectionGetsANewSession() {
    var sessions = new EditorSessions();
    var id = UUID.randomUUID();
    String first = sessions.open(id);
    sessions.close(id);
    assertNull(sessions.current(id));
    assertNotEquals(first, sessions.open(id));
  }

  @Test
  void PlayersHaveIndependentConnections() {
    var s = new EditorSessions();
    UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    String x = s.open(a), y = s.open(b);
    assertNotEquals(x, y);
    s.close(a);
    assertEquals(y, s.current(b));
  }
}
