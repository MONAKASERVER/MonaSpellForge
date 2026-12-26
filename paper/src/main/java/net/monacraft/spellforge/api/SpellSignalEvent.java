package net.monacraft.spellforge.api;

import java.util.Set;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * Server-side integration point for dodge, transformation and allowlisted world-event providers.
 */
public final class SpellSignalEvent extends Event {
  private static final HandlerList HANDLERS = new HandlerList();
  private final Player player;
  private final String signal;

  public SpellSignalEvent(Player player, String signal) {
    if (!Set.of("ON_DODGE", "ON_TRANSFORM", "ON_GLOBAL_EVENT", "ON_ADMIN_COMMAND").contains(signal))
      throw new IllegalArgumentException("Unsupported spell signal");
    this.player = java.util.Objects.requireNonNull(player);
    this.signal = signal;
  }

  public Player player() {
    return player;
  }

  public String signal() {
    return signal;
  }

  @Override
  public HandlerList getHandlers() {
    return HANDLERS;
  }

  public static HandlerList getHandlerList() {
    return HANDLERS;
  }
}
