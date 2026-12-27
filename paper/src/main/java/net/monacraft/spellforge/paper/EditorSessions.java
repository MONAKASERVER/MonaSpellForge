package net.monacraft.spellforge.paper;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One editor session per player connection, shared by every open screen. */
final class EditorSessions {
  private final ConcurrentHashMap<UUID, String> tokens = new ConcurrentHashMap<>();

  String open(UUID player) {
    return tokens.computeIfAbsent(player, id -> UUID.randomUUID().toString());
  }

  String current(UUID player) {
    return tokens.get(player);
  }

  void close(UUID player) {
    tokens.remove(player);
  }
}
