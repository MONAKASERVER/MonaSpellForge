package net.monacraft.spellforge.paper;

import java.util.*;
import java.util.function.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.*;
import org.bukkit.plugin.Plugin;

/** Native Bedrock gestures only; no equipment, client mod or custom key packet required. */
final class BedrockSpellControls implements Listener, AutoCloseable {
  private final Plugin plugin;
  private final Predicate<Player> bedrock, formOpen;
  private final Consumer<Player> selector;
  private final SpellDatabase database;
  private final DefaultSpellService spells;
  private final Map<UUID, BedrockHandInput> inputs = new HashMap<>();
  private final Map<UUID, Boolean> tapEnabled = new HashMap<>();
  private boolean closed;

  BedrockSpellControls(
      Plugin plugin,
      Predicate<Player> bedrock,
      Predicate<Player> formOpen,
      Consumer<Player> selector,
      SpellDatabase database,
      DefaultSpellService spells) {
    this.plugin = plugin;
    this.bedrock = bedrock;
    this.formOpen = formOpen;
    this.selector = selector;
    this.database = database;
    this.spells = spells;
  }

  private long now() {
    return System.nanoTime() / 1_000_000;
  }

  private BedrockHandInput input(Player p) {
    return inputs.computeIfAbsent(p.getUniqueId(), ignored -> new BedrockHandInput());
  }

  private boolean eligible(Player p) {
    return !closed
        && p.isOnline()
        && !p.isDead()
        && p.getGameMode() != GameMode.SPECTATOR
        && p.hasPermission("monaspellforge.use")
        && p.hasPermission("monaspellforge.cast")
        && bedrock.test(p);
  }

  private boolean empty(Player p) {
    return p.getInventory().getItemInMainHand().getType().isAir();
  }

  private boolean free(Player p) {
    return !formOpen.test(p) && p.getOpenInventory().getType() == InventoryType.CRAFTING;
  }

  boolean enabled(Player p) {
    return tapEnabled.computeIfAbsent(p.getUniqueId(), database::bedrockTapCast);
  }

  void enabled(Player p, boolean value) {
    database.bedrockTapCast(p.getUniqueId(), value);
    tapEnabled.put(p.getUniqueId(), value);
    input(p).mute(now());
  }

  void afterForm(Player p) {
    input(p).mute(now());
  }

  void castFromMenu(Player p) {
    cast(p, false);
  }

  private void cast(Player p, boolean physical) {
    if (!eligible(p) || physical && (!empty(p) || !free(p) || !enabled(p))) return;
    if (!input(p).cast(now(), physical)) return;
    var result = spells.castActive(p, "RIGHT_CLICK");
    if (!result.accepted() || !physical)
      p.sendMessage(
          Component.text(
              result.message(), result.accepted() ? NamedTextColor.AQUA : NamedTextColor.RED));
  }

  /** Returns true when this native empty-hand use has been handled, including OFF/debounce. */
  boolean handUse(Player p) {
    if (!bedrock.test(p) || !empty(p)) return false;
    cast(p, true);
    return true;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void sneak(PlayerToggleSneakEvent e) {
    Player p = e.getPlayer();
    if (!eligible(p)
        || !empty(p)
        || !free(p)
        || !plugin.getConfig().getBoolean("bedrock-ui.double-sneak-selector", true)) {
      if (inputs.containsKey(p.getUniqueId())) input(p).resetGesture();
      return;
    }
    if (input(p).sneak(e.isSneaking(), now()))
      Bukkit.getScheduler()
          .runTask(
              plugin,
              () -> {
                if (eligible(p) && empty(p) && free(p)) selector.accept(p);
              });
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void swing(PlayerAnimationEvent e) {
    Player p = e.getPlayer();
    // Capture before fragment registration can consume a held item and make the hand empty.
    if (e.getAnimationType() != PlayerAnimationType.ARM_SWING
        || !eligible(p)
        || !empty(p)
        || !free(p)
        || !enabled(p)) return;
    // Mining/interact packets for the same gesture may arrive after the swing.
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (!e.isCancelled()) cast(p, true);
            },
            2L);
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
  public void mining(PlayerInteractEvent e) {
    if (e.getAction() == Action.LEFT_CLICK_BLOCK && eligible(e.getPlayer()) && empty(e.getPlayer()))
      input(e.getPlayer()).mining(now());
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    inputs.remove(e.getPlayer().getUniqueId());
    tapEnabled.remove(e.getPlayer().getUniqueId());
  }

  @EventHandler
  public void world(PlayerChangedWorldEvent e) {
    input(e.getPlayer()).resetGesture();
    afterForm(e.getPlayer());
  }

  @EventHandler
  public void death(PlayerDeathEvent e) {
    inputs.remove(e.getEntity().getUniqueId());
  }

  @Override
  public void close() {
    closed = true;
    inputs.clear();
    tapEnabled.clear();
  }
}
