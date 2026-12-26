package net.monacraft.spellforge.paper;

import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.Plugin;

/** Refresh signed lore without touching identity, amount, ownership or circuit data. */
final class FragmentAppearanceListener implements Listener {
  private final Plugin plugin;
  private final DefaultFragmentService fragments;

  FragmentAppearanceListener(Plugin plugin, DefaultFragmentService fragments) {
    this.plugin = plugin;
    this.fragments = fragments;
  }

  private void later(Player player, long ticks, boolean ender) {
    plugin
        .getServer()
        .getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (!player.isOnline()) return;
              for (var item : player.getInventory().getContents())
                fragments.refreshAppearance(item);
              if (ender)
                for (var item : player.getEnderChest().getContents())
                  fragments.refreshAppearance(item);
            },
            ticks);
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    later(e.getPlayer(), 20, true);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void held(PlayerItemHeldEvent e) {
    fragments.refreshAppearance(e.getPlayer().getInventory().getItem(e.getNewSlot()));
  }

  @EventHandler
  public void close(InventoryCloseEvent e) {
    if (e.getPlayer() instanceof Player p) later(p, 1, false);
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void pickup(EntityPickupItemEvent e) {
    if (e.getEntity() instanceof Player p) later(p, 1, false);
  }
}
