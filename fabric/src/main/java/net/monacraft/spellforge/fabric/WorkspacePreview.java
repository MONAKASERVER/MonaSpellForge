package net.monacraft.spellforge.fabric;


import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.monacraft.spellforge.catalog.FragmentCatalog;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.io.File;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Opt-in development-only visual check, with fixture data and no server connection. */
final class WorkspacePreview {
    static void initialize() {
        if (!ClientPlatform.get().development() || !Boolean.getBoolean("monaspellforge.preview")) return;
        if(Boolean.getBoolean("monaspellforge.previewReadability")){ReadabilityPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewNormalRing")){NormalRingPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewCustomInfo")){CustomInfoPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewWorkshopDiscovery")){WorkshopDiscoveryPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewWorkshop")){WorkshopPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewNetwork")){LoaderNetworkPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewPlayAutosave")){PlayAutosavePreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewUpdater")){ClientPlatform.get().updaterPreview();return;}
        if(Boolean.getBoolean("monaspellforge.previewSessions")){SessionRecoveryPreview.initialize();return;}
        if(Boolean.getBoolean("monaspellforge.previewCompletions")){ParameterCompletionPreview.initialize();return;}
        if (Boolean.getBoolean("monaspellforge.magicPreview")) { MagicEquipmentPreview.initialize(); return; }
        if (Boolean.getBoolean("monaspellforge.desktopPreview")) { DesktopLivePreview.initialize(); return; }
        if (Boolean.getBoolean("monaspellforge.expansionLive")) { ExpansionLivePreview.initialize(); return; }
        if (Boolean.getBoolean("monaspellforge.previewFixes")) { ClientFixesPreview.initialize(); return; }
        ClientPlatform.get().onTick(new java.util.function.Consumer<Minecraft>() {
            private SpellForgeScreen screen;
            private int ticks;
            @Override public void accept(Minecraft client) {
                if (screen == null) {
                    if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) return;
                    screen = new SpellForgeScreen(null, fixture(), "preview"); client.setScreen(screen);
                    screen.previewWindows().reset(); screen.resize(screen.width, screen.height);
                    var payload = new com.google.gson.JsonObject(); payload.addProperty("operatorMode", true);
                    payload.add("fragments", MonaSpellForgeClient.gson().toJsonTree(FragmentCatalog.defaults().all().stream()
                            .map(def -> new OwnedFragment(UUID.randomUUID(), def.id(), 1)).toList()));
                    screen.accept(new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EDITOR_DATA, UUID.randomUUID(), "preview", null, 0, payload.toString()));
                    return;
                }
                ticks++;
                if (ticks == 40) screenshot(client, "workspace-default.png");
                if (ticks == 60) {
                    var windows = screen.previewWindows(); var window = windows.window(WorkbenchWindows.Panel.PALETTE).frame();
                    MouseButtonInfo left = new MouseButtonInfo(0, 0);
                    var press = new MouseButtonEvent(window.x() + 10, window.y() + 7, left);
                    screen.mouseClicked(press, false);
                    var move = new MouseButtonEvent(window.x() + 48, window.y() + 35, left);
                    screen.mouseDragged(move, 38, 28); screen.mouseReleased(move);
                }
                if (ticks == 90) screenshot(client, "workspace-moved.png");
                if (ticks == 100) {
                    var windows = screen.previewWindows();
                    windows.collapse(WorkbenchWindows.Panel.CONTROLS); windows.collapse(WorkbenchWindows.Panel.INSPECTOR);
                    screen.resize(screen.width, screen.height);
                }
                if (ticks == 125) screenshot(client, "workspace-expanded.png");
                if (ticks == 140) {
                    screen.enterPlay();
                    client.setScreen(new net.minecraft.client.gui.screens.Screen(net.minecraft.network.chat.Component.literal("Pinned HUD preview")) {
                        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mx, int my, float delta) {
                            screen.renderPinnedHud(graphics, delta);
                        }
                        @Override public boolean isPauseScreen() { return false; }
                    });
                }
                if (ticks == 165) screenshot(client, "workspace-hud.png");
                if (ticks == 190) client.stop();
            }
        }::accept);
    }
    private static void screenshot(Minecraft client, String name) {
        new File("workspace-preview/screenshots").mkdirs();
        Screenshot.grab(new File("workspace-preview"), name, client.getMainRenderTarget(), 1,
                result -> org.slf4j.LoggerFactory.getLogger("MonaSpellForge").info("Workspace preview screenshot: {}", result.getString()));
    }
    static Circuit fixture() {
        CircuitNode trigger = node(0, "RIGHT_CLICK", 0.5, 1), fire = node(1, "FIRE", 1.6, 1),
                shape = node(2, "PROJECTILE", 2.7, 1), target = node(3, "LOOK_TARGET", 1.6, 2.1);
        Instant now = Instant.now();
        return new Circuit(UUID.randomUUID(), UUID.randomUUID(), "浮遊ウィンドウの表示確認", 1, 1, List.of(trigger, fire, shape, target),
                List.of(edge(trigger, "exec_out", fire, "exec_in"), edge(fire, "exec_out", shape, "exec_in"), edge(fire, "element", shape, "element"), edge(target, "entity", shape, "entity")), now, now);
    }
    private static CircuitNode node(int slot, String id, double x, double y) { return new CircuitNode(UUID.randomUUID(), slot, UUID.randomUUID(), id, 1, Map.of(), x, y); }
    private static CircuitEdge edge(CircuitNode a, String out, CircuitNode b, String in) { return new CircuitEdge(UUID.randomUUID(), a.nodeId(), out, b.nodeId(), in); }
    private WorkspacePreview() {}
}
