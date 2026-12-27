package net.monacraft.spellforge.smoke;

import java.lang.reflect.*;
import java.util.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.compiler.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Compares actual damage before/after compression on a disposable loopback server. */
final class CompressedStatsSmoke {
  static Object field(Object o, String name) throws Exception {
    var f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  static Object call(Object o, String name, Object... args) throws Exception {
    for (var m : o.getClass().getDeclaredMethods())
      if (m.getName().equals(name) && m.getParameterCount() == args.length) {
        m.setAccessible(true);
        try {
          return m.invoke(o, args);
        } catch (InvocationTargetException e) {
          throw new RuntimeException(e.getCause());
        }
      }
    throw new NoSuchMethodException(name);
  }

  static void check(boolean ok, String label) {
    if (!ok) throw new IllegalStateException(label);
    Bukkit.getLogger().info("COMPRESSED_STATS_PASS " + label);
  }

  static CircuitNode n(int slot, String id) {
    return new CircuitNode(
        UUID.randomUUID(), slot, UUID.randomUUID(), id, 1, Map.of("operator_mana_cost", "1"), 0, 0);
  }

  static CircuitEdge e(CircuitNode a, String port, CircuitNode b, String input) {
    return new CircuitEdge(UUID.randomUUID(), a.nodeId(), port, b.nodeId(), input);
  }

  static void fail(JavaPlugin test, Throwable e) {
    test.getLogger().log(java.util.logging.Level.SEVERE, "COMPRESSED_STATS_FAILED", e);
    Bukkit.shutdown();
  }

  static void run(JavaPlugin test, Player p) {
    try {
      if (!Bukkit.getIp().equals("127.0.0.1")) throw new IllegalStateException("loopback only");
      p.setOp(true);
      p.setGameMode(GameMode.SURVIVAL);
      p.getInventory().clear();
      var world = p.getWorld();
      var origin = new Location(world, 0, 100, 0, 0, 0);
      for (int x = -3; x <= 3; x++)
        for (int z = -3; z <= 5; z++) world.getBlockAt(x, 99, z).setType(Material.STONE);
      p.teleport(origin);
      world.getLivingEntities().stream()
          .filter(x -> !(x instanceof Player))
          .forEach(Entity::remove);
      Zombie target = world.spawn(origin.clone().add(0, 0, 3), Zombie.class);
      target.setAI(false);
      target.setGravity(false);
      target.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1000);
      target.setHealth(1000);
      double[] damage = {0};
      Bukkit.getPluginManager()
          .registerEvents(
              new Listener() {
                @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
                public void damage(EntityDamageEvent e) {
                  if (e.getEntity().getUniqueId().equals(target.getUniqueId()))
                    damage[0] = e.getDamage();
                }
              },
              test);
      var circuits = Bukkit.getServicesManager().load(CircuitService.class);
      var spells = Bukkit.getServicesManager().load(SpellService.class);
      var msf = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      Object custom = field(msf, "customFragments");
      var trigger = n(0, "RIGHT_CLICK");
      var element = n(1, "ARCANE");
      var shape = n(2, "BEAM");
      var nearest = n(3, "NEAREST_ENEMY");
      var power = n(4, "POWER");
      Circuit source =
          Circuit.empty(p.getUniqueId())
              .withContent(
                  List.of(trigger, element, shape, nearest, power),
                  List.of(
                      e(trigger, "exec_out", element, "exec_in"),
                      e(element, "exec_out", shape, "exec_in"),
                      e(element, "element", shape, "element"),
                      e(nearest, "entity", shape, "entity"),
                      e(shape, "exec_out", power, "exec_in")));
      source = circuits.save(source, 0).circuit();
      Object t = call(custom, "compress", p, source, "comparison", "test only", UUID.randomUUID());
      UUID token = (UUID) call(t, "id");
      Object info = call(custom, "info", t);
      check((double) call(info, "mana") == 4, "five tuned MP compresses to 4");
      check(
          (boolean) call(t, "approvedMana") && !(boolean) call(t, "operatorOnly"),
          "tuned source is transferable without OP-only fragments");
      var outerTrigger =
          new CircuitNode(
              UUID.randomUUID(), 0, UUID.randomUUID(), "RIGHT_CLICK", 1, Map.of(), 0, 0);
      var macro =
          new CircuitNode(UUID.randomUUID(), 1, token, "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0);
      Circuit outer =
          Circuit.empty(p.getUniqueId())
              .withContent(
                  List.of(outerTrigger, macro),
                  List.of(e(outerTrigger, "exec_out", macro, "exec_in")));
      if (Boolean.getBoolean("monaspellforge.standaloneMacroSmoke")) {
        outer = Circuit.empty(p.getUniqueId()).withContent(List.of(macro), List.of());
        check(
            circuits.validate(outer).valid(),
            "standalone compressed node validates without outer trigger");
      }
      outer = circuits.save(outer, 0).circuit();
      UUID outerId = outer.circuitId();
      var result = spells.cast(p, source.circuitId(), "MANUAL");
      check(result.accepted(), "source cast accepted");
      Bukkit.getScheduler()
          .runTaskLater(
              test,
              () -> {
                try {
                  double original = damage[0];
                  check(original > 1, "source caused actual damage above placeholder power");
                  target.setHealth(1000);
                  target.setNoDamageTicks(0);
                  damage[0] = 0;
                  p.setOp(false);
                  var cast =
                      spells.cast(
                          p,
                          outerId,
                          Boolean.getBoolean("monaspellforge.standaloneMacroSmoke")
                              ? "RIGHT_CLICK"
                              : "MANUAL");
                  check(cast.accepted(), "compressed tuned circuit accepted after OP revocation: "+cast.code()+" / "+cast.message());
                  Bukkit.getScheduler()
                      .runTaskLater(
                          test,
                          () -> {
                            try {
                              check(
                                  damage[0] > 1 && Math.abs(damage[0] - original) < 0.0001,
                                  "actual damage matches source after compression: "
                                      + original
                                      + " / "
                                      + damage[0]);
                              target.remove();
                              test.getLogger().info("COMPRESSED_STATS_COMPLETE");
                              Bukkit.shutdown();
                            } catch (Throwable e) {
                              fail(test, e);
                            }
                          },
                          4);
                } catch (Throwable e) {
                  fail(test, e);
                }
              },
              4);
    } catch (Throwable e) {
      fail(test, e);
    }
  }
}
