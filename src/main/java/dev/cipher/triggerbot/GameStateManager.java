// Java 21 | GameStateManager.java | client/player state, fall tracking, eligibility, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.effect.StatusEffects;

public final class GameStateManager {
    private ClientPlayerEntity tracked_player;
    private ClientWorld tracked_world;
    private float fall_height;
    private double last_y = Double.NaN;

    public void reset() {
        tracked_player = null;
        tracked_world = null;
        fall_height = 0.0F;
        last_y = Double.NaN;
    }

    /** null = the bot may act this tick, otherwise the reason it may not. */
    public String block_reason(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null) return "no_player";
        if (client.world == null) return "no_world";
        if (client.interactionManager == null) return "no_interaction_manager";
        if (client.currentScreen != null) return "screen_open";
        if (client.isPaused()) return "paused";
        if (!player.isAlive()) return "dead";
        if (player.isSpectator()) return "spectator";
        if (player.isUsingItem()) return "using_item";
        return null;
    }

    /**
     * Once per tick, after the player moved. Detects a replaced player or world (respawn,
     * dimension change, reconnect) so stale fall data is never carried over.
     *
     * @return true if the player or world differs from the previous tick
     */
    public boolean track(MinecraftClient client, ClientPlayerEntity player) {
        boolean changed = player != tracked_player || client.world != tracked_world;
        if (changed) {
            tracked_player = player;
            tracked_world = client.world;
            fall_height = 0.0F;
            last_y = Double.NaN;
        }
        double y = player.getY();
        if (player.isOnGround() || crit_blocked(player)) {
            fall_height = 0.0F;
        } else if (y < last_y) {
            fall_height += (float) (last_y - y);
        }
        last_y = y;
        return changed;
    }

    public CritBrain.Frame snapshot(MinecraftClient client, ClientPlayerEntity player, float charge) {
        return new CritBrain.Frame(
                player.isOnGround(),
                client.options.jumpKey.isPressed(),
                crit_blocked(player),
                player.isSprinting(),
                player.getVelocity().y,
                fall_height,
                charge);
    }

    public static boolean crit_blocked(ClientPlayerEntity player) {
        return player.isTouchingWater()
                || player.isClimbing()
                || player.hasVehicle()
                || player.getAbilities().flying
                || player.hasStatusEffect(StatusEffects.BLINDNESS)
                || player.hasStatusEffect(StatusEffects.SLOW_FALLING)
                || player.hasStatusEffect(StatusEffects.LEVITATION);
    }
}
