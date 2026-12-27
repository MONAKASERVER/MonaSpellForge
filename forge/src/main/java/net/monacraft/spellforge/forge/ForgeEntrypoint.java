package net.monacraft.spellforge.forge;

import java.nio.file.Path;
import java.util.function.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.*;
import net.monacraft.spellforge.fabric.*;

@Mod("monaspellforge")
public final class ForgeEntrypoint extends ClientPlatform {
  private EventNetworkChannel channel;

  public ForgeEntrypoint() {
    ClientPlatform.install(this);
    new MonaSpellForgeClient().onInitializeClient();
  }

  public String loader() {
    return "forge";
  }

  public boolean development() {
    return !FMLEnvironment.production;
  }

  public boolean modLoaded(String id) {
    return ModList.isLoaded(id);
  }

  public Path configDirectory() {
    return FMLPaths.CONFIGDIR.get();
  }

  public KeyMapping registerKey(KeyMapping key) {
    RegisterKeyMappingsEvent.BUS.addListener(e -> e.register(key));
    return key;
  }

  public void onTick(Consumer<Minecraft> c) {
    TickEvent.ClientTickEvent.Post.BUS.addListener(e -> c.accept(Minecraft.getInstance()));
  }

  public void onJoin(Runnable c) {
    ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(e -> c.run());
  }

  public void onDisconnect(Runnable c) {
    ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(e -> c.run());
  }

  public void onStop(Consumer<Minecraft> c) {
    GameShuttingDownEvent.BUS.addListener(e -> c.accept(Minecraft.getInstance()));
  }

  public void onHud(BiConsumer<GuiGraphicsExtractor, DeltaTracker> c) {
    AddGuiOverlayLayersEvent.BUS.addListener(e ->
        e.getLayeredDraw()
            .add(Identifier.fromNamespaceAndPath("monaspellforge", "workspace"), c::accept));
  }

  public void registerReceiver(Consumer<byte[]> c) {
    channel =
        ChannelBuilder.named("monaspellforge:bridge")
            .networkProtocolVersion(1)
            .optional()
            .eventNetworkChannel();
    channel.addListener(e -> {
      if (!e.getSource().isClientSide() || e.getPayload() == null) return;
      int length = e.getPayload().readableBytes();
      if (length <= 0 || length > 30_000) {
        e.getSource().setPacketHandled(true);
        return;
      }
      byte[] data = new byte[length];
      e.getPayload().readBytes(data);
      e.getSource().setPacketHandled(true);
      c.accept(data);
    });
  }

  public boolean canSend() {
    var c = Minecraft.getInstance().getConnection();
    return channel != null && c != null && channel.isRemotePresent(c.getConnection());
  }

  public void send(byte[] data) {
    // Forge encodes on the network thread. Capture bytes, never a released ByteBuf.
    byte[] payload = data.clone();
    var packet =
        NetworkProtocol.PLAY.buildPacket(
            PacketFlow.SERVERBOUND, BridgePayload.TYPE.id(), out -> out.writeBytes(payload));
    Minecraft.getInstance().getConnection().send(packet);
  }
}
