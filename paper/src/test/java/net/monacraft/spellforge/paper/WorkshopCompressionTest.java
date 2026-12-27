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

class WorkshopCompressionTest {
  @TempDir Path dir;

  @Test
  void authorCompressionAndBuyerGrantAreDurableBoundAndNotRecreatedAfterEmbedding()
      throws Exception {
    UUID owner = UUID.randomUUID(), buyer = UUID.randomUUID(), request = UUID.randomUUID();
    var recipe = StarterCircuitTemplates.ALL.getFirst();
    var source =
        StarterCircuitTemplates.create(
            recipe,
            owner,
            recipe.fragments().stream()
                .map(id -> new OwnedFragment(UUID.randomUUID(), id, 1))
                .toList());
    Plugin plugin =
        (Plugin)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class[] {Plugin.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getDataFolder" -> dir.toFile();
                      case "getName" -> "MonaSpellForge";
                      default -> null;
                    });
    Player player =
        (Player)
            Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class[] {Player.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getUniqueId" -> owner;
                      case "isOp" -> false;
                      default -> null;
                    });
    try (var db = new SpellDatabase(dir.resolve("spell.sqlite"));
        var custom = new CustomFragmentService(plugin, null, db, FragmentCatalog.defaults())) {
      var t = custom.compress(player, source, "初心者の炎", "説明", request);
      assertEquals("AUTHOR_SALE", t.policy());
      assertEquals(1, db.storedFragments(owner).size());
      assertEquals(t.id(), custom.compress(player, source, "名前", "", request).id());
      assertEquals(1, db.storedFragments(owner).size());
      UUID token = UUID.randomUUID();
      custom.grantVirtual(buyer, t.id(), 1, token);
      custom.grantVirtual(buyer, t.id(), 1, token);
      assertEquals(1, db.storedFragments(buyer).size());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.grantVirtual(UUID.randomUUID(), t.id(), 1, token));
      var base = Circuit.empty(buyer);
      var node = new CircuitNode(UUID.randomUUID(), 0, token, "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0);
      db.saveEmbedded(base.withContent(List.of(node), List.of()), 0, Set.of(token), List.of());
      assertTrue(db.storedFragments(buyer).isEmpty());
      custom.grantVirtual(buyer, t.id(), 1, token);
      assertTrue(db.storedFragments(buyer).isEmpty());
      var nested =
          Circuit.empty(owner)
              .withContent(
                  List.of(
                      new CircuitNode(
                          UUID.randomUUID(), 0, t.id(), "CUSTOM_FRAGMENT", 1, Map.of(), 0, 0)),
                  List.of());
      assertThrows(
          IllegalArgumentException.class,
          () -> custom.compress(player, nested, "nested", "", UUID.randomUUID()));
    }
  }
}
