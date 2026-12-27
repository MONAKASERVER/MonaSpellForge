package net.monacraft.spellforge.fabric;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class SaveBeforePlayTest {
  @Test
  void cleanPlayDoesNotWrite() {
    var g = new SaveBeforePlay();
    assertEquals(SaveBeforePlay.Action.ENTER_PLAY, g.request(false, false));
    assertFalse(g.pending());
  }

  @Test
  void dirtyPlayWaitsForMatchingSuccessfulSave() {
    var g = new SaveBeforePlay();
    assertEquals(SaveBeforePlay.Action.SAVE, g.request(true, false));
    UUID id = UUID.randomUUID();
    g.sent(id, 1000);
    assertFalse(g.saved(UUID.randomUUID()));
    assertTrue(g.pending());
    assertTrue(g.saved(id));
    assertFalse(g.saved(id));
  }

  @Test
  void repeatedPlayDoesNotSendAnotherWrite() {
    var g = new SaveBeforePlay();
    g.request(true, false);
    UUID id = UUID.randomUUID();
    g.sent(id, 0);
    assertEquals(SaveBeforePlay.Action.WAIT, g.request(true, true));
    assertTrue(g.saved(id));
  }

  @Test
  void manualSaveCanBeAwaitedBeforePlaying() {
    var g = new SaveBeforePlay();
    UUID id = UUID.randomUUID();
    g.sent(id, 0);
    assertEquals(SaveBeforePlay.Action.WAIT, g.request(true, true));
    assertTrue(g.saved(id));
  }

  @Test
  void failedSaveNeverEntersPlay() {
    var g = new SaveBeforePlay();
    g.request(true, false);
    UUID id = UUID.randomUUID();
    g.sent(id, 0);
    g.failed(id);
    assertFalse(g.saved(id));
    assertFalse(g.pending());
    assertEquals(SaveBeforePlay.Action.SAVE, g.request(true, false));
  }

  @Test
  void timeoutReleasesUiAndIgnoresLateResult() {
    var g = new SaveBeforePlay();
    g.request(true, false);
    UUID id = UUID.randomUUID();
    g.sent(id, 1000);
    assertFalse(g.timeout(30999));
    assertTrue(g.timeout(31000));
    assertTrue(g.ignored(id));
    assertFalse(g.saved(id));
    assertFalse(g.pending());
  }

  @Test
  void failedSendCancelsOldPlayIntent() {
    var g = new SaveBeforePlay();
    g.request(true, false);
    g.cancelPlay();
    UUID manual = UUID.randomUUID();
    g.sent(manual, 0);
    assertFalse(g.saved(manual));
  }
}
