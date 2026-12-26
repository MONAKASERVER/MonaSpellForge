package net.monacraft.spellforge.fabric;

import java.nio.file.*;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;

/** Opt-in disposable-client integration check. No server connection or player data. */
final class DesktopLivePreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<Minecraft>() {
              SpellForgeScreen screen;
              int ticks;
              boolean passed;

              public void accept(Minecraft client) {
                try {
                  if (screen == null) {
                    if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                      return;
                    screen = new SpellForgeScreen(null, WorkspacePreview.fixture(), "preview");
                    client.setScreen(screen);
                    MonaSpellForgeClient.keepWorkbench(screen);
                    MonaSpellForgeClient.previewTransport(frame -> {
                      if (frame.type() == SpellForgeProtocol.Type.SAVE_REQ) {
                        Circuit c = MonaSpellForgeClient.fromJson(frame.payload(), Circuit.class);
                        Circuit saved =
                            new Circuit(
                                c.circuitId(),
                                c.ownerId(),
                                c.name(),
                                c.revision() + 1,
                                c.schemaVersion(),
                                c.nodes(),
                                c.edges(),
                                c.createdAt(),
                                c.updatedAt());
                        var json = new com.google.gson.JsonObject();
                        json.addProperty("saved", true);
                        json.add("circuit", MonaSpellForgeClient.gson().toJsonTree(saved));
                        screen.accept(
                            new SpellForgeProtocol.Frame(
                                SpellForgeProtocol.Type.SAVE_RESULT,
                                frame.requestId(),
                                "preview",
                                saved.circuitId(),
                                saved.revision(),
                                json.toString()));
                      }
                    });
                    DesktopWorkspaceBridge.open(screen);
                    return;
                  }
                  ticks++;
                  var snap = screen.desktopSnapshot(0);
                  if (snap.circuit().name().equals("3画面往復確認")
                      && snap.circuit().revision() == 2
                      && !snap.busy()) passed = true;
                  if (ticks == 220) {
                    Path out = Path.of("../artifacts/desktop-alpha27");
                    Files.createDirectories(out);
                    Files.writeString(
                        out.resolve("minecraft-bridge.txt"),
                        "passed="
                            + passed
                            + "\nheadless="
                            + System.getProperty("java.awt.headless")
                            + "\nname="
                            + snap.circuit().name()
                            + "\nrevision="
                            + snap.circuit().revision()
                            + "\nstatus="
                            + snap.status());
                    DesktopWorkspaceBridge.stop();
                    client.stop();
                  }
                } catch (Exception error) {
                  throw new RuntimeException(error);
                }
              }
            }
            ::accept);
  }

  private DesktopLivePreview() {}
}
