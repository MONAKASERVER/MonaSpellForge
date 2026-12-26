package net.monacraft.spellforge.fabric;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

public final class MovementWhileEditing {
    private static final GuiMovementState STATE = new GuiMovementState();
    private static GuiMovementState.Keys previewKeys;
    private static boolean own(Screen screen) {
        return screen instanceof SpellForgeScreen || screen instanceof RadialSpellScreen
                || screen instanceof ForgeLibraryScreen || screen instanceof ForgeEquipmentScreen || screen instanceof MagicEquipmentScreen;
    }
    public static net.minecraft.world.entity.player.Input override() {
        Minecraft client = Minecraft.getInstance();
        // Vivecraft remains responsible for its controller input and GUI locomotion options.
        if (VivecraftCompat.active()) { STATE.reset(); return null; }
        if (client.player == null && previewKeys == null) { STATE.reset(); return null; }
        var options = client.options;
        var physical = previewKeys != null ? previewKeys : new GuiMovementState.Keys(
                down(options.keyUp), down(options.keyDown), down(options.keyLeft), down(options.keyRight),
                down(options.keyJump), down(options.keyShift), down(options.keySprint));
        boolean typing = client.screen != null && client.screen.getFocused() instanceof EditBox;
        var keys = STATE.update(own(client.screen), client.screen != null && !own(client.screen), typing,
                previewKeys != null || client.getWindow().isFocused(), physical);
        return keys == null ? null : new net.minecraft.world.entity.player.Input(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), keys.sneak(), keys.sprint());
    }
    static boolean consumes(KeyEvent event) {
        var client = Minecraft.getInstance();
        if (!own(client.screen) || client.screen.getFocused() instanceof EditBox) return false;
        for (KeyMapping mapping : new KeyMapping[]{client.options.keyUp, client.options.keyDown, client.options.keyLeft,
                client.options.keyRight, client.options.keyJump, client.options.keyShift, client.options.keySprint}) if (mapping.matches(event)) return true;
        return false;
    }
    private static boolean down(KeyMapping mapping) {
        if (mapping.isUnbound()) return false;
        var key = InputConstants.getKey(mapping.saveString());
        var window = Minecraft.getInstance().getWindow();
        return key.getType() == InputConstants.Type.MOUSE ? GLFW.glfwGetMouseButton(window.handle(), key.getValue()) == GLFW.GLFW_PRESS
                : InputConstants.isKeyDown(window, key.getValue());
    }
    static void previewKeys(GuiMovementState.Keys keys) {
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment() && Boolean.getBoolean("monaspellforge.preview")) previewKeys = keys;
    }
    private MovementWhileEditing() {}
}
