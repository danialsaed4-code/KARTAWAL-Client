// Java 21 | CooldownManager.java | real vanilla attack cooldown + consistency checks, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Item;

/**
 * The charge value is always the game's own PlayerEntity#getAttackCooldownProgress; nothing is
 * estimated here. This class only (a) sanitizes it, (b) guards against a second attack in the
 * same world tick, (c) notices a main-hand item change and (d) notices a charge that did not
 * reset after our own attack.
 */
public final class CooldownManager {
    public enum Anomaly { NONE, NON_FINITE, NOT_RESET_AFTER_ATTACK }

    private long last_attack_time = Long.MIN_VALUE;
    private Item tracked_item;

    public void reset() {
        last_attack_time = Long.MIN_VALUE;
        tracked_item = null;
    }

    /** Raw game value. base_time is the vanilla "adjust ticks" argument, not a render partial tick. */
    public float read(ClientPlayerEntity player, float base_time) {
        return player.getAttackCooldownProgress(base_time);
    }

    public static float sanitize(float raw) {
        if (!Float.isFinite(raw)) return 0.0F;
        return Math.max(0.0F, Math.min(1.0F, raw));
    }

    public boolean charged(float charge) {
        return charge >= CritBrain.CHARGE_READY;
    }

    /**
     * Vanilla resets the cooldown itself when the main-hand item changes, but only inside the
     * player's tick. Reports a change so the controller will not act on a charge read in the same tick.
     * A slot swap to an identical item is not a change in vanilla either.
     */
    public boolean weapon_changed(ClientPlayerEntity player) {
        Item item = player.getMainHandStack().getItem();
        boolean changed = tracked_item != null && item != tracked_item;
        tracked_item = item;
        return changed;
    }

    /** After our own attack the vanilla charge must be back below the ready threshold one tick later. */
    public Anomaly check(float raw, float charge, long world_time) {
        if (!Float.isFinite(raw)) return Anomaly.NON_FINITE;
        if (last_attack_time == world_time - 1 && charged(charge)) return Anomaly.NOT_RESET_AFTER_ATTACK;
        return Anomaly.NONE;
    }

    /** True if an attack was already processed during this world tick. */
    public boolean attacked_this_tick(long world_time) {
        return last_attack_time == world_time;
    }

    public void mark_attack(long world_time) {
        last_attack_time = world_time;
    }
}
