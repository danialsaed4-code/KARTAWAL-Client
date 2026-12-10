// Java 21 | ClientPlayerEntityMixin.java | Fabric mixin, Minecraft 1.21.4
package dev.cipher.triggerbot.mixin;

import dev.cipher.triggerbot.TriggerBot;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerEntity.class)
public abstract class ClientPlayerEntityMixin {
    // A held or toggled sprint key would restart sprint in the same tick it was dropped.
    @Inject(method = "canStartSprinting", at = @At("HEAD"), cancellable = true)
    private void triggerbot$hold_sprint(CallbackInfoReturnable<Boolean> info) {
        if (TriggerBot.block_sprint) info.setReturnValue(false);
    }
}
