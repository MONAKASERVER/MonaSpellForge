package net.monacraft.spellforge.neoforge;

import java.nio.file.Path;
import java.util.*;
import java.util.function.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.monacraft.spellforge.fabric.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@Mod(value = "monaspellforge", dist = Dist.CLIENT)
public final class NeoForgeEntrypoint extends ClientPlatform {
  private final IEventBus modBus;

  public NeoForgeEntrypoint(IEventBus bus) {
    modBus = bus;
    ClientPlatform.install(this);
    new MonaSpellForgeClient().onInitializeClient();
  }

  public String loader() {
    return "neoforge";
  }

  public boolean development() {
    return !FMLEnvironment.isProduction();
  }

  public boolean modLoaded(String id) {
    return ModList.get().isLoaded(id);
  }

  public Path configDirectory() {
    return FMLPaths.CONFIGDIR.get();
  }

  public KeyMapping registerKey(KeyMapping key) {
    modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(key));
    return key;
  }

  public void onTick(Consumer<Minecraft> c) {
    NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> c.accept(Minecraft.getInstance()));
  }

  public void onJoin(Runnable c) {
    NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> c.run());
  }

  public void onDisconnect(Runnable c) {
    NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> c.run());
  }

  public void onStop(Consumer<Minecraft> c) {
    NeoForge.EVENT_BUS.addListener((ClientStoppingEvent e) -> c.accept(Minecraft.getInstance()));
  }

  public void onHud(BiConsumer<GuiGraphicsExtractor, DeltaTracker> c) {
    modBus.addListener((RegisterGuiLayersEvent e) ->
        e.registerAboveAll(
            Identifier.fromNamespaceAndPath("monaspellforge", "workspace"), c::accept));
  }

  public void registerReceiver(Consumer<byte[]> c) {
    modBus.addListener((RegisterPayloadHandlersEvent e) ->
        e.registrar("1")
            .optional()
            .playBidirectional(
                BridgePayload.TYPE,
                BridgePayload.CODEC,
                (p, x) -> {},
                (p, x) -> c.accept(p.data())));
  }

  public boolean canSend() {
    var connection = Minecraft.getInstance().getConnection();
    return connection != null && connection.hasChannel(BridgePayload.TYPE);
  }

  public void send(byte[] data) {
    ClientPacketDistributor.sendToServer(new BridgePayload(data));
  }
}
