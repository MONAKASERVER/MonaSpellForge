package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CustomFragmentManagementTest {
  @TempDir Path dir;
  private final UUID owner = UUID.randomUUID(), buyer = UUID.randomUUID();

  private Player player(UUID id) {
    return (Player)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class[] {Player.class},
            (p, m, a) ->
                switch (m.getName()) {
                  case "getUniqueId" -> id;
                  case "isOp" -> false;
                  default -> null;
                });
  }

  private Plugin plugin() {
    return (Plugin)
        Proxy.newProxyInstance(
            getClass().getClassLoader(),
            new Class[] {Plugin.class},
            (p, m, a) ->
                switch (m.getName()) {
                  case "getDataFolder" -> dir.toFile();
                  case "getName" -> "MonaSpellForge";
                  default -> null;
                });
  }

  private Circuit source() {
    var r = StarterCircuitTemplates.ALL.getFirst();
    return StarterCircuitTemplates.create(
        r,
        owner,
        r.fragments().stream().map(id -> new OwnedFragment(UUID.randomUUID(), id, 1)).toList());
  }

  @Test
  void versionsAreImmutableBoundToAuthorAndRequestsSurviveRestart() throws Exception {
    UUID id, request = UUID.randomUUID(), buyerToken = UUID.randomUUID();
    Circuit source = source();
    try (var db = new SpellDatabase(dir.resolve("spell.sqlite"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var v1 = custom.compress(player(owner), source, "追尾弾", "初版", UUID.randomUUID());
      id = v1.id();
      custom.grantVirtual(buyer, id, 1, buyerToken);
      var v2 = custom.reviseCompressed(player(owner), id, 1, source, "追尾弾・改", "第二版", request);
      assertEquals(id, v2.id());
      assertEquals(2, v2.revision());
      assertEquals("初版", custom.get(id, 1).description());
      assertTrue(
          custom.names(buyer, Set.of(buyerToken)).get(buyerToken.toString()).endsWith(" v1"));
      assertEquals(2, custom.history(owner, id, 0).size());
      assertEquals(1, custom.managed(owner, 0, false, "").size());
      assertEquals(
          2,
          custom.reviseCompressed(player(owner), id, 1, source, "ignored", "", request).revision());
      assertEquals(2, db.storedFragments(owner).size());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.reviseCompressed(player(owner), id, 1, source, "古い", "", UUID.randomUUID()));
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.reviseCompressed(player(buyer), id, 2, source, "盗用", "", UUID.randomUUID()));
      assertThrows(IllegalArgumentException.class, () -> custom.visibility(buyer, id, true));
      assertThrows(IllegalArgumentException.class, () -> custom.history(buyer, id, 0));
      custom.visibility(owner, id, true);
      assertTrue(custom.hiddenInstances(owner, Set.of(id)).get(id.toString()));
      assertFalse(custom.hiddenInstances(buyer, Set.of(buyerToken)).get(buyerToken.toString()));
      assertTrue(custom.managed(owner, 0, false, "").isEmpty());
      assertEquals(1, custom.managed(owner, 0, true, "追尾弾").size());
      assertTrue(
          custom.names(buyer, Set.of(buyerToken)).get(buyerToken.toString()).endsWith(" v1"));
    }
    try (var db = new SpellDatabase(dir.resolve("spell.sqlite"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      custom.recoverCompressions(owner);
      assertEquals(2, db.storedFragments(owner).size());
      assertEquals(
          2, custom.reviseCompressed(player(owner), id, 1, source, "", "", request).revision());
      custom.visibility(owner, id, false);
      assertEquals(1, custom.managed(owner, 0, false, "第二版").size());
      assertTrue(custom.managed(owner, 0, false, "存在しない").isEmpty());
      assertEquals(2, custom.get(id, 2).revision());
    }
  }

  @Test
  void purchasedMacroCanBeOpenedAloneAndRunsItsSavedTriggerWithoutAnotherFragment()
      throws Exception {
    try (var db = new SpellDatabase(dir.resolve("spell.sqlite"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var compiler =
          new net.monacraft.spellforge.compiler.CircuitCompiler(
              FragmentCatalog.defaults(), c -> custom.expand(c, false));
      var circuits = new DefaultCircuitService(db, compiler);
      var t = custom.compress(player(owner), source(), "購入した炎弾", "", UUID.randomUUID());
      UUID token = UUID.randomUUID();
      custom.grantVirtual(buyer, t.id(), 1, token);
      var placement = custom.purchasePlacement(buyer, token, circuits);
      assertEquals(1, placement.nodes().size());
      var result = compiler.compile(placement);
      assertTrue(result.valid(), result.issues().toString());
      assertEquals(custom.info(t).mana(), result.spell().manaCost());
      var online =
          (Player)
              Proxy.newProxyInstance(
                  getClass().getClassLoader(),
                  new Class[] {Player.class},
                  (p, m, a) ->
                      switch (m.getName()) {
                        case "getUniqueId" -> buyer;
                        case "isOnline" -> true;
                        case "isOp" -> false;
                        default -> null;
                      });
      var effects = new ArrayList<CompiledSpell>();
      var done = new ArrayList<Boolean>();
      new MacroFlowRuntime(
              null,
              online,
              result.spell(),
              effects::add,
              n -> {},
              (ok, code) -> done.add(ok),
              task -> {
                throw new AssertionError("unexpected scheduling");
              },
              () -> true)
          .start("RIGHT_CLICK");
      assertEquals(1, effects.size());
      assertEquals(List.of(true), done);
      db.saveEmbedded(placement, 0, Set.of(token), List.of());
      assertEquals(
          placement.circuitId(), custom.purchasePlacement(buyer, token, circuits).circuitId());
      assertTrue(db.storedFragments(buyer).isEmpty());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.purchasePlacement(UUID.randomUUID(), token, circuits));
    }
  }

  @Test
  void repeatedCompressionDoesNotMultiplyAndHistoryPagesDoNotLoseVersions() throws Exception {
    try (var db = new SpellDatabase(dir.resolve("spell.sqlite"));
        var custom = new CustomFragmentService(plugin(), null, db, FragmentCatalog.defaults())) {
      var c = source();
      var t = custom.compress(player(owner), c, "同じ名前", "", UUID.randomUUID());
      assertEquals(t.id(), custom.compress(player(owner), c, "同じ名前", "", UUID.randomUUID()).id());
      assertEquals(1, db.storedFragments(owner).size());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.compress(player(owner), c, "同じ名前", "変更", UUID.randomUUID()));
      for (int i = 2; i <= 12; i++)
        custom.reviseCompressed(
            player(owner), t.id(), i - 1, c, "同じ名前", "版" + i, UUID.randomUUID());
      var a = custom.history(owner, t.id(), 0);
      var b = custom.history(owner, t.id(), 1);
      assertEquals(9, a.size());
      assertEquals(12, a.getFirst().revision());
      assertEquals(4, b.size());
      assertEquals(4, b.getFirst().revision());
      assertEquals(1, b.getLast().revision());
      assertEquals(
          12,
          custom.ownedCount(owner, t.id(), 1)
              + java.util.stream.IntStream.rangeClosed(2, 12)
                  .map(v -> custom.ownedCount(owner, t.id(), v))
                  .sum());
      assertThrows(
          IllegalArgumentException.class,
          () ->
              custom.reviseCompressed(
                  player(owner), t.id(), 12, c, "同じ名前", "版12", UUID.randomUUID()));
    }
  }
}
