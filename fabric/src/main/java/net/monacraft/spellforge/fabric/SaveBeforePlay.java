package net.monacraft.spellforge.fabric;

import java.util.*;

/** A play transition belongs to one acknowledged write; no automatic retry of writes. */
final class SaveBeforePlay {
  enum Action {
    ENTER_PLAY,
    SAVE,
    WAIT
  }

  private boolean requested;
  private UUID pending;
  private long deadline;
  private final Set<UUID> expired = new LinkedHashSet<>();

  Action request(boolean dirty, boolean writing) {
    if (writing) {
      requested = true;
      return Action.WAIT;
    }
    if (dirty) {
      requested = true;
      return Action.SAVE;
    }
    requested = false;
    return Action.ENTER_PLAY;
  }

  void sent(UUID id, long now) {
    pending = id;
    deadline = now + 30_000;
  }

  boolean pending() {
    return pending != null;
  }

  boolean matches(UUID id) {
    return pending != null && pending.equals(id);
  }

  boolean ignored(UUID id) {
    return expired.contains(id);
  }

  boolean saved(UUID id) {
    if (!matches(id)) return false;
    boolean enter = requested;
    pending = null;
    requested = false;
    return enter;
  }

  void failed(UUID id) {
    if (matches(id)) {
      pending = null;
      requested = false;
    }
  }

  void cancelPlay() {
    requested = false;
  }

  boolean timeout(long now) {
    if (pending == null || now < deadline) return false;
    expired.add(pending);
    while (expired.size() > 16) expired.remove(expired.iterator().next());
    pending = null;
    requested = false;
    return true;
  }
}
