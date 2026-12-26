package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.*;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.junit.jupiter.api.Test;

class TargetPipelineTest {
  private final List<Entity> nearby = new ArrayList<>();
  private final World world = proxy(World.class, Map.of("getNearbyEntities", nearby));

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Map<String, Object> values) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class[] {type},
            (object, method, args) ->
                switch (method.getName()) {
                  case "equals" -> object == args[0];
                  case "hashCode" -> System.identityHashCode(object);
                  case "toString" -> type.getSimpleName();
                  default -> {
                    Object value = values.get(method.getName());
                    if (value != null) yield value;
                    if (method.getReturnType() == boolean.class) yield false;
                    if (method.getReturnType() == double.class) yield 0.0;
                    if (method.getReturnType() == int.class) yield 0;
                    yield null;
                  }
                });
  }

  private LivingEntity mob(double x, double health, boolean grounded) {
    return proxy(
        Mob.class,
        Map.of(
            "getUniqueId",
            UUID.randomUUID(),
            "getLocation",
            new Location(world, x, 64, 0),
            "getWorld",
            world,
            "getHealth",
            health,
            "getMaxHealth",
            100.0,
            "isOnGround",
            grounded,
            "isValid",
            true));
  }

  private final TargetPipeline.History history =
      new TargetPipeline.History() {
        public UUID attacker(UUID p) {
          return null;
        }

        public UUID lastHit(UUID p) {
          return null;
        }

        public double threat(UUID p, UUID e) {
          return 0;
        }

        public boolean marked(UUID p, UUID e, String m) {
          return false;
        }

        public Location anchor(UUID p) {
          return null;
        }
      };

  @Test
  void entityPipelineFiltersBeforeChoosingLowestHealth() {
    Player player =
        proxy(
            Player.class,
            Map.of(
                "getUniqueId",
                UUID.randomUUID(),
                "getLocation",
                new Location(world, 0, 64, 0),
                "getWorld",
                world));
    var airborne = mob(1, 1, false);
    var healthy = mob(2, 90, true);
    var wounded = mob(3, 20, true);
    nearby.addAll(List.of(airborne, healthy, wounded));
    var trigger = node(0, "RIGHT_CLICK");
    var fire = node(1, "FIRE");
    var shape = node(2, "BURST");
    var area = node(3, "AREA_TARGETS");
    var ground = node(4, "GROUNDED_TARGET");
    var lowest = node(5, "LOWEST_HP_TARGET");
    var circuit =
        Circuit.empty(player.getUniqueId())
            .withContent(
                List.of(trigger, fire, shape, area, ground, lowest),
                List.of(
                    edge(trigger, "exec_out", fire, "exec_in"),
                    edge(fire, "exec_out", shape, "exec_in"),
                    edge(fire, "element", shape, "element"),
                    edge(area, "entity", ground, "entity_in"),
                    edge(ground, "entity", lowest, "entity_in"),
                    edge(lowest, "entity", shape, "entity")));
    var result = new CircuitCompiler(FragmentCatalog.defaults()).compile(circuit);
    assertTrue(result.valid(), result.issues().toString());
    var selection = TargetPipeline.select(player, result.spell(), 16, 5, history, null);
    assertEquals(List.of(wounded), selection.entities());
  }

  private CircuitNode node(int slot, String id) {
    return new CircuitNode(UUID.randomUUID(), slot, UUID.randomUUID(), id, 1, Map.of(), 0, 0);
  }

  private CircuitEdge edge(CircuitNode a, String out, CircuitNode b, String in) {
    return new CircuitEdge(UUID.randomUUID(), a.nodeId(), out, b.nodeId(), in);
  }
}
