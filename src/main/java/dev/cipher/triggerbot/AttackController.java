// Java 21 | AttackController.java | single owner of attack state and execution, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.Hand;

import java.util.Locale;

import static dev.cipher.triggerbot.TriggerBotDiagnostics.Counter;

/**
 * State machine, evaluated once per client tick in after_tick:
 * DISABLED        module off, or no player/world/interaction manager
 * SUSPENDED       GameStateManager refuses (screen, pause, dead, spectator, using item, no connection)
 * NO_TARGET       crosshair holds no entity
 * TARGET_REJECTED an entity is there but failed TargetManager or RotationValidator
 * COOLDOWN        valid target, vanilla charge below CritBrain.CHARGE_READY (or main-hand item just changed)
 * POSITIONING     valid target, charge ready, CritBrain waits for crit/sweep conditions or an attack was refused
 * ATTACKING       attackEntity was called and returned normally in this tick
 */
public final class AttackController {
    public enum State { DISABLED, SUSPENDED, NO_TARGET, TARGET_REJECTED, COOLDOWN, POSITIONING, ATTACKING }

    private final GameStateManager game = new GameStateManager();
    private final CooldownManager cooldown = new CooldownManager();
    private final TargetManager targets = new TargetManager();
    private final CritBrain brain = new CritBrain();
    private final TriggerBotDiagnostics diagnostics = new TriggerBotDiagnostics();

    private State state = State.DISABLED;
    private boolean block_sprint;
    private boolean sprint_dropped;
    private boolean attacking; // re-entrancy guard
    private String last_hit = "";
    private String status = "";
    private String rotation_note = "-";

    public boolean block_sprint() {
        return block_sprint;
    }

    public String status() {
        return status;
    }

    public State state() {
        return state;
    }

    public TriggerBotDiagnostics diagnostics() {
        return diagnostics;
    }

    /** Start of the client tick, before the player moves: decide whether sprint must be dropped. */
    public void before_tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        TBConfig config = TBConfig.get();

        block_sprint = config.enabled
                && game.block_reason(client) == null
                && targets.evaluate(client, config).ok()
                && brain.needs_sprint_off(game.snapshot(client, player,
                        CooldownManager.sanitize(cooldown.read(player, 1.5F))));

        if (block_sprint) {
            if (player.isSprinting()) {
                player.setSprinting(false);
                sprint_dropped = true;
            }
        } else if (sprint_dropped) {
            sprint_dropped = false;
            if (player != null && client.options.forwardKey.isPressed()
                    && !player.isSneaking() && !player.isUsingItem()) {
                player.setSprinting(true);
            }
        }
    }

    /** End of the client tick, after the player moved: the one place that may attack. */
    public void after_tick(MinecraftClient client) {
        TBConfig config = TBConfig.get();
        ClientPlayerEntity player = client.player;
        if (!config.enabled || player == null || client.world == null || client.interactionManager == null) {
            disable();
            return;
        }

        if (game.track(client, player)) {
            brain.reset();
            cooldown.reset();
            targets.reset();
            diagnostics.new_session();
            diagnostics.count(Counter.SESSION_CHANGES);
            diagnostics.note("session changed (player or world replaced): state cleared");
        }
        long world_time = client.world.getTime();

        float raw_charge = cooldown.read(player, 0.5F);
        float charge = CooldownManager.sanitize(raw_charge);
        CooldownManager.Anomaly anomaly = cooldown.check(raw_charge, charge, world_time);
        if (anomaly != CooldownManager.Anomaly.NONE) {
            diagnostics.count(Counter.COOLDOWN_ERRORS);
            diagnostics.note("cooldown anomaly: " + anomaly);
        }
        boolean weapon_changed = cooldown.weapon_changed(player);
        if (weapon_changed) {
            diagnostics.count(Counter.WEAPON_CHANGES);
            diagnostics.note("main-hand item changed");
        }

        CritBrain.Frame frame = game.snapshot(client, player, charge);
        brain.observe(frame);
        CritBrain.Verdict crit = CritBrain.crit_verdict(frame);

        String blocked = game.block_reason(client);
        TargetManager.Result target;
        if (blocked == null) {
            target = targets.evaluate(client, config);
            diagnostics.count(Counter.TARGET_CHECKS);
            diagnostics.count(target.ok() ? Counter.TARGETS_AVAILABLE : Counter.TARGETS_UNAVAILABLE);
        } else {
            target = new TargetManager.Result(null, TargetManager.Verdict.NO_HIT, Double.NaN, false);
        }
        diagnostics.target(targets.track(target), target);

        RotationValidator.Result rotation = null;
        CritBrain.Move move = CritBrain.Move.WAIT;
        String refusal = null;
        State next;
        if (blocked != null) {
            next = State.SUSPENDED;
            refusal = "suspended:" + blocked;
        } else if (!target.ok()) {
            boolean none = target.verdict() == TargetManager.Verdict.NO_HIT;
            next = none ? State.NO_TARGET : State.TARGET_REJECTED;
            refusal = none ? "no_target" : "target:" + target.verdict();
        } else {
            rotation = RotationValidator.validate(player, target.entity());
            if (!rotation.ok()) {
                next = State.TARGET_REJECTED;
                refusal = "rotation:" + rotation.reason();
            } else if (weapon_changed) {
                next = State.COOLDOWN;
                refusal = "weapon_changed";
            } else {
                move = brain.decide(frame);
                if (move == CritBrain.Move.WAIT) {
                    next = cooldown.charged(charge) ? State.POSITIONING : State.COOLDOWN;
                    refusal = !cooldown.charged(charge) ? "cooldown"
                            : brain.sweeping() ? "sweep:not_applicable" : "crit:" + crit;
                } else {
                    next = State.POSITIONING;
                }
            }
        }
        rotation_note = rotation == null ? "-" : rotation.reason();

        if (move != CritBrain.Move.WAIT) {
            diagnostics.count(Counter.ATTACK_ATTEMPTS);
            if (attack(client, player, target.entity(), move, frame, world_time, charge)) next = State.ATTACKING;
        } else if (refusal != null) {
            diagnostics.refusal(refusal, world_time);
        }

        transition(next, refusal != null ? refusal : "attack " + move);
        diagnostics.tick(world_time, state, blocked, target, rotation_note, charge, frame, crit);
        status = describe(frame, target, blocked, crit, world_time);
    }

    /** @return true only if attackEntity was called and returned normally. */
    private boolean attack(MinecraftClient client, ClientPlayerEntity player, Entity target,
                           CritBrain.Move move, CritBrain.Frame frame, long world_time, float charge) {
        if (attacking) {
            diagnostics.attack_rejected("reentrant", world_time);
            return false;
        }
        if (cooldown.attacked_this_tick(world_time)) {
            diagnostics.attack_rejected("duplicate_tick", world_time);
            return false;
        }
        if (target.isRemoved() || !target.isAlive() || client.world.getEntityById(target.getId()) != target) {
            diagnostics.count(Counter.STATE_ERRORS);
            diagnostics.attack_rejected("target_stale_at_attack", world_time);
            return false;
        }
        if (move == CritBrain.Move.CRIT && !CritBrain.can_crit(frame)) {
            diagnostics.count(Counter.SMART_CRIT_ERRORS);
            diagnostics.attack_rejected("smart_crit_invariant:" + CritBrain.crit_verdict(frame), world_time);
            return false;
        }
        attacking = true;
        try {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
            cooldown.mark_attack(world_time);
            last_hit = move == CritBrain.Move.CRIT ? "крит" : "сплеш";
            diagnostics.attack_processed(world_time, String.format(Locale.ROOT,
                    "%s | %s#%d | charge=%.2f", move, target.getType().getUntranslatedName(), target.getId(), charge));
            return true;
        } catch (RuntimeException e) {
            diagnostics.attack_exception(world_time, e);
            return false;
        } finally {
            attacking = false;
        }
    }

    /** A tick handler threw: never let it escape into the game loop. */
    public void on_error(RuntimeException error) {
        block_sprint = false;
        attacking = false;
        diagnostics.error("controller error", error);
    }

    private void transition(State next, String why) {
        if (next == state) return;
        diagnostics.transition(state, next, why);
        state = next;
    }

    /** Module disabled or no session: forget everything. before_tick has already restored sprint. */
    private void disable() {
        if (state != State.DISABLED) diagnostics.log_summary();
        block_sprint = false;
        sprint_dropped = false;
        attacking = false;
        brain.reset();
        cooldown.reset();
        targets.reset();
        game.reset();
        diagnostics.reset_all();
        last_hit = "";
        status = "";
        rotation_note = "-";
        transition(State.DISABLED, "module disabled or no session");
    }

    private String describe(CritBrain.Frame frame, TargetManager.Result target, String blocked,
                            CritBrain.Verdict crit, long world_time) {
        String cps = diagnostics.debug() ? " | CPS " + diagnostics.cps(world_time) : "";
        if (blocked != null) return "пауза" + cps;
        if (brain.sweeping()) {
            return (last_hit.isEmpty() ? "сплеши" : "сплеши | был " + last_hit) + cps;
        }
        String reason;
        if (target.verdict() == TargetManager.Verdict.NO_HIT) {
            reason = "нет цели";
        } else if (!target.ok()) {
            reason = "цель отклонена: " + target.verdict().name().toLowerCase(Locale.ROOT);
        } else if (!rotation_note.equals("ok")) {
            reason = "цель отклонена: " + rotation_note;
        } else {
            reason = switch (crit) {
                case ALLOWED -> "удар";
                case COOLDOWN -> "кулдаун";
                case ON_GROUND -> "на земле";
                case NOT_FALLING -> "взлёт";
                case SPRINTING -> "мешает спринт";
                default -> "крит невозможен (" + crit.name().toLowerCase(Locale.ROOT) + ")";
            };
        }
        return "криты | " + reason + (last_hit.isEmpty() ? "" : " | был " + last_hit) + cps;
    }
}
