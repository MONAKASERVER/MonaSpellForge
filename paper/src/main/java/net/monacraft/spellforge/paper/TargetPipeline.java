package net.monacraft.spellforge.paper;

import java.util.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Vector;

/** Evaluates ENTITY edges as a pipeline; absent input means a fresh bounded query. */
final class TargetPipeline {
  record Selection(List<Entity> entities, Location location) {}

  interface History {
    UUID attacker(UUID player);

    UUID lastHit(UUID player);

    double threat(UUID player, UUID enemy);

    boolean marked(UUID owner, UUID target, String mark);

    Location anchor(UUID owner);

    default Location spell(UUID owner, String id) {
      return anchor(owner);
    }

    default List<Entity> constructs(UUID owner, UUID source) {
      return List.of();
    }
  }

  static Selection select(
      Player player,
      CompiledSpell spell,
      double range,
      double radius,
      History history,
      Location castOrigin) {
    Map<UUID, Selection> values = new HashMap<>();
    Selection last = null;
    Location origin = castOrigin == null ? player.getLocation() : castOrigin.clone();
    List<Entity> nearby =
        origin.getWorld().getNearbyEntities(origin, range, range, range).stream()
            .filter(e -> e.getLocation().distanceSquared(origin) <= range * range)
            .limit(512)
            .toList();
    for (var node : spell.executionOrder()) {
      if (spell.resolvedDefinitions().get(node.nodeId()).category() == Category.SHAPE) {
        var entities = history.constructs(player.getUniqueId(), node.nodeId());
        if (!entities.isEmpty())
          values.put(node.nodeId(), new Selection(entities, entities.getFirst().getLocation()));
        continue;
      }
      if (spell.resolvedDefinitions().get(node.nodeId()).category() != Category.TARGET) continue;
      Selection input =
          spell.edges().stream()
              .filter(e ->
                  e.targetNodeId().equals(node.nodeId())
                      && (e.targetPortId().equals("entity_in")
                          || e.targetPortId().equals("location_in")))
              .map(e -> values.get(e.sourceNodeId()))
              .filter(Objects::nonNull)
              .findFirst()
              .orElse(null);
      Location center = input == null ? origin : input.location();
      final Location point = center;
      List<Entity> pool = new ArrayList<>(input == null ? nearby : input.entities());
      String id = node.fragmentId();
      if (!Set.of("PROJECTILE_TARGET", "MANIFEST_ANCHOR", "SPELL_INSTANCE_TARGET").contains(id))
        pool.removeIf(e -> !(e instanceof LivingEntity));
      if (Set.of("SELF", "ALLIES", "WOUNDED_ALLY").contains(id)) {
        if (input == null) pool.add(player);
        pool.removeIf(e ->
            e != player && (!(e instanceof Player p) || !DefaultSpellService.allied(player, p)));
      } else
        pool.removeIf(
            e -> e == player || e instanceof Player p && DefaultSpellService.allied(player, p));
      Comparator<Entity> distance =
          Comparator.comparingDouble(e -> e.getLocation().distanceSquared(point));
      switch (id) {
        case "SELF" -> pool = new ArrayList<>(List.of(player));
        case "AREA_TARGETS", "ALLIES" ->
            pool.removeIf(e -> e.getLocation().distanceSquared(point) > radius * radius);
        case "NEAREST_ENEMY" -> pool = one(pool.stream().min(distance).orElse(null));
        case "FARTHEST_TARGET" -> pool = one(pool.stream().max(distance).orElse(null));
        case "LOWEST_HP_TARGET", "WOUNDED_ALLY" ->
            pool =
                one(
                    pool.stream()
                        .filter(LivingEntity.class::isInstance)
                        .min(
                            Comparator.comparingDouble(e ->
                                ((LivingEntity) e).getHealth()
                                    / Math.max(1, ((LivingEntity) e).getMaxHealth())))
                        .orElse(null));
        case "HIGHEST_HP_TARGET" ->
            pool =
                one(
                    pool.stream()
                        .max(Comparator.comparingDouble(e -> ((LivingEntity) e).getMaxHealth()))
                        .orElse(null));
        case "GROUNDED_TARGET" -> pool.removeIf(e -> !e.isOnGround());
        case "AIRBORNE_TARGET" -> pool.removeIf(Entity::isOnGround);
        case "ABOVE_TARGET" -> pool.removeIf(e -> e.getLocation().getY() <= point.getY());
        case "RING_TARGET" ->
            pool.removeIf(e -> {
              double d = e.getLocation().distanceSquared(point);
              return d > radius * radius || d < radius * radius * .25;
            });
        case "BEHIND_TARGET", "CONE_TARGET" ->
            pool.removeIf(e -> {
              Vector v = e.getLocation().toVector().subtract(point.toVector());
              double dot =
                  v.lengthSquared() < .001
                      ? 1
                      : v.normalize().dot(player.getEyeLocation().getDirection());
              return id.equals("BEHIND_TARGET") ? dot >= 0 : dot < .5;
            });
        case "LOOK_TARGET", "RAY_TARGET" -> {
          Vector look = player.getEyeLocation().getDirection();
          Location eye = player.getEyeLocation();
          pool.removeIf(e -> {
            Vector v =
                e.getLocation().add(0, e.getHeight() / 2, 0).toVector().subtract(eye.toVector());
            double along = v.dot(look);
            return along < 0
                || along > range
                || v.clone().subtract(look.clone().multiply(along)).lengthSquared() > 1;
          });
          if (id.equals("LOOK_TARGET")) pool = one(pool.stream().min(distance).orElse(null));
        }
        case "RANDOM_TARGET" ->
            pool =
                pool.isEmpty()
                    ? pool
                    : one(
                        pool.get(
                            java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size())));
        case "LAST_ATTACKER", "LAST_HIT_TARGET" -> {
          UUID wanted =
              id.equals("LAST_ATTACKER")
                  ? history.attacker(player.getUniqueId())
                  : history.lastHit(player.getUniqueId());
          pool.removeIf(e -> !e.getUniqueId().equals(wanted));
        }
        case "THREAT_TARGET" ->
            pool =
                one(
                    pool.stream()
                        .max(
                            Comparator.comparingDouble(
                                e -> history.threat(player.getUniqueId(), e.getUniqueId())))
                        .orElse(null));
        case "MARKED_TARGET" ->
            pool.removeIf(e ->
                !history.marked(
                    player.getUniqueId(),
                    e.getUniqueId(),
                    node.parameters().getOrDefault("mark", "CRYSTAL")));
        case "UUID_TARGET" ->
            pool =
                player.isOp()
                    ? one(
                        Bukkit.getEntity(
                            UUID.fromString(
                                node.parameters()
                                    .getOrDefault("uuid", player.getUniqueId().toString()))))
                    : List.of();
        case "GLOBAL_TARGET" ->
            pool =
                player.isOp()
                    ? new ArrayList<>(
                        player.getWorld().getLivingEntities().stream()
                            .filter(e -> e != player)
                            .limit(256)
                            .toList())
                    : List.of();
        case "POSITION_TARGET" -> {
          center =
              new Location(
                  player.getWorld(),
                  number(node, "x", center.getX()),
                  number(node, "y", point.getY()),
                  number(node, "z", center.getZ()));
          if (center.distanceSquared(origin) > range * range || !center.isChunkLoaded())
            center = origin;
          pool = List.of();
        }
        case "SPELL_INSTANCE_TARGET" -> {
          Location found =
              history.spell(player.getUniqueId(), node.parameters().getOrDefault("uuid", ""));
          if (found != null && found.getWorld() == player.getWorld()) center = found;
          pool = List.of();
        }
        case "MANIFEST_ANCHOR" -> {
          if (input == null) {
            var anchor = history.anchor(player.getUniqueId());
            if (anchor != null && anchor.getWorld() == player.getWorld()) center = anchor;
            pool = List.of();
          }
        }
        case "PROJECTILE_TARGET" -> pool.removeIf(e -> !(e instanceof Projectile));
        default -> {}
      }
      last =
          new Selection(
              pool.stream()
                  .filter(Entity::isValid)
                  .filter(e -> e.getWorld() == player.getWorld())
                  .limit(64)
                  .toList(),
              center.clone());
      values.put(node.nodeId(), last);
    }
    for (CircuitEdge edge : spell.edges())
      if (edge.targetPortId().equals("entity") && values.containsKey(edge.sourceNodeId()))
        return endpoint(values.get(edge.sourceNodeId()));
    return endpoint(last);
  }

  private static Selection endpoint(Selection selection) {
    return selection == null
        ? null
        : new Selection(
            selection.entities(),
            selection.entities().isEmpty()
                ? selection.location()
                : selection.entities().getFirst().getLocation());
  }

  private static List<Entity> one(Entity e) {
    return e == null ? new ArrayList<>() : new ArrayList<>(List.of(e));
  }

  private static double number(CircuitNode n, String key, double fallback) {
    try {
      double v = Double.parseDouble(n.parameters().get(key));
      return Double.isFinite(v) ? v : fallback;
    } catch (Exception e) {
      return fallback;
    }
  }

  private TargetPipeline() {}
}
