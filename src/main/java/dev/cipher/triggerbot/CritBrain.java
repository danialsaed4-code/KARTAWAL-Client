// Java 21 | CritBrain.java | hit timing for Minecraft 1.21.4 | no game imports
package dev.cipher.triggerbot;

public final class CritBrain {
    // Vanilla crits above 0.9. 0.95 leaves one tick of client/server drift (sword: 12 ticks).
    public static final float CHARGE_READY = 0.95F;
    public static final int IDLE_TICKS_FOR_SWEEP = 26; // 1.3 s
    // Bobbing at the water surface leaves the water for a few ticks.
    private static final int SWIM_GRACE_TICKS = 5;

    public record Frame(boolean on_ground, boolean jump_held, boolean crit_blocked, boolean sprinting,
                        double velocity_y, float fall_distance, float charge) {}

    public enum Move { WAIT, CRIT, SWEEP }

    private int idle_ticks;
    private int swim_grace;

    public void reset() {
        idle_ticks = 0;
        swim_grace = 0;
    }

    public boolean sweeping() {
        return idle_ticks >= IDLE_TICKS_FOR_SWEEP;
    }

    /** Once per tick, with or without a target. */
    public void observe(Frame now) {
        if (now.crit_blocked()) swim_grace = SWIM_GRACE_TICKS;
        else if (now.on_ground()) swim_grace = 0;
        else if (swim_grace > 0) swim_grace--;
        boolean swimming = now.crit_blocked() || swim_grace > 0;

        if (now.jump_held() && !swimming) idle_ticks = 0;
        else if ((now.on_ground() || swimming) && idle_ticks < IDLE_TICKS_FOR_SWEEP) idle_ticks++;
    }

    /**
     * Before the player moves. true = keep sprint off for this tick, so that the
     * stop-sprinting packet reaches the server ahead of the attack.
     * before.charge() is the charge the player will have after this tick.
     */
    public boolean needs_sprint_off(Frame before) {
        if (before.charge() < CHARGE_READY) return false;
        if (before.on_ground()) return sweeping() && (!before.jump_held() || before.crit_blocked());
        return !before.crit_blocked() && (before.velocity_y() < 0.0 || before.fall_distance() > 0.0F);
    }

    /** After the player moved: the server already has this tick's position. */
    public Move decide(Frame now) {
        if (now.charge() < CHARGE_READY) return Move.WAIT;
        if (can_crit(now)) return Move.CRIT;
        if (!sweeping()) return Move.WAIT;
        if (now.on_ground()) return now.sprinting() ? Move.WAIT : Move.SWEEP;
        return now.crit_blocked() ? Move.SWEEP : Move.WAIT;
    }

    public static boolean can_crit(Frame now) {
        return !now.on_ground() && !now.crit_blocked() && !now.sprinting() && now.fall_distance() > 0.0F;
    }
}
