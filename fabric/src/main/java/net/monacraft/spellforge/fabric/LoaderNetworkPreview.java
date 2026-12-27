package net.monacraft.spellforge.fabric;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.monacraft.spellforge.model.SpellModel.Circuit;
import net.monacraft.spellforge.protocol.SpellForgeProtocol.*;

/** Explicit development-only integration test against a disposable loopback Paper server. */
final class LoaderNetworkPreview {
  static void initialize() {
    ClientPlatform.get()
        .onTick(
            new java.util.function.Consumer<Minecraft>() {
                  int stage, ticks;
                  long started;
                  SpellForgeScreen editor;
                  Circuit saved;
                  String expected;

                  Object field(Object instance, String name) throws Exception {
                    var f = instance.getClass().getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(instance);
                  }

                  String token() throws Exception {
                    var f = MonaSpellForgeClient.class.getDeclaredField("sessionToken");
                    f.setAccessible(true);
                    return (String) f.get(null);
                  }

                  void request(Type type, UUID id) throws Exception {
                    MonaSpellForgeClient.send(
                        new Frame(type, UUID.randomUUID(), token(), id, 0, ""));
                  }

                  void pass(String message) {
                    org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                        .info("LOADER_NETWORK_PASS {} {}", ClientPlatform.get().loader(), message);
                  }

                  public void accept(Minecraft client) {
                    try {
                      if (stage == 0) {
                        if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                          return;
                        stage = 1;
                        started = System.currentTimeMillis();
                        client.options.pauseOnLostFocus = false;
                        ConnectScreen.startConnecting(
                            client.screen,
                            client,
                            ServerAddress.parseString("127.0.0.1:25598"),
                            new ServerData(
                                "MonaSpellForge local loader tests",
                                "127.0.0.1:25598",
                                ServerData.Type.OTHER),
                            false,
                            null);
                        return;
                      }
                      if (stage == 9) return;
                      if (System.currentTimeMillis() - started > 120000)
                        throw new IllegalStateException(
                            "Timeout stage="
                                + stage
                                + " channel="
                                + MonaSpellForgeClient.connected()
                                + " token="
                                + !token().isBlank());
                      if(Boolean.getBoolean("monaspellforge.previewSmokeClient")&&stage>=1){
                        if(client.screen instanceof DisconnectedScreen){client.stop();return;}
                        if(System.currentTimeMillis()-started>120000){client.stop();return;}return;
                      }
                      if (stage == 1
                          && client.player != null
                          && MonaSpellForgeClient.connected()
                          && !token().isBlank()) {
                        pass("Paper HELLO_ACK received over real plugin channel");
                        request(Type.CIRCUIT_CREATE_REQ, null);
                        stage = 2;
                        return;
                      }
                      if (stage == 2 && client.screen instanceof SpellForgeScreen screen) {
                        editor = screen;
                        expected =
                            "loader-"
                                + ClientPlatform.get().loader()
                                + "-"
                                + System.currentTimeMillis();
                        var windows = (WorkbenchWindows) field(editor, "windows");
                        windows.show(WorkbenchWindows.Panel.CONTROLS);
                        windows.window(WorkbenchWindows.Panel.CONTROLS).collapsed = false;
                        var rebuild = Screen.class.getDeclaredMethod("rebuildWidgets");
                        rebuild.setAccessible(true);
                        rebuild.invoke(editor);
                        editor.children().stream()
                            .filter(EditBox.class::isInstance)
                            .map(EditBox.class::cast)
                            .filter(e -> e.getValue().equals(((Circuit) getCircuit(editor)).name()))
                            .findFirst()
                            .orElseThrow()
                            .setValue(expected);
                        if (!editor.hasUnsavedEdits())
                          throw new IllegalStateException("Rename did not dirty the circuit");
                        editor.enterPlay();
                        stage = 3;
                        return;
                      }
                      if (stage == 3 && editor.playing()) {
                        saved = (Circuit) field(editor, "circuit");
                        if (!saved.name().equals(expected)
                            || saved.revision() < 1
                            || editor.hasUnsavedEdits())
                          throw new IllegalStateException("Autosave response mismatch");
                        pass(
                            "Play persisted name and received server Revision=" + saved.revision());
                        client.setScreen(null);
                        request(Type.CIRCUIT_OPEN_REQ, saved.circuitId());
                        stage = 4;
                        return;
                      }
                      if (stage == 4
                          && client.screen instanceof SpellForgeScreen screen
                          && ++ticks > 15) {
                        var read = (Circuit) field(screen, "circuit");
                        if (!read.name().equals(expected) || read.revision() != saved.revision())
                          throw new IllegalStateException("Readback mismatch");
                        pass("Paper persisted circuit readback matches");
                        org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                            .info("LOADER_NETWORK_COMPLETE {}", ClientPlatform.get().loader());
                        stage = 9;
                        client.stop();
                      }
                    } catch (Exception error) {
                      org.slf4j.LoggerFactory.getLogger("MonaSpellForge")
                          .error("LOADER_NETWORK_FAILED", error);
                      stage = 9;
                      client.stop();
                      throw new IllegalStateException(error);
                    }
                  }

                  Object getCircuit(SpellForgeScreen screen) {
                    try {
                      return field(screen, "circuit");
                    } catch (Exception e) {
                      throw new IllegalStateException(e);
                    }
                  }
                }
                ::accept);
  }

  private LoaderNetworkPreview() {}
}
