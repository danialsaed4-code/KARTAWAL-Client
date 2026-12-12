// Java 21 | TriggerBotDiagnostics.java | Debug Mode logging, counters, CPS from processed attacks
package dev.cipher.triggerbot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Counters are cumulative from the last reset_all() (module disable). new_session() clears only
 * transient state (CPS window, log de-duplication) when the player or world is replaced.
 * Identity that always holds: ATTACK_ATTEMPTS == LOCAL_ATTACK_CALLS + ATTACKS_REJECTED + ATTACK_EXCEPTIONS.
 * TARGET_CHECKS == TARGETS_AVAILABLE + TARGETS_UNAVAILABLE.
 */
public final class TriggerBotDiagnostics {
    public enum Counter {
        TARGET_CHECKS, TARGETS_AVAILABLE, TARGETS_UNAVAILABLE,
        ATTACK_ATTEMPTS, LOCAL_ATTACK_CALLS, ATTACKS_REJECTED, ATTACK_EXCEPTIONS,
        STATE_ERRORS, COOLDOWN_ERRORS, SMART_CRIT_ERRORS,
        WEAPON_CHANGES, SESSION_CHANGES
    }

    private static final Logger LOG = LoggerFactory.getLogger("triggerbot");
    /** One second of game time. */
    public static final int CPS_WINDOW_TICKS = 20;

    private final EnumMap<Counter, Long> counters = new EnumMap<>(Counter.class);
    private final TreeMap<String, Long> refusals = new TreeMap<>();
    private final ArrayDeque<Long> attack_ticks = new ArrayDeque<>();
    private String last_tick_line = "";
    private String last_refusal = "";

    public TriggerBotDiagnostics() {
        reset_all();
    }

    public void reset_all() {
        for (Counter counter : Counter.values()) counters.put(counter, 0L);
        refusals.clear();
        new_session();
    }

    /** Player or world was replaced: forget transient state, keep totals. */
    public void new_session() {
        attack_ticks.clear();
        last_tick_line = "";
        last_refusal = "";
    }

    public boolean debug() {
        return TBConfig.get().debug;
    }

    public void count(Counter counter) {
        counters.merge(counter, 1L, Long::sum);
    }

    public long get(Counter counter) {
        return counters.get(counter);
    }

    public Map<String, Long> refusals() {
        return refusals;
    }

    /** Attacks processed during the last CPS_WINDOW_TICKS world ticks. */
    public int cps(long world_time) {
        return count_in_window(attack_ticks, world_time, CPS_WINDOW_TICKS);
    }

    /** A tick where the bot enabled and did not attack, with the single reason. */
    public void refusal(String reason, long world_time) {
        refusals.merge(reason, 1L, Long::sum);
        if (debug() && !reason.equals(last_refusal)) LOG.info("no attack | tick={} | {}", world_time, reason);
        last_refusal = reason;
    }

    /** attackEntity returned normally. The only place that feeds CPS. */
    public void attack_processed(long world_time, String detail) {
        count(Counter.LOCAL_ATTACK_CALLS);
        attack_ticks.addLast(world_time);
        while (!attack_ticks.isEmpty() && attack_ticks.peekFirst() <= world_time - CPS_WINDOW_TICKS) {
            attack_ticks.removeFirst();
        }
        last_refusal = "";
        if (debug()) LOG.info("attack processed | tick={} | cps={} | total={} | {}",
                world_time, cps(world_time), get(Counter.LOCAL_ATTACK_CALLS), detail);
    }

    /** Refused inside the controller after an attempt was made. */
    public void attack_rejected(String reason, long world_time) {
        count(Counter.ATTACKS_REJECTED);
        refusal(reason, world_time);
    }

    public void attack_exception(long world_time, RuntimeException error) {
        count(Counter.ATTACK_EXCEPTIONS);
        count(Counter.STATE_ERRORS);
        LOG.warn("attack FAILED | tick={} | {}", world_time, error.toString());
    }

    public void error(String what, RuntimeException error) {
        count(Counter.STATE_ERRORS);
        LOG.warn("{} | {}", what, error.toString());
    }

    public void note(String message) {
        if (debug()) LOG.info(message);
    }

    public void transition(Enum<?> from, Enum<?> to, String why) {
        if (debug()) LOG.info("state {} -> {} | {}", from, to, why);
    }

    public void target(TargetManager.Change change, TargetManager.Result result) {
        if (!debug() || change == TargetManager.Change.NONE) return;
        LOG.info("target {} | {}", change, describe(result));
    }

    /** Per-tick line, written only when its content changed. */
    public void tick(long world_time, Enum<?> state, String eligibility,
                     TargetManager.Result target, String rotation, float charge,
                     CritBrain.Frame frame, CritBrain.Verdict crit) {
        if (!debug()) return;
        String line = String.format(Locale.ROOT,
                "state=%s | eligible=%s | %s | rotation=%s | charge=%.1f%s | crit=%s | ground=%b sprint=%b blocked=%b fall=%.2f vy=%.2f",
                state, eligibility == null ? "yes" : "no(" + eligibility + ")", describe(target), rotation,
                charge, charge >= CritBrain.CHARGE_READY ? "(ready)" : "", crit,
                frame.on_ground(), frame.sprinting(), frame.crit_blocked(), frame.fall_distance(), frame.velocity_y());
        if (line.equals(last_tick_line)) return;
        last_tick_line = line;
        LOG.info("tick {} | {}", world_time, line);
    }

    public String summary() {
        StringBuilder out = new StringBuilder("stats:");
        for (Counter counter : Counter.values()) out.append(' ').append(counter).append('=').append(counters.get(counter));
        out.append(" | refusals=").append(refusals);
        return out.toString();
    }

    public void log_summary() {
        if (debug()) LOG.info(summary());
    }

    private static String describe(TargetManager.Result result) {
        if (result.entity() == null) return "target=none";
        return String.format(Locale.ROOT, "target=%s#%d verdict=%s dist=%.2f visible=%b",
                result.entity().getType().getUntranslatedName(), result.entity().getId(),
                result.verdict(), result.distance(), result.visible());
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
