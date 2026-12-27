package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BedrockHandInputTest {
  @Test
  void doubleSneakRequiresReleaseAndHasMenuCooldown() {
    var in = new BedrockHandInput();
    assertFalse(in.sneak(true, 1000));
    assertFalse(in.sneak(true, 1100));
    assertFalse(in.sneak(false, 1200));
    assertTrue(in.sneak(true, 1300));
    in.sneak(false, 1400);
    assertFalse(in.sneak(true, 1500));
  }

  @Test
  void aSlowSecondSneakDoesNotOpenSelector() {
    var in = new BedrockHandInput();
    in.sneak(true, 1000);
    in.sneak(false, 1100);
    assertFalse(in.sneak(true, 1800));
    in.sneak(false, 1850);
    assertTrue(in.sneak(true, 1900));
  }

  @Test
  void useSwingAndMenuShareOneCastWindow() {
    var in = new BedrockHandInput();
    assertTrue(in.cast(1000, true));
    assertFalse(in.cast(1050, true));
    assertFalse(in.cast(1100, false));
    assertTrue(in.cast(1250, true));
  }

  @Test
  void miningSuppressesPhysicalInputButNotExplicitCast() {
    var in = new BedrockHandInput();
    in.mining(1000);
    assertFalse(in.cast(1100, true));
    assertTrue(in.cast(1100, false));
    assertFalse(in.cast(1349, true));
    assertTrue(in.cast(1450, true));
  }

  @Test
  void formClosingMutesPhysicalGesturesAndResetBreaksDoubleSneak() {
    var in = new BedrockHandInput();
    in.mute(1000);
    assertFalse(in.cast(1349, true));
    assertTrue(in.cast(1350, true));
    in.sneak(true, 2000);
    in.resetGesture();
    assertFalse(in.sneak(true, 2100));
  }
}
