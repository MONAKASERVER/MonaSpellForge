package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.compiler.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApprovedCustomManaTest {
  @TempDir Path dir;

  Plugin plugin() {
    return (Plugin)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class[] {Plugin.class},
            (p, m, a) ->
                m.getName().equals("getDataFolder")
                    ? dir.toFile()
                    : m.getName().equals("getName") ? "MonaSpellForge" : null);
  }

  Player player(UUID owner, boolean op) {
    return (Player)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class[] {Player.class},
            (p, m, a) ->
                m.getName().equals("getUniqueId") ? owner : m.getName().equals("isOp") ? op : null);
  }

  Circuit source(UUID owner, String trigger) {
    var r = StarterCircuitTemplates.ALL.getFirst();
    var c =
        StarterCircuitTemplates.create(
            r,
            owner,
            r.fragments().stream().map(id -> new OwnedFragment(UUID.randomUUID(), id, 1)).toList());
    return c.withContent(
        c.nodes().stream()
            .map(n ->
                new CircuitNode(
                    n.nodeId(),
                    n.slotIndex(),
                    n.fragmentInstanceId(),
                    n.slotIndex() == 0 ? trigger : n.fragmentId(),
                    n.level(),
                    Map.of("operator_mana_cost", "1"),
                    n.uiX(),
                    n.uiY()))
            .toList(),
        c.edges());
  }

  Circuit outer(UUID owner, UUID token) {
    var t =
        new CircuitNode(UUID.randomUUID(), 0, UUID.randomUUID(), "RIGHT_CLICK", 1, Map.of(), 0, 0);
    var m = new CircuitNode(UUID.randomUUID(), 1, token, "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0);
    return Circuit.empty(owner)
        .withContent(
            List.of(t, m),
            List.of(
                new CircuitEdge(UUID.randomUUID(), t.nodeId(), "exec_out", m.nodeId(), "exec_in")));
  }

  @Test
  void opTunedManaIsSellableAndPreservedForNonOpBuyerWithOriginalPower() throws Exception {
    var owner = UUID.randomUUID();
    var buyer = UUID.randomUUID();
    var c = source(owner, "RIGHT_CLICK");
    var catalog = FragmentCatalog.defaults();
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, catalog)) {
      var t = custom.compress(player(owner, true), c, "tuned", "", UUID.randomUUID());
      assertEquals("AUTHOR_SALE", t.policy());
      assertFalse(t.operatorOnly());
      assertTrue(t.approvedMana());
      assertEquals(3, custom.originalMana(t));
      var token = UUID.randomUUID();
      custom.grantVirtual(buyer, t.id(), 1, token);
      var result =
          new CircuitCompiler(catalog, x -> custom.expand(x, false)).compile(outer(buyer, token));
      assertTrue(result.valid(), result.issues().toString());
      assertEquals(
          2 + catalog.get("RIGHT_CLICK").levels().get(1).manaCost(), result.spell().manaCost());
      var original = SpellMetrics.calculate(new CircuitCompiler(catalog).compile(c, true).spell());
      assertEquals(original.attackPower(), SpellMetrics.calculate(result.spell()).attackPower());
      var info = custom.infos(buyer, Set.of(token)).get(token.toString());
      assertEquals(original.attackPower(), info.power());
      assertEquals(2, info.mana());
      assertTrue(info.approvedMana());
      var runtime =
          new MacroFlowRuntime(
              null,
              player(buyer, false),
              result.spell(),
              x -> {},
              x -> {},
              (ok, code) -> {},
              x -> {},
              () -> true);
      var slice = MacroFlowRuntime.class.getDeclaredMethod("slice", CircuitNode.class, Set.class);
      slice.setAccessible(true);
      var shape =
          result.spell().executionOrder().stream()
              .filter(n -> n.fragmentId().equals("PROJECTILE"))
              .findFirst()
              .orElseThrow();
      var ids = new HashSet<UUID>();
      result.spell().executionOrder().forEach(n -> ids.add(n.nodeId()));
      var effect = (CompiledSpell) slice.invoke(runtime, shape, ids);
      assertEquals(
          3,
          effect.manaCost(),
          "mana-derived inner effects keep source mana rather than discounted payment");
    }
  }

  @Test
  void modifiersAfterShapeAreRetainedWithinTheirMacroScope() throws Exception {
    UUID owner = UUID.randomUUID();
    var c = source(owner, "RIGHT_CLICK");
    var nodes = new ArrayList<>(c.nodes());
    var power =
        new CircuitNode(UUID.randomUUID(), 3, UUID.randomUUID(), "POWER", 1, Map.of(), 0, 0);
    nodes.add(power);
    var edges = new ArrayList<>(c.edges());
    edges.add(
        new CircuitEdge(
            UUID.randomUUID(), nodes.get(2).nodeId(), "exec_out", power.nodeId(), "exec_in"));
    c = c.withContent(nodes, edges);
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var t = custom.compress(player(owner, true), c, "power", "", UUID.randomUUID());
      var result =
          new CircuitCompiler(FragmentCatalog.defaults(), x -> custom.expand(x, false))
              .compile(outer(owner, t.id()));
      assertTrue(result.valid());
      var runtime =
          new MacroFlowRuntime(
              null,
              player(owner, false),
              result.spell(),
              x -> {},
              x -> {},
              (ok, code) -> {},
              x -> {},
              () -> true);
      var shape =
          result.spell().executionOrder().stream()
              .filter(n -> n.fragmentId().equals("PROJECTILE"))
              .findFirst()
              .orElseThrow();
      var method = MacroFlowRuntime.class.getDeclaredMethod("slice", CircuitNode.class, Set.class);
      method.setAccessible(true);
      var partial = (CompiledSpell) method.invoke(runtime, shape, Set.of(shape.nodeId()));
      assertTrue(partial.executionOrder().stream().anyMatch(n -> n.fragmentId().equals("POWER")));
    }
  }

  @Test
  void normalAuthorCannotApproveSpoofedOpMana() throws Exception {
    UUID owner = UUID.randomUUID();
    Circuit c = source(owner, "RIGHT_CLICK");
    var catalog = FragmentCatalog.defaults();
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, catalog)) {
      var t = custom.compress(player(owner, false), c, "normal", "", UUID.randomUUID());
      assertFalse(t.approvedMana());
      assertEquals(
          new CircuitCompiler(catalog).compile(c).spell().manaCost(), custom.originalMana(t));
      assertTrue(custom.info(t).mana() > 2);
    }
  }

  @Test
  void opMayApproveZeroManaWithoutBypassingLoadLimits() throws Exception {
    UUID owner = UUID.randomUUID();
    var c = source(owner, "RIGHT_CLICK");
    c =
        c.withContent(
            c.nodes().stream()
                .map(n ->
                    new CircuitNode(
                        n.nodeId(),
                        n.slotIndex(),
                        n.fragmentInstanceId(),
                        n.fragmentId(),
                        n.level(),
                        Map.of("operator_mana_cost", "0"),
                        n.uiX(),
                        n.uiY()))
                .toList(),
            c.edges());
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var t = custom.compress(player(owner, true), c, "zero", "", UUID.randomUUID());
      assertEquals(0, custom.info(t).mana());
      assertEquals("", custom.saleReason(t));
    }
  }

  @Test
  void actualOpFragmentRemainsUnsellableAndCannotBeGrantedToBuyer() throws Exception {
    UUID owner = UUID.randomUUID();
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var t =
          custom.compress(
              player(owner, true),
              source(owner, "ON_ADMIN_COMMAND"),
              "admin",
              "",
              UUID.randomUUID());
      assertTrue(t.operatorOnly());
      assertEquals("PRIVATE", t.policy());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.grantVirtual(UUID.randomUUID(), t.id(), 1, UUID.randomUUID()));
    }
  }

  @Test
  void migrationBacksUpAndOnlyApprovesLegacyTemplatesByCurrentOpAuthors() throws Exception {
    UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
    try (var db = new SpellDatabase(dir.resolve("s"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var t =
          custom.compress(
              player(owner, true), source(owner, "RIGHT_CLICK"), "old", "", UUID.randomUUID());
      var admin =
          custom.compress(
              player(owner, true),
              source(owner, "ON_ADMIN_COMMAND"),
              "admin",
              "",
              UUID.randomUUID());
      var untrusted =
          custom.compress(
              player(other, false), source(other, "RIGHT_CLICK"), "spoof", "", UUID.randomUUID());
      try (var raw =
              DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("custom-fragments.sqlite"));
          var q = raw.createStatement();
          var r = q.executeQuery("SELECT id,revision,json FROM templates")) {
        var rows = new ArrayList<Object[]>();
        while (r.next()) {
          var data = JsonParser.parseString(r.getString(3)).getAsJsonObject();
          data.remove("approvedMana");
          data.addProperty("operatorOnly", true);
          data.addProperty("policy", "PRIVATE");
          rows.add(new Object[] {r.getString(1), r.getInt(2), data.toString()});
        }
        for (var row : rows)
          try (var u =
              raw.prepareStatement("UPDATE templates SET json=? WHERE id=? AND revision=?")) {
            u.setString(1, (String) row[2]);
            u.setString(2, (String) row[0]);
            u.setInt(3, (int) row[1]);
            u.executeUpdate();
          }
      }
      assertEquals(1, custom.migrateManaApprovals(id -> id.equals(owner)));
      var migrated = custom.get(t.id(), 1);
      assertTrue(migrated.approvedMana());
      assertFalse(migrated.operatorOnly());
      assertEquals("AUTHOR_SALE", migrated.policy());
      assertEquals(t.body().nodes(), migrated.body().nodes());
      assertEquals(t.body().edges(), migrated.body().edges());
      assertEquals(t.body().createdAt().toEpochMilli(), migrated.body().createdAt().toEpochMilli());
      assertTrue(custom.get(admin.id(), 1).operatorOnly());
      assertFalse(custom.get(untrusted.id(), 1).approvedMana());
      assertEquals(0, custom.migrateManaApprovals(id -> true));
      try (var files = Files.list(dir)) {
        assertTrue(
            files.anyMatch(
                p -> p.getFileName().toString().startsWith("custom-fragments-before-alpha44-")));
      }
      assertEquals(2, db.storedFragments(owner).size());
    }
  }
}
