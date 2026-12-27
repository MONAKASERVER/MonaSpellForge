package net.monacraft.spellforge.smoke;

import com.google.gson.*;
import java.lang.reflect.*;
import java.util.*;
import net.milkbowl.vault.economy.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.catalog.*;
import net.monacraft.spellforge.compiler.*;
import net.monacraft.spellforge.model.SpellModel.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.*;
import org.bukkit.plugin.java.JavaPlugin;

/** Disposable loopback Paper integration: no production accounts or funds. */
final class WorkshopSmoke {
  static Object call(Object target, String name, Object... args) {
    try {
      for (var m : target.getClass().getDeclaredMethods())
        if (m.getName().equals(name) && m.getParameterCount() == args.length) {
          m.setAccessible(true);
          return m.invoke(target, args);
        }
      throw new NoSuchMethodException(name);
    } catch (InvocationTargetException e) {
      if (e.getCause() instanceof RuntimeException r) throw r;
      throw new IllegalStateException(e.getCause());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static Object field(Object target, String name) throws Exception {
    var f = target.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(target);
  }

  static void check(boolean ok, String label) {
    if (!ok) throw new IllegalStateException(label);
    Bukkit.getLogger().info("WORKSHOP_SMOKE_PASS " + label);
  }

  static JsonObject q(String action, String id, int revision) {
    JsonObject q = new JsonObject();
    q.addProperty("action", action);
    q.addProperty("id", id);
    q.addProperty("revision", revision);
    return q;
  }

  static Player player(UUID id) {
    return (Player)
        Proxy.newProxyInstance(
            WorkshopSmoke.class.getClassLoader(),
            new Class[] {Player.class},
            (p, m, a) ->
                switch (m.getName()) {
                  case "getUniqueId" -> id;
                  case "isOp" -> false;
                  default -> null;
                });
  }

  static void run(JavaPlugin test) {
    try {
      if (!Bukkit.getIp().equals("127.0.0.1")) throw new IllegalStateException("loopback only");
      UUID seller = UUID.randomUUID(), buyer = UUID.randomUUID();
      var balances = new HashMap<UUID, Double>();
      balances.put(seller, 1000.0);
      balances.put(buyer, 1000.0);
      int[] debit = {0};
      Economy economy =
          (Economy)
              Proxy.newProxyInstance(
                  Economy.class.getClassLoader(),
                  new Class[] {Economy.class},
                  (p, m, a) -> {
                    if (m.getName().equals("withdrawPlayer")
                        || m.getName().equals("depositPlayer")) {
                      UUID id = ((OfflinePlayer) a[0]).getUniqueId();
                      double amount = ((Number) a[1]).doubleValue(),
                          before = balances.getOrDefault(id, 0.0);
                      boolean withdraw = m.getName().equals("withdrawPlayer"),
                          ok = !withdraw || before >= amount;
                      if (ok) {
                        balances.put(id, before + (withdraw ? -amount : amount));
                        if (withdraw) debit[0]++;
                      }
                      return new EconomyResponse(
                          amount,
                          balances.getOrDefault(id, 0.0),
                          ok
                              ? EconomyResponse.ResponseType.SUCCESS
                              : EconomyResponse.ResponseType.FAILURE,
                          ok ? null : "insufficient");
                    }
                    if (m.getName().equals("getName")) return "DisposableSmokeMONA";
                    if (m.getName().equals("isEnabled")) return true;
                    return null;
                  });
      Bukkit.getServicesManager().register(Economy.class, economy, test, ServicePriority.Highest);
      var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      Object workshop = field(plugin, "workshop"),
          custom = field(plugin, "customFragments"),
          db = field(plugin, "database");
      var circuits = Bukkit.getServicesManager().load(CircuitService.class);
      var r = StarterCircuitTemplates.ALL.getFirst();
      Circuit source =
          StarterCircuitTemplates.create(
              r,
              seller,
              r.fragments().stream()
                  .map(id -> new OwnedFragment(UUID.randomUUID(), id, 1))
                  .toList());
      source = circuits.save(source, 0).circuit();
      JsonObject request = q("compress", source.circuitId().toString(), (int) source.revision());
      request.addProperty("name", "統合試験の炎弾");
      request.addProperty("description", "loopback only");
      call(workshop, "action", player(seller), UUID.randomUUID(), request);
      JsonObject sellerView = (JsonObject) call(workshop, "snapshot", player(seller), 0, "");
      JsonObject template = sellerView.getAsJsonArray("templates").get(0).getAsJsonObject();
      String id = template.get("id").getAsString();
      check(
          template.get("compressedMana").getAsDouble()
              == CompressionRules.discounted(template.get("mana").getAsDouble()),
          "compression uses validated 35 percent mana reduction");
      request = q("list", id, 1);
      request.addProperty("price", "100.00");
      call(workshop, "action", player(seller), UUID.randomUUID(), request);
      JsonObject buyerView = (JsonObject) call(workshop, "snapshot", player(buyer), 0, "");
      JsonObject listing = buyerView.getAsJsonArray("listings").get(0).getAsJsonObject();
      request = q("buy", listing.get("id").getAsString(), 1);
      request.addProperty("cents", 10000);
      UUID order = UUID.randomUUID();
      call(workshop, "action", player(buyer), order, request);
      call(workshop, "action", player(buyer), order, request);
      check(
          debit[0] == 1 && balances.get(buyer) == 900.0,
          "real Vault service path debits once on request replay");
      check(
          ((List<?>) call(db, "storedFragments", buyer)).size() == 1,
          "purchased fragment delivered to buyer storage");
      sellerView = (JsonObject) call(workshop, "snapshot", player(seller), 0, "");
      check(
          sellerView.get("proceeds").getAsString().equals("100.00"),
          "seller proceeds credited exactly once");
      try {
        var resale = q("list", id, 1);
        resale.addProperty("price", "200");
        call(workshop, "action", player(buyer), UUID.randomUUID(), resale);
        throw new IllegalStateException("resale accepted");
      } catch (IllegalArgumentException expected) {
        check(true, "buyer cannot resell author-bound template");
      }
      var trigger =
          new CircuitNode(
              UUID.randomUUID(), 0, UUID.randomUUID(), "RIGHT_CLICK", 1, Map.of(), 0, 0);
      var macro =
          new CircuitNode(UUID.randomUUID(), 1, order, "CUSTOM_FRAGMENT", 1, Map.of(), 1, 0);
      Circuit outer =
          Circuit.empty(buyer)
              .withContent(
                  List.of(trigger, macro),
                  List.of(
                      new CircuitEdge(
                          UUID.randomUUID(),
                          trigger.nodeId(),
                          "exec_out",
                          macro.nodeId(),
                          "exec_in")));
      var compiler =
          new CircuitCompiler(FragmentCatalog.defaults(), c -> (Circuit) call(custom, "expand", c));
      var result = compiler.compile(outer);
      check(result.valid(), "purchased token resolves and compiles for buyer");
      var thief =
          new Circuit(
              outer.circuitId(),
              seller,
              "thief",
              0,
              1,
              outer.nodes(),
              outer.edges(),
              outer.createdAt(),
              outer.updatedAt());
      check(!compiler.compile(thief).valid(), "copied buyer token cannot execute for another UUID");
      var nested = circuits.save(outer, 0).circuit();
      try {
        request = q("compress", nested.circuitId().toString(), (int) nested.revision());
        request.addProperty("name", "nested");
        request.addProperty("description", "");
        call(workshop, "action", player(buyer), UUID.randomUUID(), request);
        throw new IllegalStateException("nesting accepted");
      } catch (IllegalArgumentException expected) {
        check(true, "purchased macro cannot be compressed into another macro");
      }
      call(workshop, "action", player(seller), UUID.randomUUID(), q("withdraw", "", 0));
      check(balances.get(seller) == 1100.0, "seller withdraws correct MONA through Vault");
      test.getLogger().info("WORKSHOP_SMOKE_COMPLETE");
    } catch (Throwable e) {
      test.getLogger().log(java.util.logging.Level.SEVERE, "WORKSHOP_SMOKE_FAILED", e);
    } finally {
      Bukkit.getServicesManager().unregisterAll(test);
      Bukkit.shutdown();
    }
  }
}
