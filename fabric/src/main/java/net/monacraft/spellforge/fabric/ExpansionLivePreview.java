package net.monacraft.spellforge.fabric;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.multiplayer.*;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Development-only connection to the disposable loopback integration server. */
final class ExpansionLivePreview {
  static void initialize() {
    ClientTickEvents.END_CLIENT_TICK.register(
        new java.util.function.Consumer<net.minecraft.client.Minecraft>() {
              boolean started, joined;
              int ticks;

              public void accept(net.minecraft.client.Minecraft client) {
                if (!started) {
                  if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null)
                    return;
                  started = true;
                  ConnectScreen.startConnecting(
                      client.screen,
                      client,
                      ServerAddress.parseString("127.0.0.1:25597"),
                      new ServerData(
                          "MonaSpellForge disposable tests",
                          "127.0.0.1:25597",
                          ServerData.Type.OTHER),
                      false,
                      null);
                  return;
                }
                ticks++;
                if (client.player != null) joined = true;
                if (joined && client.player == null && ticks > 100 || ticks > 2200) client.stop();
              }
            }
            ::accept);
  }

  private ExpansionLivePreview() {}
}
