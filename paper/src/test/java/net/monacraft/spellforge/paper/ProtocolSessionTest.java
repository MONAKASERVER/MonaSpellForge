package net.monacraft.spellforge.paper;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import net.monacraft.spellforge.api.FragmentService;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.compiler.CircuitCompiler;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProtocolSessionTest {
  @TempDir Path temp;

  @Test
  void retainedLibraryStillWorksAfterReopenAndBackgroundRequestsKeepTheirId() throws Exception {
    UUID owner = UUID.randomUUID();
    List<Frame> replies = new ArrayList<>();
    Plugin plugin =
        (Plugin)
            Proxy.newProxyInstance(
                Plugin.class.getClassLoader(), new Class[] {Plugin.class}, (p, m, a) -> null);
    PlayerInventory inv =
        (PlayerInventory)
            Proxy.newProxyInstance(
                PlayerInventory.class.getClassLoader(),
                new Class[] {PlayerInventory.class},
                (p, m, a) -> m.getName().equals("getContents") ? new ItemStack[0] : null);
    Player player =
        (Player)
            Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class[] {Player.class},
                (p, m, a) ->
                    switch (m.getName()) {
                      case "getUniqueId" -> owner;
                      case "getName" -> "session-fixture";
                      case "getListeningPluginChannels" -> Set.of(ProtocolBridge.CHANNEL);
                      case "isOp" -> false;
                      case "getInventory" -> inv;
                      case "sendPluginMessage" -> {
                        replies.add(SpellForgeProtocol.decode((byte[]) a[2]));
                        yield null;
                      }
                      default -> null;
                    });
    FragmentService fragments =
        (FragmentService)
            Proxy.newProxyInstance(
                FragmentService.class.getClassLoader(),
                new Class[] {FragmentService.class},
                (p, m, a) -> null);
    try (var db = new SpellDatabase(temp.resolve("protocol.sqlite"))) {
      var service = new DefaultCircuitService(db, new CircuitCompiler(FragmentCatalog.defaults()));
      db.save(Circuit.empty(owner), 0);
      var bridge = new ProtocolBridge(plugin, service, fragments, null, db, null, null, null);
      bridge.openModEditor(player);
      String token = replies.getFirst().sessionToken();
      replies.clear();
      bridge.openModEditor(player);
      assertEquals(token, replies.getFirst().sessionToken());
      replies.clear();
      UUID hello = UUID.randomUUID();
      bridge.onPluginMessageReceived(
          ProtocolBridge.CHANNEL,
          player,
          SpellForgeProtocol.encode(new Frame(Type.HELLO, hello, "", null, 0, "fragments=210")));
      assertEquals(Type.HELLO_ACK, replies.getFirst().type());
      assertEquals(token, replies.getFirst().sessionToken());
      replies.clear();
      UUID request = UUID.randomUUID();
      bridge.onPluginMessageReceived(
          ProtocolBridge.CHANNEL,
          player,
          SpellForgeProtocol.encode(
              new Frame(Type.CIRCUIT_LIBRARY_REQ, request, token, null, 0, "")));
      assertEquals(Type.CIRCUIT_LIBRARY, replies.getFirst().type());
      assertEquals(request, replies.getFirst().requestId());
      replies.clear();
      bridge.onPluginMessageReceived(
          ProtocolBridge.CHANNEL,
          player,
          SpellForgeProtocol.encode(
              new Frame(
                  Type.CIRCUIT_LIBRARY_REQ,
                  UUID.randomUUID(),
                  "old-unrelated-session",
                  null,
                  0,
                  "")));
      assertEquals(Type.ERROR, replies.getFirst().type());
      assertEquals("INVALID_SESSION", replies.getFirst().payload());
    }
  }
}
