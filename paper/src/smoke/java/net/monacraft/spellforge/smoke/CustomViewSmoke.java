package net.monacraft.spellforge.smoke;

import java.lang.reflect.*;
import java.util.*;
import net.monacraft.spellforge.api.*;
import net.monacraft.spellforge.model.CustomCircuitView;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Server-side authorization and immutable snapshot verification, on loopback fixtures only. */
final class CustomViewSmoke {
  static Object call(Object o, String n, Object... a) throws Exception {
    return CompressedStatsSmoke.call(o, n, a);
  }

  static Object field(Object o, String n) throws Exception {
    return CompressedStatsSmoke.field(o, n);
  }

  static void check(boolean ok, String text) {
    if (!ok) throw new IllegalStateException(text);
    Bukkit.getLogger().info("CUSTOM_VIEW_PASS " + text);
  }

  static void denied(Object svc, Player p, UUID id) throws Exception {
    try {
      call(svc, "circuitView", p, id);
      throw new AssertionError("private body leaked");
    } catch (RuntimeException e) {
      check(
          e.getCause() instanceof IllegalArgumentException, "private or unowned body is rejected");
    }
  }

  static void run(JavaPlugin test, Player p) {
    try {
      check(Bukkit.getIp().equals("127.0.0.1"), "loopback isolation");
      p.setOp(false);
      var plugin = Bukkit.getPluginManager().getPlugin("MonaSpellForge");
      var svc = field(plugin, "customFragments");
      var source = ActiveSpellsSmoke.body(p.getUniqueId(), "RIGHT_CLICK");
      var template = call(svc, "compress", p, source, "回路閲覧検証", "private", UUID.randomUUID());
      UUID id = (UUID) call(template, "id");
      var own = (CustomCircuitView) call(svc, "circuitView", p, id);
      check(
          own.circuit().nodes().equals(source.nodes())
              && own.circuit().edges().equals(source.edges()),
          "author receives actual stored nodes and wires");
      UUID buyerId = UUID.randomUUID(), buyerToken = UUID.randomUUID();
      Player buyer =
          (Player)
              Proxy.newProxyInstance(
                  Player.class.getClassLoader(),
                  new Class<?>[] {Player.class},
                  (proxy, m, args) ->
                      switch (m.getName()) {
                        case "getUniqueId" -> buyerId;
                        case "isOp" -> false;
                        default -> m.invoke(p, args);
                      });
      call(svc, "grantVirtual", buyerId, id, (int) call(template, "revision"), buyerToken);
      denied(svc, buyer, buyerToken);
      denied(svc, buyer, id);
      denied(svc, p, UUID.randomUUID());
      var components = template.getClass().getRecordComponents();
      Object[] args = new Object[components.length];
      UUID publicId = UUID.randomUUID();
      for (int i = 0; i < args.length; i++) {
        String key = components[i].getName();
        args[i] =
            switch (key) {
              case "id" -> publicId;
              case "visible" -> true;
              case "body" -> source.withContent(source.nodes(), List.of());
              default -> call(template, key);
            };
      }
      var ctor = template.getClass().getDeclaredConstructors()[0];
      ctor.setAccessible(true);
      var publicTemplate = ctor.newInstance(args);
      call(svc, "put", publicTemplate);
      UUID publicToken = UUID.randomUUID();
      call(svc, "grantVirtual", buyerId, publicId, 1, publicToken);
      var visible = (CustomCircuitView) call(svc, "circuitView", buyer, publicToken);
      check(
          visible.circuit().nodes().size() == 3 && visible.circuit().edges().isEmpty(),
          "licensed buyer can display visible body even when its wiring is invalid");
      p.setOp(true);
      check(
          ((CustomCircuitView) call(svc, "circuitView", p, buyerToken))
              .circuit()
              .nodes()
              .equals(source.nodes()),
          "OP can inspect another holder's private instance");
      p.setOp(false);
      check(
          ((CustomCircuitView) call(svc, "circuitView", p, id)).circuit().equals(own.circuit()),
          "view requests do not rewrite stored body or revision");
      test.getLogger().info("CUSTOM_VIEW_COMPLETE");
      Bukkit.shutdown();
    } catch (Throwable e) {
      test.getLogger().log(java.util.logging.Level.SEVERE, "CUSTOM_VIEW_FAILED", e);
      Bukkit.shutdown();
    }
  }
}
