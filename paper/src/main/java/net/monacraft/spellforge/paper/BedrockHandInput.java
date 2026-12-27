package net.monacraft.spellforge.paper;

/** Per-player input arbitration shared by Bedrock use, swing and form/command casting. */
final class BedrockHandInput {
  private long firstSneak = -1, lastCast = -1, mutedUntil, miningUntil, selectorUntil;
  private boolean sneaking;

  boolean sneak(boolean down, long now) {
    if (!down) {
      sneaking = false;
      return false;
    }
    if (sneaking) return false;
    sneaking = true;
    if (now < selectorUntil) return false;
    if (firstSneak >= 0 && now >= firstSneak && now - firstSneak <= 700) {
      firstSneak = -1;
      selectorUntil = now + 700;
      mute(now);
      return true;
    }
    firstSneak = now;
    return false;
  }

  void resetGesture() {
    firstSneak = -1;
    sneaking = false;
  }

  void mute(long now) {
    mutedUntil = Math.max(mutedUntil, now + 350);
  }

  void mining(long now) {
    miningUntil = Math.max(miningUntil, now + 350);
  }

  boolean cast(long now, boolean physical) {
    if (physical && (now < mutedUntil || now < miningUntil)) return false;
    if (lastCast >= 0 && (now < lastCast || now - lastCast < 250)) return false;
    lastCast = now;
    return true;
  }
}
