// Java 21 | CooldownManager.java | attack cooldown + duplicate-attack guard, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.network.ClientPlayerEntity;

public final class CooldownManager {
    private long last_attack_time = Long.MIN_VALUE;

    public void reset() {
        last_attack_time = Long.MIN_VALUE;
    }

    /** Vanilla attack charge 0..1; non-finite values count as 0. */
    public float charge(ClientPlayerEntity player, float tick_delta) {
        float value = player.getAttackCooldownProgress(tick_delta);
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    public boolean charged(float charge) {
        return charge >= CritBrain.CHARGE_READY;
    }

    /** True if an attack was already processed during this world tick. */
    public boolean attacked_this_tick(long world_time) {
        return last_attack_time == world_time;
    }

    public void mark_attack(long world_time) {
        last_attack_time = world_time;
    }
}
