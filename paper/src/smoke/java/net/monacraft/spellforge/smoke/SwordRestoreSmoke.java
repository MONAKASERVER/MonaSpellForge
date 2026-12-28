package net.monacraft.spellforge.smoke;

import java.sql.Connection;
import java.util.*;
import net.monacraft.spellforge.api.CircuitService;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Real local Paper command/GUI/event replay. No production data is used. */
final class SwordRestoreSmoke {
  static Object call(Object o, String n, Object... a) throws Exception {
    return CompressedStatsSmoke.call(o, n, a);
  }

  static Object field(Object o, String n) throws Exception {
    return CompressedStatsSmoke.field(o, n);
  }

  static void check(boolean ok, String label) {
    if (!ok) throw new IllegalStateException(label);
    Bukkit.getLogger().info("SWORD_RESTORE_PASS " + label);
  }

  static void fail(JavaPlugin test, Throwable e) {
    test.getLogger().log(java.util.logging.Level.SEVERE, "SWORD_RESTORE_FAILED", e);
    Bukkit.shutdown();
  }

  static void click(Player p, int slot) {
    Bukkit.getPluginManager()
        .callEvent(
            new InventoryClickEvent(
                p.getOpenInventory(),
                InventoryType.SlotType.CONTAINER,
                slot,
                ClickType.LEFT,
                InventoryAction.PICKUP_ALL));
  }

  static void use(Player p) {
    Bukkit.getPluginManager()
        .callEvent(
            new PlayerInteractEvent(
                p,
                Action.RIGHT_CLICK_AIR,
                p.getInventory().getItemInMainHand(),
                null,
                org.bukkit.block.BlockFace.SELF,
                EquipmentSlot.HAND));
  }

  @SuppressWarnings("unchecked")
  static void run(JavaPlugin test, Player p) {
    try {
      check(Bukkit.getIp().equals("127.0.0.1"), "loopback isolation");
      p.setOp(false);
      p.setGameMode(GameMode.SURVIVAL);
      p.getInventory().clear();
      var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      var hud = field(plugin, "hud");
      double maxHealth = p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
      for (String mode : List.of("sidebar", "bossbar", "off", "actionbar")) {
        var change =
            new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/msf hud " + mode);
        Bukkit.getPluginManager().callEvent(change);
        check(change.isCancelled(), "preserved HUD command handles " + mode);
        check(
            ((Map<?, ?>) field(hud, "bossBars")).containsKey(p.getUniqueId())
                == mode.equals("bossbar"),
            "HUD bossbar lifecycle: " + mode);
        check(
            ((Map<?, ?>) field(hud, "sidebars")).containsKey(p.getUniqueId())
                == mode.equals("sidebar"),
            "HUD sidebar lifecycle: " + mode);
      }
      check(
          p.hasMetadata("msf_mp") && p.hasMetadata("msf_max_mp") && p.hasMetadata("msf_spell"),
          "HUD integration metadata remains available");
      check(
          p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue() == maxHealth,
          "HUD does not alter actual maximum health");
      var gear = field(plugin, "equipment");
      var swords = field(gear, "swords");
      check(field(plugin, "equipmentRuntime") == null, "other equipment runtime stays retired");
      check(
          HandlerList.getRegisteredListeners(plugin).stream()
              .anyMatch(
                  x -> x.getListener().getClass().getSimpleName().equals("SwordSpellService")),
          "sword GUI listener registered");
      var circuits = Bukkit.getServicesManager().load(CircuitService.class);
      for (var old : circuits.getCircuits(p.getUniqueId()))
        circuits.setActive(old.circuitId(), p.getUniqueId(), false);
      Circuit source =
          circuits.save(ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK"), 0).circuit();
      Circuit normal =
          circuits.save(ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK"), 0).circuit();
      circuits.setActive(normal.circuitId(), p.getUniqueId(), true);
      var raw = new ItemStack(Material.NETHERITE_SWORD);
      var meta = raw.getItemMeta();
      meta.displayName(net.kyori.adventure.text.Component.text("Preserved custom sword"));
      raw.setItemMeta(meta);
      p.getInventory().setItemInMainHand(raw);
      check(Bukkit.dispatchCommand(p, "msf sword"), "non-OP command accepted");
      check(
          p.getOpenInventory()
              .getTopInventory()
              .getHolder()
              .getClass()
              .getSimpleName()
              .equals("SwordPicker"),
          "command opens sword picker");
      var ids = (List<UUID>) field(p.getOpenInventory().getTopInventory().getHolder(), "circuits");
      int index = ids.indexOf(source.circuitId());
      check(index >= 0, "saved source is selectable");
      // Updating the order while the picker is open must not bind another row.
      circuits.save(ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK"), 0);
      circuits.setActive(normal.circuitId(), p.getUniqueId(), true);
      click(p, index);
      var bound = p.getInventory().getItemInMainHand();
      var key = new NamespacedKey(plugin, "sword_spell_circuit");
      check(
          source
              .circuitId()
              .toString()
              .equals(
                  bound
                      .getItemMeta()
                      .getPersistentDataContainer()
                      .get(key, PersistentDataType.STRING)),
          "GUI binds snapshotted circuit despite list reordering");
      check(
          bound.getItemMeta().displayName().equals(raw.getItemMeta().displayName()),
          "custom sword display retained");
      // Existing schema-1 bindings survive item serialization with the same signing key.
      bound = ItemStack.deserializeBytes(bound.serializeAsBytes());
      p.getInventory().setItemInMainHand(bound);
      var db = (Connection) field(field(plugin, "database"), "connection");
      long before = ActiveSpellsSmoke.casts(db, source.circuitId()),
          beforeNormal = ActiveSpellsSmoke.casts(db, normal.circuitId());
      use(p);
      Thread.sleep(300); // Same server tick even when compilation/input handling stalls.
      use(p);
      check(
          ActiveSpellsSmoke.casts(db, source.circuitId()) == before + 1,
          "sword right click casts exactly once through registered events: "
              + before
              + " -> "
              + ActiveSpellsSmoke.casts(db, source.circuitId()));
      check(
          ActiveSpellsSmoke.casts(db, normal.circuitId()) == beforeNormal,
          "selected normal spell does not also cast");
      var signed = bound.clone();
      var tampered = bound.clone();
      var tm = tampered.getItemMeta();
      tm.getPersistentDataContainer()
          .set(key, PersistentDataType.STRING, normal.circuitId().toString());
      tampered.setItemMeta(tm);
      p.getInventory().setItemInMainHand(tampered);
      ((Map<?, ?>) field(swords, "lastUse")).clear();
      use(p);
      check(
          ActiveSpellsSmoke.casts(db, source.circuitId()) == before + 1
              && ActiveSpellsSmoke.casts(db, normal.circuitId()) == beforeNormal,
          "tampered binding cannot execute or fall through");
      var foreign = signed.clone();
      var fm = foreign.getItemMeta();
      fm.getPersistentDataContainer()
          .set(
              new NamespacedKey(plugin, "sword_spell_owner"),
              PersistentDataType.STRING,
              UUID.randomUUID().toString());
      foreign.setItemMeta(fm);
      p.getInventory().setItemInMainHand(foreign);
      ((Map<?, ?>) field(swords, "lastUse")).clear();
      use(p);
      check(
          ActiveSpellsSmoke.casts(db, normal.circuitId()) == beforeNormal,
          "foreign ownership blocks casting");
      p.getInventory().setItemInMainHand(signed);
      Bukkit.dispatchCommand(p, "msf sword remove");
      check(
          p.getInventory()
              .getItemInMainHand()
              .getItemMeta()
              .getPersistentDataContainer()
              .get(key, PersistentDataType.STRING)
              .isEmpty(),
          "remove clears binding without deleting sword");
      check(circuits.getCircuit(source.circuitId()).isPresent(), "remove preserves saved circuit");
      Bukkit.getScheduler()
          .runTaskLater(
              test,
              () -> {
                try {
                  use(p);
                  check(
                      ActiveSpellsSmoke.casts(db, normal.circuitId()) == beforeNormal + 1,
                      "normal selected spell still casts after unbinding");
                  var permission = p.addAttachment(test, "monaspellforge.cast", false);
                  p.getInventory().setItemInMainHand(signed);
                  ((Map<?, ?>) field(swords, "lastUse")).clear();
                  use(p);
                  check(
                      ActiveSpellsSmoke.casts(db, source.circuitId()) == before + 1,
                      "cast permission is enforced");
                  p.removeAttachment(permission);
                  Bukkit.dispatchCommand(p, "msf equipmentrandom give " + p.getName());
                  check(
                      p.getInventory().getItemInMainHand().equals(signed),
                      "retired random equipment command creates nothing");
                  test.getLogger().info("SWORD_RESTORE_COMPLETE");
                  Bukkit.shutdown();
                } catch (Throwable e) {
                  fail(test, e);
                }
              },
              10);
    } catch (Throwable e) {
      fail(test, e);
    }
  }
}
