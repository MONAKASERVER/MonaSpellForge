package net.monacraft.spellforge.paper;

import java.util.*;

/** One response per current player form, including delayed replies after logout or navigation. */
final class BedrockFormGate {
  record Ticket(UUID owner, UUID nonce, long expires) {}

  private final Map<UUID, Ticket> current = new HashMap<>();

  Ticket open(UUID owner, long now) {
    Ticket ticket = new Ticket(owner, UUID.randomUUID(), now + 120000);
    current.put(owner, ticket);
    return ticket;
  }

  boolean consume(Ticket ticket, long now) {
    if (!ticket.equals(current.get(ticket.owner()))) return false;
    current.remove(ticket.owner());
    return now <= ticket.expires();
  }

  boolean pending(UUID owner,long now){var ticket=current.get(owner);return ticket!=null&&now<=ticket.expires();}

  void remove(UUID owner) {
    current.remove(owner);
  }

  void clear() {
    current.clear();
  }
}
