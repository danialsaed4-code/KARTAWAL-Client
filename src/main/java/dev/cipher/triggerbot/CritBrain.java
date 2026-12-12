// Java 21 | CritBrain.java | hit-type decision for Minecraft 1.21.4 | no game imports, unit-testable
package dev.cipher.triggerbot;

public final class CritBrain {
    // Vanilla crits above 0.9. 0.95 leaves one tick of client/server drift (sword: 12 ticks).
    public static final float CHARGE_READY = 0.95F;
    public static final int IDLE_TICKS_FOR_SWEEP = 26; // 1.3 s
    // Bobbing at the water surface leaves the water for a few ticks.
    private static final int SWIM_GRACE_TICKS = 5;

    /**
     * Everything the decision depends on, read from the live player.
     * fall_distance is the game's own Entity.fallDistance, not a client-side estimate.
     */
    public record Frame(boolean on_ground, boolean jump_held,
                        boolean in_water, boolean in_lava, boolean climbing, boolean riding, boolean flying,
                        boolean blinded, boolean slow_falling, boolean levitating,
                        boolean sprinting, double velocity_y, double fall_distance, float charge) {
        /** A state in which a jump-crit cannot happen (or fall distance does not accumulate). */
        public boolean crit_blocked() {
            return in_water || in_lava || climbing || riding || flying || blinded || slow_falling || levitating;
        }
    }

    public enum Move { WAIT, CRIT, SWEEP }

    /** Why a crit is allowed or not, first matching reason wins. */
    public enum Verdict {
        ALLOWED, COOLDOWN, IN_WATER, IN_LAVA, CLIMBING, RIDING, FLYING, BLINDNESS, SLOW_FALLING, LEVITATION,
        ON_GROUND, NOT_FALLING, SPRINTING
    }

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
     * The airborne branch is a prediction (the tick has not run yet); the final crit decision
     * in decide() is made on the real post-move state.
     */
    public boolean needs_sprint_off(Frame before) {
        if (before.charge() < CHARGE_READY) return false;
        if (before.on_ground()) return sweeping() && (!before.jump_held() || before.crit_blocked());
        return !before.crit_blocked() && (before.velocity_y() < 0.0 || before.fall_distance() > 0.0);
    }

    /** After the player moved: the server already has this tick's position. */
    public Move decide(Frame now) {
        if (now.charge() < CHARGE_READY) return Move.WAIT;
        if (crit_verdict(now) == Verdict.ALLOWED) return Move.CRIT;
        if (!sweeping()) return Move.WAIT;
        if (now.on_ground()) return now.sprinting() ? Move.WAIT : Move.SWEEP;
        return now.crit_blocked() ? Move.SWEEP : Move.WAIT;
    }

    public static boolean can_crit(Frame now) {
        return crit_verdict(now) == Verdict.ALLOWED;
    }

    /** All conditions at once: cooldown, environment/status blockers, airborne, falling, not sprinting. */
    public static Verdict crit_verdict(Frame now) {
        if (!(now.charge() >= CHARGE_READY)) return Verdict.COOLDOWN;
        if (now.in_water()) return Verdict.IN_WATER;
        if (now.in_lava()) return Verdict.IN_LAVA;
        if (now.climbing()) return Verdict.CLIMBING;
        if (now.riding()) return Verdict.RIDING;
        if (now.flying()) return Verdict.FLYING;
        if (now.blinded()) return Verdict.BLINDNESS;
        if (now.slow_falling()) return Verdict.SLOW_FALLING;
        if (now.levitating()) return Verdict.LEVITATION;
        if (now.on_ground()) return Verdict.ON_GROUND;
        if (!(now.fall_distance() > 0.0)) return Verdict.NOT_FALLING;
        if (now.sprinting()) return Verdict.SPRINTING;
        return Verdict.ALLOWED;
    }
}
