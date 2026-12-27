package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;
import org.junit.jupiter.api.Test;

class EditorSessionFramesTest {
  @Test
  void retainedWindowUsesCurrentSessionWithoutChangingRequestOrDraft() {
    UUID id = UUID.randomUUID(), circuit = UUID.randomUUID();
    var frame = new Frame(Type.SAVE_REQ, id, "old", circuit, 41, "unsaved graph");
    var result = EditorSessionFrames.current(frame, "current");
    assertEquals("current", result.sessionToken());
    assertEquals(id, result.requestId());
    assertEquals(circuit, result.circuitId());
    assertEquals(41, result.baseRevision());
    assertEquals("unsaved graph", result.payload());
  }

  @Test
  void helloRemainsSessionless() {
    var frame = new Frame(Type.HELLO, UUID.randomUUID(), "", null, 0, "capabilities");
    assertSame(frame, EditorSessionFrames.current(frame, "old"));
  }
}
