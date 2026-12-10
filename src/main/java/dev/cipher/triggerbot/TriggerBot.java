// Java 21 | TriggerBot.java | game glue | Fabric client, Minecraft 1.21.4 (Yarn)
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
    /** Read by ClientPlayerEntityMixin. */
    public static boolean block_sprint;
    public static String state = "";

    private static final CritBrain BRAIN = new CritBrain();
    private static boolean sprint_dropped;
    private static String last_hit = "";
    // Counted from the player's height, the same way the server does it.
    private static float fall_height;
    private static double last_y = Double.NaN;

    private TriggerBot() {}

    public static void before_tick(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        block_sprint = TBConfig.get().enabled && can_attack(mc) && target(mc) != null
                && BRAIN.needs_sprint_off(snapshot(mc, player, 1.5F));

        if (block_sprint) {
            if (player.isSprinting()) {
                player.setSprinting(false);
                sprint_dropped = true;
            }
        } else if (sprint_dropped) {
            sprint_dropped = false;
            // Sprint key / toggle restores itself; this covers double-tap W.
            if (player != null && mc.options.forwardKey.isPressed() && !player.isSneaking() && !player.isUsingItem()) {
                player.setSprinting(true);
            }
        }
    }

    public static void after_tick(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        if (!TBConfig.get().enabled || player == null || mc.world == null || mc.interactionManager == null) {
            reset();
            return;
        }

        track_fall(player);
        CritBrain.Frame now = snapshot(mc, player, 0.5F);
        BRAIN.observe(now);

        if (!can_attack(mc)) {
            state = "пауза";
            return;
        }

        Entity target = target(mc);
        CritBrain.Move move = target == null ? CritBrain.Move.WAIT : BRAIN.decide(now);
        if (move != CritBrain.Move.WAIT) {
            mc.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
            last_hit = move == CritBrain.Move.CRIT ? "крит" : "сплеш";
        }
        state = describe(now, target != null);
    }

    // In crit mode the HUD names the first condition that holds the hit back.
    private static String describe(CritBrain.Frame now, boolean has_target) {
        if (BRAIN.sweeping()) return last_hit.isEmpty() ? "сплеши" : "сплеши | был " + last_hit;
        String why;
        if (!has_target) why = "нет цели";
        else if (now.crit_blocked()) why = "крит невозможен (вода/эффект)";
        else if (now.on_ground()) why = "на земле";
        else if (now.fall_distance() <= 0.0F) why = "взлёт";
        else if (now.sprinting()) why = "мешает спринт";
        else if (now.charge() < CritBrain.CHARGE_READY) why = "кулдаун";
        else why = "удар";
        return "криты | " + why + (last_hit.isEmpty() ? "" : " | был " + last_hit);
    }

    private static void track_fall(ClientPlayerEntity player) {
        double y = player.getY();
        if (player.isOnGround() || crit_blocked(player)) fall_height = 0.0F;
        else if (y < last_y) fall_height += (float) (last_y - y);
        last_y = y;
    }

    // Every state in which vanilla cannot produce a crit.
    private static boolean crit_blocked(ClientPlayerEntity player) {
        return player.isTouchingWater() || player.isClimbing() || player.hasVehicle()
                || player.getAbilities().flying
                || player.hasStatusEffect(StatusEffects.BLINDNESS)
                || player.hasStatusEffect(StatusEffects.SLOW_FALLING)
                || player.hasStatusEffect(StatusEffects.LEVITATION);
    }

    private static void reset() {
        BRAIN.reset();
        block_sprint = false;
        sprint_dropped = false;
        last_hit = "";
        state = "";
        fall_height = 0.0F;
        last_y = Double.NaN;
    }

    private static boolean can_attack(MinecraftClient mc) {
        ClientPlayerEntity player = mc.player;
        return player != null && mc.world != null && mc.interactionManager != null && mc.currentScreen == null
                && player.isAlive() && !player.isSpectator() && !player.isUsingItem();
    }

    private static CritBrain.Frame snapshot(MinecraftClient mc, ClientPlayerEntity player, float cooldown_base) {
        return new CritBrain.Frame(player.isOnGround(), mc.options.jumpKey.isPressed(), crit_blocked(player),
                player.isSprinting(), player.getVelocity().y, fall_height,
                player.getAttackCooldownProgress(cooldown_base));
    }

    private static Entity target(MinecraftClient mc) {
        if (!(mc.crosshairTarget instanceof EntityHitResult hit)) return null;
        Entity entity = hit.getEntity();
        return allowed(TBConfig.get(), mc, entity) ? entity : null;
    }

    private static boolean allowed(TBConfig config, MinecraftClient mc, Entity entity) {
        if (entity == null || entity == mc.player || !entity.isAlive()) return false;
        if (entity instanceof PlayerEntity other) return config.players && !other.isSpectator();
        if (entity instanceof Monster) return config.hostile;
        if (entity instanceof MobEntity) return config.passive;
        return config.other && entity.isAttackable();
    }
}
