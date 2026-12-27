package net.monacraft.spellforge.smoke;

import java.sql.*;
import java.util.*;
import java.util.function.Predicate;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

final class ActiveSpellsSmoke {
  static void check(boolean ok, String label) {
    if (!ok) throw new IllegalStateException(label);
    Bukkit.getLogger().info("ACTIVE_SPELLS_PASS " + label);
  }

  static Object call(Object object, String name, Object... args) throws Exception {
    return CompressedStatsSmoke.call(object, name, args);
  }

  static Object field(Object object, String name) throws Exception {
    return CompressedStatsSmoke.field(object, name);
  }

  static Circuit body(UUID owner, String trigger) {
    var a = new CircuitNode(UUID.randomUUID(), 0, UUID.randomUUID(), trigger, 1, Map.of(), 0, 0);
    var b = new CircuitNode(UUID.randomUUID(), 1, UUID.randomUUID(), "ARCANE", 1, Map.of(), 0, 0);
    var c = new CircuitNode(UUID.randomUUID(), 2, UUID.randomUUID(), "BEAM", 1, Map.of(), 0, 0);
    return Circuit.empty(owner)
        .withContent(
            List.of(a, b, c),
            List.of(
                new CircuitEdge(UUID.randomUUID(), a.nodeId(), "exec_out", b.nodeId(), "exec_in"),
                new CircuitEdge(UUID.randomUUID(), b.nodeId(), "exec_out", c.nodeId(), "exec_in"),
                new CircuitEdge(UUID.randomUUID(), b.nodeId(), "element", c.nodeId(), "element")));
  }

  static long casts(Connection db, UUID id) throws Exception {
    try (var q = db.prepareStatement("SELECT COUNT(*) FROM cast_audit WHERE circuit_uuid=?")) {
      q.setString(1, id.toString());
      try (var r = q.executeQuery()) {
        r.next();
        return r.getLong(1);
      }
    }
  }

  static void run(JavaPlugin test, Player p) {
    try {
      check(Bukkit.getIp().equals("127.0.0.1"), "loopback isolation");
      p.setOp(false);
      p.getInventory().clear();
      p.setGameMode(GameMode.SURVIVAL);
      var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      var db = field(plugin, "database");
      var custom = field(plugin, "customFragments");
      var spells = field(plugin, "spells");
      var fragments = Bukkit.getServicesManager().load(FragmentService.class);
      var circuits = Bukkit.getServicesManager().load(CircuitService.class);
      for (var old : circuits.getCircuits(p.getUniqueId()))
        circuits.setActive(old.circuitId(), p.getUniqueId(), false);
      var type = Class.forName("net.monacraft.spellforge.paper.FragmentStorageService");
      var ctor = type.getDeclaredConstructors()[0];
      ctor.setAccessible(true);
      var storage = ctor.newInstance(fragments, db);
      call(storage, "bedrock", (Predicate<Player>) (player -> true));
      var item = fragments.createItems(p, "RIGHT_CLICK", 1, 1, "loopback-test").getFirst();
      var token = fragments.validateItem(item, p).instance().instanceId();
      p.getInventory().setItemInMainHand(item);
      call(storage, "onTap", new PlayerAnimationEvent(p, PlayerAnimationType.ARM_SWING));
      check(
          p.getInventory().getItemInMainHand().getType().isAir(),
          "simulated Bedrock tap removes signed physical fragment");
      var stored = (List<OwnedFragment>) call(db, "storedFragments", p.getUniqueId());
      check(
          stored.stream().anyMatch(f -> f.instanceId().equals(token)),
          "tap commits exactly the signed instance to storage");
      check(
          !(boolean) call(storage, "register", p, EquipmentSlot.HAND, true),
          "repeat input cannot duplicate a consumed item");
      p.getInventory()
          .setItemInMainHand(fragments.createItems(p, "FIRE", 1, 1, "loopback-test").getFirst());
      check(
          (boolean) call(storage, "register", p, EquipmentSlot.HAND, true),
          "explicit form/command registration succeeds without a use-item packet");
      var active = new ArrayList<Circuit>();
      for (int i = 0; i < 31; i++) {
        var r = circuits.save(body(p.getUniqueId(), i == 0 ? "ON_JUMP" : "RIGHT_CLICK"), 0);
        check(r.saved(), "saved normal circuit " + i);
        active.add(r.circuit());
      }
      var template =
          call(
              custom,
              "compress",
              p,
              body(p.getUniqueId(), "ON_JUMP"),
              "内部跳躍",
              "test",
              UUID.randomUUID());
      var id = (UUID) call(template, "id");
      var macro =
          Circuit.empty(p.getUniqueId())
              .withContent(
                  List.of(
                      new CircuitNode(
                          UUID.randomUUID(), 0, id, "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0)),
                  List.of());
      var saved = circuits.save(macro, 0);
      check(saved.saved(), "saved custom jump trigger");
      active.add(saved.circuit());
      check(
          circuits.getActiveCircuits(p.getUniqueId()).size() == 32,
          "32 spells remain active simultaneously for a non-OP");
      var extra = circuits.save(body(p.getUniqueId(), "RIGHT_CLICK"), 0).circuit();
      check(
          !circuits.setActive(extra.circuitId(), p.getUniqueId(), true),
          "33rd activation rejected");
      check(
          (boolean) call(db, "selectCircuit", p.getUniqueId(), active.get(24).circuitId()),
          "fourth-page spell selected without equipment");
      var manual = (SpellService.CastResult) call(spells, "castActive", p, "RIGHT_CLICK");
      check(manual.accepted(), "selected spell casts with empty hands: " + manual.code());
      call(field(spells, "expansion"), "emit", p, "ON_JUMP");
      Bukkit.getScheduler()
          .runTaskLater(
              test,
              () -> {
                try {
                  var connection = (Connection) field(db, "connection");
                  check(
                      casts(connection, active.get(0).circuitId()) == 1,
                      "normal automatic trigger executed once");
                  check(
                      casts(connection, active.get(31).circuitId()) == 1,
                      "custom internal automatic trigger executed once");
                  check(
                      casts(connection, active.get(24).circuitId()) == 1,
                      "manual click casts only the selected spell");
                  check(
                      casts(connection, active.get(2).circuitId()) == 0,
                      "other enabled manual spells do not fire");
                  test.getLogger().info("ACTIVE_SPELLS_COMPLETE");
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

  static void fail(JavaPlugin test, Throwable error) {
    test.getLogger().log(java.util.logging.Level.SEVERE, "ACTIVE_SPELLS_FAILED", error);
    Bukkit.shutdown();
  }
}
