package net.monacraft.spellforge.smoke;

import java.sql.Connection;
import java.util.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

/** Uses signed pre-retirement fixtures on an isolated server, never real player data. */
final class RetiredEquipmentSmoke {
  static Object call(Object o, String n, Object... args) throws Exception {
    return CompressedStatsSmoke.call(o, n, args);
  }

  static Object field(Object o, String n) throws Exception {
    return CompressedStatsSmoke.field(o, n);
  }

  static void check(boolean ok, String label) {
    if (!ok) throw new IllegalStateException(label);
    Bukkit.getLogger().info("RETIRED_EQUIPMENT_PASS " + label);
  }

  static void rejects(Object o, String method, Object... args) throws Exception {
    try {
      call(o, method, args);
      throw new AssertionError("retired operation accepted: " + method);
    } catch (RuntimeException error) {
      check(
          error.getCause() instanceof IllegalArgumentException,
          "retired operation rejected: " + method);
    }
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  static void run(JavaPlugin test, Player p) {
    try {
      check(Bukkit.getIp().equals("127.0.0.1"), "loopback isolation");
      p.setOp(false);
      p.getInventory().clear();
      p.setGameMode(GameMode.SURVIVAL);
      var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      var db = field(plugin, "database");
      var gear = field(plugin, "equipment");
      var rig = field(plugin, "magicEquipment");
      var mana = field(plugin, "mana");
      var spells = field(plugin, "spells");
      check(field(plugin, "equipmentRuntime") == null, "equipment runtime never constructed");
      check(field(gear, "effectTask") == null, "no equipment timer");
      var listeners = HandlerList.getRegisteredListeners(plugin);
      check(
          listeners.stream()
              .noneMatch(x ->
                  Set.of(
                          "EquipmentRuntime",
                          "SpellEquipmentService",
                          "SwordSpellService",
                          "MagicEquipmentService",
                          "MagicEquipmentMenu")
                      .contains(x.getListener().getClass().getSimpleName())),
          "no retired equipment listeners");
      for (var k :
          Class.forName("net.monacraft.spellforge.paper.SpellEquipmentService$Kind")
              .getEnumConstants()) rejects(gear, "create", p, k, 1);
      rejects(gear, "createRandom", p);
      check(p.getInventory().isEmpty(), "creation denial has no item side effects");
      var circuits = Bukkit.getServicesManager().load(CircuitService.class);
      for (var old : circuits.getCircuits(p.getUniqueId()))
        circuits.setActive(old.circuitId(), p.getUniqueId(), false);
      Circuit source =
          circuits.save(ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK"), 0).circuit();
      source = circuits.getCircuit(source.circuitId()).orElseThrow();
      final Circuit savedSource = source;
      String id = UUID.randomUUID().toString();
      var kind =
          Enum.valueOf(
              (Class<Enum>)
                  Class.forName("net.monacraft.spellforge.paper.SpellEquipmentService$Kind"),
              "PHILOSOPHERS_STONE");
      var legacy = new ItemStack(Material.NETHER_STAR);
      call(
          gear,
          "write",
          legacy,
          kind,
          p.getUniqueId(),
          id,
          List.of(source.circuitId() + "@" + source.revision()),
          2,
          200,
          200,
          "FIRE");
      p.getInventory().setItem(5, legacy);
      check(
          ((List<?>) call(gear, "ownedEquipment", p)).size() == 1,
          "signed old equipment remains readable");
      check(call(gear, "radialData", p) == null, "old equipment cannot populate R ring");
      check(
          (boolean) call(db, "adjustEquipmentEnergy", p.getUniqueId(), id, 100.0, 1000.0),
          "fixture energy recorded");
      call(mana, "consume", p, 600.0);
      double before = (double) call(mana, "current", p);
      call(rig, "recovery", p, true);
      check(
          Math.abs((double) call(mana, "current", p) - before - 300) < .01,
          "stored MP and socket energy recovered once");
      var owned = ((List<?>) call(gear, "ownedEquipment", p)).getFirst();
      check((int) call(owned, "storedMana") == 0, "signed old item MP deducted");
      check(
          (double) call(db, "equipmentEnergy", p.getUniqueId(), id) == 0,
          "database energy deducted");
      double recovered = (double) call(mana, "current", p);
      call(rig, "recovery", p, true);
      check(
          (double) call(mana, "current", p) == recovered, "repeated recovery cannot duplicate MP");
      check(
          circuits.getCircuit(source.circuitId()).orElseThrow().equals(source),
          "saved circuit body and revision preserved");
      check(((List<?>) call(owned, "slots")).size() == 1, "old item slot references preserved");
      p.getInventory().setItemInMainHand(p.getInventory().getItem(5));
      p.getInventory().setItem(5, null);
      var normal = (SpellService.CastResult) call(spells, "castActive", p, "RIGHT_CLICK");
      check(
          normal.accepted(),
          "normal selected spell casts while holding retired item: " + normal.code());
      var stones =
          listeners.stream()
              .map(x -> x.getListener())
              .filter(x -> x.getClass().getSimpleName().equals("NeutralMagicStoneService"))
              .findFirst()
              .orElseThrow();
      var stoneKind =
          (Class<Enum>)
              Class.forName("net.monacraft.spellforge.paper.NeutralMagicStoneService$StoneKind");
      for (String retired : List.of("AMPLIFIER", "RESONANCE", "MAINTENANCE"))
        rejects(stones, "createItems", p, 1, Enum.valueOf(stoneKind, retired), "test");
      var items =
          (List<ItemStack>)
              call(
                  stones, "createItems", p, 1, Enum.valueOf(stoneKind, "SPELL"), "retirement-test");
      p.getInventory().setItemInMainHand(items.getFirst());
      var stone = ((List<?>) call(stones, "ownedStones", p)).getFirst();
      UUID instance = (UUID) call(stone, "instance");
      check(
          (boolean) call(db, "bindNeutralStone", instance, p.getUniqueId(), source),
          "consumable spell stone still binds circuit");
      var record = ((Optional<?>) call(db, "neutralStone", instance)).orElseThrow();
      call(stones, "applyAppearance", p.getInventory().getItemInMainHand(), record, "SPELL", "");
      Bukkit.getScheduler()
          .runTaskLater(
              test,
              () -> {
                try {
                  call(
                      stones,
                      "onInteract",
                      new PlayerInteractEvent(
                          p,
                          Action.RIGHT_CLICK_AIR,
                          p.getInventory().getItemInMainHand(),
                          null,
                          null,
                          EquipmentSlot.HAND));
                  var after = ((Optional<?>) call(db, "neutralStone", instance)).orElseThrow();
                  check(
                      (int) call(after, "usesRemaining") == 0,
                      "single-use stone spends its last charge after accepted cast");
                  check(
                      p.getInventory().getItemInMainHand().getType().isAir(),
                      "spent spell stone removed");
                  check(
                      ActiveSpellsSmoke.casts(
                              (Connection) field(db, "connection"), savedSource.circuitId())
                          == 2,
                      "one normal cast and one consumable cast recorded");
                  test.getLogger().info("RETIRED_EQUIPMENT_COMPLETE");
                  Bukkit.shutdown();
                } catch (Throwable e) {
                  fail(test, e);
                }
              },
              25);
    } catch (Throwable e) {
      fail(test, e);
    }
  }

  static void fail(JavaPlugin test, Throwable e) {
    test.getLogger().log(java.util.logging.Level.SEVERE, "RETIRED_EQUIPMENT_FAILED", e);
    Bukkit.shutdown();
  }
}
