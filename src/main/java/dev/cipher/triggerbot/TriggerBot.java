// Java 21, TriggerBot.java, Fabric client mod, Minecraft 1.21.4, Yarn mappings
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;

public final class TriggerBot {
    public static boolean block_sprint;
    public static String state = "";

    private static final CritBrain BRAIN = new CritBrain();
    private static final HitTiming TIMING = new HitTiming();
    private static boolean sprint_dropped;
    private static String last_hit = "";
    private static float fall_height;
    private static double last_y = Double.NaN;

    private TriggerBot() {
    }

    public static void before_tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;

        block_sprint = TBConfig.get().enabled
                && can_attack(client)
                && target(client) != null
                && BRAIN.needs_sprint_off(snapshot(client, player, 1.5f));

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

    public static void after_tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (!TBConfig.get().enabled || player == null || client.world == null
                || client.interactionManager == null) {
            reset();
            return;
        }

        track_fall(player);
        CritBrain.Frame frame = snapshot(client, player, 0.5f);
        BRAIN.observe(frame);

        if (!can_attack(client)) {
            TIMING.reset();
            state = "пауза";
            return;
        }

        Entity target = target(client);
        CritBrain.Move move = target == null ? CritBrain.Move.WAIT : BRAIN.decide(frame);

        boolean fire = TIMING.update(
                target == null ? HitTiming.NO_TARGET : target.getId(),
                move != CritBrain.Move.WAIT,
                move == CritBrain.Move.CRIT && lands_next_tick(client, player));

        if (fire) {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
            last_hit = move == CritBrain.Move.CRIT ? "крит" : "сплеш";
        }
        state = describe(frame, target != null);
    }

    private static boolean lands_next_tick(MinecraftClient client, ClientPlayerEntity player) {
        double dy = player.getVelocity().y;
        return !client.world.isSpaceEmpty(player, player.getBoundingBox().offset(0.0, dy, 0.0));
    }

    private static String describe(CritBrain.Frame frame, boolean has_target) {
        if (BRAIN.sweeping()) {
            return last_hit.isEmpty() ? "сплеши" : "сплеши | был " + last_hit;
        }
        String reason;
        if (!has_target) {
            reason = "нет цели";
        } else if (frame.crit_blocked()) {
            reason = "крит невозможен (вода/эффект)";
        } else if (frame.on_ground()) {
            reason = "на земле";
        } else if (frame.fall_distance() <= 0.0f) {
            reason = "взлёт";
        } else if (frame.sprinting()) {
            reason = "мешает спринт";
        } else if (frame.charge() < CritBrain.CHARGE_READY) {
            reason = "кулдаун";
        } else {
            reason = "удар";
        }
        return "криты | " + reason + (last_hit.isEmpty() ? "" : " | был " + last_hit);
    }

    private static void track_fall(ClientPlayerEntity player) {
        double y = player.getY();
        if (player.isOnGround() || crit_blocked(player)) {
            fall_height = 0.0f;
        } else if (y < last_y) {
            fall_height += (float) (last_y - y);
        }
        last_y = y;
    }

    private static boolean crit_blocked(ClientPlayerEntity player) {
        return player.isTouchingWater()
                || player.isClimbing()
                || player.hasVehicle()
                || player.getAbilities().flying
                || player.hasStatusEffect(StatusEffects.BLINDNESS)
                || player.hasStatusEffect(StatusEffects.SLOW_FALLING)
                || player.hasStatusEffect(StatusEffects.LEVITATION);
    }

    private static void reset() {
        BRAIN.reset();
        TIMING.reset();
        block_sprint = false;
        sprint_dropped = false;
        last_hit = "";
        state = "";
        fall_height = 0.0f;
        last_y = Double.NaN;
    }

    private static boolean can_attack(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        return player != null
                && client.world != null
                && client.interactionManager != null
                && client.currentScreen == null
                && player.isAlive()
                && !player.isSpectator()
                && !player.isUsingItem();
    }

    private static CritBrain.Frame snapshot(MinecraftClient client, ClientPlayerEntity player, float tick_delta) {
        return new CritBrain.Frame(
                player.isOnGround(),
                client.options.jumpKey.isPressed(),
                crit_blocked(player),
                player.isSprinting(),
                player.getVelocity().y,
                fall_height,
                player.getAttackCooldownProgress(tick_delta));
    }

    private static Entity target(MinecraftClient client) {
        if (!(client.crosshairTarget instanceof EntityHitResult hit)) return null;
        Entity entity = hit.getEntity();
        return allowed(TBConfig.get(), client, entity) ? entity : null;
    }

    private static boolean allowed(TBConfig config, MinecraftClient client, Entity entity) {
        if (entity == null || entity == client.player || !entity.isAlive()) return false;
        if (entity instanceof PlayerEntity other_player) return config.players && !other_player.isSpectator();
        if (entity instanceof Monster) return config.hostile;
        if (entity instanceof MobEntity) return config.passive;
        return config.other && entity.isAttackable();
    }
}
