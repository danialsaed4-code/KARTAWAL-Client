// Java 21 | TriggerBotDiagnostics.java | Debug Mode logging + CPS from processed attacks
package dev.cipher.triggerbot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Locale;

public final class TriggerBotDiagnostics {
    private static final Logger LOG = LoggerFactory.getLogger("triggerbot");
    /** One second of game time. */
    public static final int CPS_WINDOW_TICKS = 20;

    private final ArrayDeque<Long> attack_ticks = new ArrayDeque<>();
    private long total_attacks;
    private String last_tick_line = "";

    public void reset() {
        attack_ticks.clear();
        last_tick_line = "";
    }

    public boolean debug() {
        return TBConfig.get().debug;
    }

    /** Attacks processed during the last CPS_WINDOW_TICKS world ticks. */
    public int cps(long world_time) {
        return count_in_window(attack_ticks, world_time, CPS_WINDOW_TICKS);
    }

    public long total_attacks() {
        return total_attacks;
    }

    /** Counts only attacks that went through attackEntity without an exception. */
    public void attack_processed(long world_time, String detail) {
        attack_ticks.addLast(world_time);
        total_attacks++;
        trim(world_time);
        if (debug()) LOG.info("attack processed | tick={} | cps={} | total={} | {}",
                world_time, cps(world_time), total_attacks, detail);
    }

    public void attack_failed(long world_time, String detail) {
        if (debug()) LOG.warn("attack FAILED | tick={} | {}", world_time, detail);
    }

    public void attack_skipped(long world_time, String reason) {
        if (debug()) LOG.info("attack skipped | tick={} | {}", world_time, reason);
    }

    public void transition(AttackController.State from, AttackController.State to, String why) {
        if (debug()) LOG.info("state {} -> {} | {}", from, to, why);
    }

    public void target(TargetManager.Change change, TargetManager.Result result) {
        if (!debug() || change == TargetManager.Change.NONE) return;
        LOG.info("target {} | {}", change, describe(result));
    }

    /** Per-tick line, written only when its content changed to keep the log readable. */
    public void tick(long world_time, AttackController.State state, String eligibility,
                     TargetManager.Result target, String rotation, float charge, CritBrain.Frame frame) {
        if (!debug()) return;
        String line = String.format(Locale.ROOT,
                "state=%s | eligible=%s | %s | rotation=%s | charge=%.1f%s | ground=%b sprint=%b crit_blocked=%b fall=%.2f vy=%.2f",
                state, eligibility == null ? "yes" : "no(" + eligibility + ")", describe(target), rotation,
                charge, charge >= CritBrain.CHARGE_READY ? "(ready)" : "", frame.on_ground(), frame.sprinting(),
                frame.crit_blocked(), frame.fall_distance(), frame.velocity_y());
        if (line.equals(last_tick_line)) return;
        last_tick_line = line;
        LOG.info("tick {} | {}", world_time, line);
    }

    private static String describe(TargetManager.Result result) {
        if (result.entity() == null) return "target=none";
        return String.format(Locale.ROOT, "target=%s#%d verdict=%s dist=%.2f visible=%b",
                result.entity().getType().getUntranslatedName(), result.entity().getId(),
                result.verdict(), result.distance(), result.visible());
    }

    private void trim(long world_time) {
        while (!attack_ticks.isEmpty() && attack_ticks.peekFirst() <= world_time - CPS_WINDOW_TICKS) {
            attack_ticks.removeFirst();
        }
    }

    /** Pure: how many of the given tick stamps fall in (now - window, now]. */
    static int count_in_window(Iterable<Long> ticks, long now, int window) {
        int count = 0;
        for (long tick : ticks) {
            if (tick > now - window && tick <= now) count++;
        }
        return count;
    }
}
