package net.monacraft.spellforge.fabric.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.phys.Vec2;
import net.monacraft.spellforge.fabric.MovementWhileEditing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
abstract class GuiMovementInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void monaspellforge$moveWhileEditing(CallbackInfo ci) {
        var override = MovementWhileEditing.override();
        if (override == null) return;
        keyPresses = override;
        moveVector = new Vec2((override.left() ? 1 : 0) - (override.right() ? 1 : 0),
                (override.forward() ? 1 : 0) - (override.backward() ? 1 : 0)).normalized();
    }
}
