// Java 21 | AttackController.java | single owner of attack state and execution, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.Hand;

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

    /** Start of the client tick, before the player moves: decide whether sprint must be dropped. */
    public void before_tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        TBConfig config = TBConfig.get();

        block_sprint = config.enabled
                && game.block_reason(client) == null
                && targets.evaluate(client, config).ok()
                && brain.needs_sprint_off(game.snapshot(client, player, cooldown.charge(player, 1.5F)));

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
            diagnostics.reset();
        }
        long world_time = client.world.getTime();
        float charge = cooldown.charge(player, 0.5F);
        CritBrain.Frame frame = game.snapshot(client, player, charge);
        brain.observe(frame);

        String blocked = game.block_reason(client);
        TargetManager.Result target = blocked == null ? targets.evaluate(client, config)
                : new TargetManager.Result(null, TargetManager.Verdict.NO_HIT, Double.NaN, false);
        diagnostics.target(targets.track(target), target);

        RotationValidator.Result rotation = null;
        CritBrain.Move move = CritBrain.Move.WAIT;
        State next;
        if (blocked != null) {
            next = State.SUSPENDED;
        } else if (!target.ok()) {
            next = target.verdict() == TargetManager.Verdict.NO_HIT ? State.NO_TARGET : State.TARGET_REJECTED;
        } else {
            rotation = RotationValidator.validate(player, target.entity());
            if (!rotation.ok()) {
                next = State.TARGET_REJECTED;
            } else {
                move = brain.decide(frame);
                next = move != CritBrain.Move.WAIT ? State.ATTACKING
                        : cooldown.charged(charge) ? State.POSITIONING : State.COOLDOWN;
            }
        }
        rotation_note = rotation == null ? "-" : rotation.reason();

        if (move != CritBrain.Move.WAIT) {
            attack(client, player, target.entity(), move, world_time, charge);
        }

        transition(next, blocked != null ? blocked : target.verdict() + "/" + rotation_note);
        diagnostics.tick(world_time, state, blocked, target, rotation_note, charge, frame);
        status = describe(frame, target, blocked, world_time);
    }

    private void attack(MinecraftClient client, ClientPlayerEntity player, Entity target,
                        CritBrain.Move move, long world_time, float charge) {
        if (attacking) {
            diagnostics.attack_skipped(world_time, "re-entrant call");
            return;
        }
        if (cooldown.attacked_this_tick(world_time)) {
            diagnostics.attack_skipped(world_time, "already attacked in this tick");
            return;
        }
        attacking = true;
        try {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
            cooldown.mark_attack(world_time);
            last_hit = move == CritBrain.Move.CRIT ? "крит" : "сплеш";
            diagnostics.attack_processed(world_time, String.format(java.util.Locale.ROOT,
                    "%s | %s#%d | charge=%.2f", move, target.getType().getUntranslatedName(), target.getId(), charge));
        } catch (RuntimeException e) {
            diagnostics.attack_failed(world_time, e.toString());
        } finally {
            attacking = false;
        }
    }

    private void transition(State next, String why) {
        if (next == state) return;
        diagnostics.transition(state, next, why);
        state = next;
    }

    /** Module disabled or no session: restore what we changed and forget everything. */
    private void disable() {
        block_sprint = false;
        sprint_dropped = false;
        brain.reset();
        cooldown.reset();
        targets.reset();
        game.reset();
        diagnostics.reset();
        last_hit = "";
        status = "";
        rotation_note = "-";
        transition(State.DISABLED, "module disabled or no session");
    }

    private String describe(CritBrain.Frame frame, TargetManager.Result target, String blocked, long world_time) {
        String cps = diagnostics.debug() ? " | CPS " + diagnostics.cps(world_time) : "";
        if (blocked != null) return "пауза" + cps;
        if (brain.sweeping()) {
            return (last_hit.isEmpty() ? "сплеши" : "сплеши | был " + last_hit) + cps;
        }
        String reason;
        if (target.verdict() == TargetManager.Verdict.NO_HIT) {
            reason = "нет цели";
        } else if (!target.ok()) {
            reason = "цель отклонена: " + target.verdict().name().toLowerCase(java.util.Locale.ROOT);
        } else if (!rotation_note.equals("ok") && !rotation_note.equals("-")) {
            reason = "цель отклонена: " + rotation_note;
        } else if (frame.crit_blocked()) {
            reason = "крит невозможен (вода/эффект)";
        } else if (frame.on_ground()) {
            reason = "на земле";
        } else if (frame.fall_distance() <= 0.0F) {
            reason = "взлёт";
        } else if (frame.sprinting()) {
            reason = "мешает спринт";
        } else if (frame.charge() < CritBrain.CHARGE_READY) {
            reason = "кулдаун";
        } else {
            reason = "удар";
        }
        return "криты | " + reason + (last_hit.isEmpty() ? "" : " | был " + last_hit) + cps;
    }
}
