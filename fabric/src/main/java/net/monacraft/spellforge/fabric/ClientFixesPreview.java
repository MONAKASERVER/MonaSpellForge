package net.monacraft.spellforge.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.KeyboardInput;
import net.monacraft.spellforge.model.SpellModel.*;
import net.monacraft.spellforge.protocol.SpellForgeProtocol;
import java.io.File;
import java.util.*;

/** Development fixture transport: checks the actual GUI/event path, without a live player/server. */
final class ClientFixesPreview {
    static void initialize() {
        ClientTickEvents.END_CLIENT_TICK.register(new java.util.function.Consumer<Minecraft>() {
            int ticks;
            RadialSpellScreen ring;
            Circuit saved = Circuit.empty(UUID.randomUUID());
            boolean conflict;
            void response(Minecraft client, SpellForgeProtocol.Type type, UUID request, String json) {
                var frame = new SpellForgeProtocol.Frame(type, request, "preview", saved.circuitId(), saved.revision(), json);
                client.execute(() -> MonaSpellForgeClient.receive(client, SpellForgeProtocol.encode(frame)));
            }
            void transport(Minecraft client, SpellForgeProtocol.Frame frame) {
                switch (frame.type()) {
                    case CIRCUIT_OPEN_REQ -> response(client, SpellForgeProtocol.Type.OPEN_EDITOR, UUID.randomUUID(), MonaSpellForgeClient.json(saved));
                    case SAVE_REQ -> {
                        if (conflict) { response(client, SpellForgeProtocol.Type.CONFLICT, frame.requestId(), "conflict"); break; }
                        Circuit incoming = MonaSpellForgeClient.fromJson(frame.payload(), Circuit.class);
                        check(incoming.revision() == saved.revision(), "save includes current revision");
                        saved = new Circuit(incoming.circuitId(), incoming.ownerId(), incoming.name(), incoming.revision() + 1, incoming.schemaVersion(), incoming.nodes(), incoming.edges(), incoming.createdAt(), incoming.updatedAt());
                        JsonObject ack = new JsonObject(); ack.addProperty("saved", true); ack.add("circuit", MonaSpellForgeClient.gson().toJsonTree(saved));
                        response(client, SpellForgeProtocol.Type.SAVE_RESULT, frame.requestId(), ack.toString());
                    }
                    case CIRCUIT_LIBRARY_REQ -> response(client, SpellForgeProtocol.Type.CIRCUIT_LIBRARY, UUID.randomUUID(), MonaSpellForgeClient.json(library()));
                    default -> { }
                }
            }
            CircuitLibrary library() { return new CircuitLibrary(List.of(new CircuitSummary(saved.circuitId(), saved.name(), saved.revision(), 0, 0, false, saved.updatedAt())), "表示確認用データ"); }
            @Override public void accept(Minecraft client) {
                if (ticks == 0) {
                    if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) return;
                    MonaSpellForgeClient.previewTransport(frame -> transport(client, frame));
                    ring = new RadialSpellScreen(null, "preview"); ring.previewHold(); client.setScreen(ring); ring.accept(ringData(2));
                }
                ticks++;
                if (ticks == 15) {
                    MovementWhileEditing.previewKeys(new GuiMovementState.Keys(true, false, false, true, true, false, true));
                    KeyboardInput input = new KeyboardInput(client.options); input.tick();
                    check(input.keyPresses.forward() && input.keyPresses.right() && input.keyPresses.jump() && input.keyPresses.sprint(), "ring forwards physical movement through KeyboardInput mixin");
                    check(input.getMoveVector().length() > .99f, "diagonal movement stays normalized");
                    MovementWhileEditing.previewKeys(null);
                }
                if (ticks == 30) shot(client, "ring-two-spells.png");
                if (ticks == 45) ring.accept(ringData(5));
                if (ticks == 65) shot(client, "ring-five-spells.png");
                if (ticks == 80) client.setScreen(new ForgeLibraryScreen(null, library(), "preview"));
                if (ticks == 100) shot(client, "library-name-buttons.png");
                if (ticks == 110) {
                    var layout = ForgeLibraryLayout.fit(client.screen.width, client.screen.height); var r = layout.rowRename(0);
                    client.screen.mouseClicked(new MouseButtonEvent(r.x() + 8, r.y() + 8, new MouseButtonInfo(0, 0)), false);
                    check(client.screen instanceof SpellNameScreen, "legacy Paper OPEN_EDITOR with random request ID opens rename modal");
                    MovementWhileEditing.previewKeys(new GuiMovementState.Keys(true, false, false, false, true, false, false));
                    KeyboardInput input = new KeyboardInput(client.options); input.tick();
                    check(!input.keyPresses.forward() && !input.keyPresses.jump(), "name field does not move player"); MovementWhileEditing.previewKeys(null);
                }
                if (ticks == 115) {
                    var field = (net.minecraft.client.gui.components.EditBox)client.screen.getFocused(); field.setValue("星巡りの炎");
                }
                if (ticks == 130) shot(client, "spell-name-input.png");
                if (ticks == 140) {
                    client.screen.keyPressed(new KeyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0));
                    check(saved.name().equals("星巡りの炎") && saved.revision() == 1, "name save uses current circuit and revision");
                    check(client.screen instanceof ForgeLibraryScreen, "save acknowledgement returns to refreshed library");
                }
                if (ticks == 155) shot(client, "spell-name-saved.png");
                if (ticks == 170) MonaSpellForgeClient.requestRename(saved.circuitId(), client.screen, "preview");
                if (ticks == 175) {
                    check(((net.minecraft.client.gui.components.EditBox)client.screen.getFocused()).getValue().equals("星巡りの炎"), "reopening name dialog retains saved name");
                    conflict = true; client.screen.keyPressed(new KeyEvent(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0));
                    check(client.screen instanceof SpellNameScreen && saved.revision() == 1, "conflict stays visible and does not overwrite server state");
                }
                if (ticks == 190) shot(client, "spell-name-conflict.png");
                if (ticks == 200) {
                    var workbench = new SpellForgeScreen(null, WorkspacePreview.fixture(), "preview"); client.setScreen(workbench);
                    workbench.previewWindows().reset(); workbench.resize(workbench.width, workbench.height);
                    MovementWhileEditing.previewKeys(new GuiMovementState.Keys(true, false, true, false, true, false, false));
                    KeyboardInput input = new KeyboardInput(client.options); input.tick();
                    check(input.keyPresses.forward() && input.keyPresses.left() && input.keyPresses.jump(), "workbench also forwards movement while windows are open"); MovementWhileEditing.previewKeys(null);
                }
                if (ticks == 225) shot(client, "workbench-name-button.png");
                if (ticks == 240) {
                    if(!Boolean.getBoolean("monaspellforge.previewParameters")){MonaSpellForgeClient.previewTransport(null);client.stop();return;}
                    var n=new CircuitNode(UUID.randomUUID(),0,UUID.randomUUID(),"MAGNETIC",1,Map.of("pole","N"),0,0);
                    client.setScreen(new NodeParametersScreen(client.screen,n,values->check("S".equals(values.get("pole")),"magnetic polarity settings applied")));
                }
                if(ticks==250){for(var child:client.screen.children())if(child instanceof net.minecraft.client.gui.components.EditBox field)field.setValue("S");}
                if(ticks==270)shot(client,"magnetic-parameters-alpha26.png");
                if(ticks==285){for(var child:List.copyOf(client.screen.children()))if(child instanceof net.minecraft.client.gui.components.Button button&&button.getMessage().getString().equals("適用")){client.screen.mouseClicked(new MouseButtonEvent(button.getX()+4,button.getY()+4,new MouseButtonInfo(0,0)),false);break;}check(client.screen instanceof SpellForgeScreen,"settings return to workbench");}
                if(ticks==300){MonaSpellForgeClient.previewTransport(null);client.stop();}
            }
        }::accept);
    }
    private static SpellForgeProtocol.Frame ringData(int count) {
        JsonObject data = new JsonObject(); data.addProperty("instanceId", UUID.randomUUID().toString()); data.addProperty("equipmentName", "Grimoire"); data.addProperty("selectedIndex", 0);
        JsonArray spells = new JsonArray(); String[] names = {"星巡りの炎", "界面反射", "浄化術式", "位相転移", "残響刻印"};
        for (int i = 0; i < count; i++) { JsonObject spell = new JsonObject(); spell.addProperty("circuitId", UUID.randomUUID().toString()); spell.addProperty("name", names[i]); spells.add(spell); }
        data.add("spells", spells); return new SpellForgeProtocol.Frame(SpellForgeProtocol.Type.EQUIPMENT_RING_DATA, UUID.randomUUID(), "preview", null, 0, data.toString());
    }
    private static void check(boolean condition, String message) { if (!condition) throw new IllegalStateException("Client preview failed: " + message); org.slf4j.LoggerFactory.getLogger("MonaSpellForge").info("Client preview PASS: {}", message); }
    private static void shot(Minecraft client, String name) { new File("workspace-preview/screenshots").mkdirs(); Screenshot.grab(new File("workspace-preview"), name, client.getMainRenderTarget(), 1, result -> {}); }
    private ClientFixesPreview() {}
}
