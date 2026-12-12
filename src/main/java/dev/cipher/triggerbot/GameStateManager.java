// Java 21 | GameStateManager.java | live player state, session identity, eligibility, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.effect.StatusEffects;

public final class GameStateManager {
    private ClientPlayerEntity tracked_player;
    private ClientWorld tracked_world;

    public void reset() {
        tracked_player = null;
        tracked_world = null;
    }

    /** null = the bot may act this tick, otherwise the reason it may not. */
    public String block_reason(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return "no_player";
        if (client.world == null) return "no_world";
        if (client.interactionManager == null) return "no_interaction_manager";
        if (client.getNetworkHandler() == null) return "no_connection";
        if (client.currentScreen != null) return "screen_open";
        if (client.isPaused()) return "paused";
        if (!player.isAlive()) return "dead";
        if (player.isSpectator()) return "spectator";
        if (player.isUsingItem()) return "using_item";
        return null;
    }

    /**
     * Once per tick. Detects a replaced player or world (respawn, dimension change, server switch)
     * so nothing derived from the previous session is reused.
     *
     * @return true if the player or world differs from the previous call
     */
    public boolean track(MinecraftClient client, ClientPlayerEntity player) {
        boolean changed = player != tracked_player || client.world != tracked_world;
        tracked_player = player;
        tracked_world = client.world;
        return changed;
    }

    /** Live values only; fall_distance is the game's Entity.fallDistance. */
    public CritBrain.Frame snapshot(MinecraftClient client, ClientPlayerEntity player, float charge) {
        return new CritBrain.Frame(
                player.isOnGround(),
                client.options.jumpKey.isPressed(),
                player.isTouchingWater(),
                player.isInLava(),
                player.isClimbing(),
                player.hasVehicle(),
                player.getAbilities().flying,
                player.hasStatusEffect(StatusEffects.BLINDNESS),
                player.hasStatusEffect(StatusEffects.SLOW_FALLING),
                player.hasStatusEffect(StatusEffects.LEVITATION),
                player.isSprinting(),
                player.getVelocity().y,
                player.fallDistance,
                charge);
    }
}
