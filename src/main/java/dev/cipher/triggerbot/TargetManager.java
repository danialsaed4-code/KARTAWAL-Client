// Java 21 | TargetManager.java | centralized target validation, Minecraft 1.21.4 Yarn
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

public final class TargetManager {
    public enum Verdict { OK, NO_HIT, SELF, REMOVED, STALE, DEAD, FILTERED, OUT_OF_REACH, NOT_VISIBLE }

    public enum Change { NONE, ACQUIRED, SWITCHED, LOST }

    public record Result(Entity entity, Verdict verdict, double distance, boolean visible) {
        public boolean ok() {
            return verdict == Verdict.OK;
        }
    }

    private static final int NO_ID = Integer.MIN_VALUE;
    private static final Result NO_HIT = new Result(null, Verdict.NO_HIT, Double.NaN, false);

    private int tracked_id = NO_ID;

    public void reset() {
        tracked_id = NO_ID;
    }

    /** Pure with respect to this object: no state is touched, safe to call from anywhere in a tick. */
    public Result evaluate(MinecraftClient client, TBConfig config) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;
        if (player == null || world == null) return NO_HIT;
        if (!(client.crosshairTarget instanceof EntityHitResult hit)) return NO_HIT;

        Entity entity = hit.getEntity();
        if (entity == player) return new Result(entity, Verdict.SELF, Double.NaN, false);
        if (entity.isRemoved()) return new Result(entity, Verdict.REMOVED, Double.NaN, false);
        if (world.getEntityById(entity.getId()) != entity) return new Result(entity, Verdict.STALE, Double.NaN, false);
        if (!entity.isAlive()) return new Result(entity, Verdict.DEAD, Double.NaN, false);
        if (!allowed(config, entity)) return new Result(entity, Verdict.FILTERED, Double.NaN, false);

        Vec3d eye = player.getEyePos();
        Box box = entity.getBoundingBox();
        double distance = RotationValidator.box_distance(eye.x, eye.y, eye.z,
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        if (!Double.isFinite(distance)) return new Result(entity, Verdict.STALE, Double.NaN, false);
        if (distance > player.getEntityInteractionRange()) {
            return new Result(entity, Verdict.OUT_OF_REACH, distance, false);
        }

        // Same shape type vanilla uses for the crosshair block test; ends just short of the hit point.
        Vec3d end = eye.add(hit.getPos().subtract(eye).multiply(0.999));
        RaycastContext context = new RaycastContext(eye, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player);
        boolean visible = world.raycast(context).getType() == HitResult.Type.MISS;
        if (!visible) return new Result(entity, Verdict.NOT_VISIBLE, distance, false);

        return new Result(entity, Verdict.OK, distance, true);
    }

    /** Once per tick: records acquisition, switch or loss of a valid target. */
    public Change track(Result result) {
        int id = result.ok() ? result.entity().getId() : NO_ID;
        Change change;
        if (id == tracked_id) change = Change.NONE;
        else if (tracked_id == NO_ID) change = Change.ACQUIRED;
        else if (id == NO_ID) change = Change.LOST;
        else change = Change.SWITCHED;
        tracked_id = id;
        return change;
    }

    private static boolean allowed(TBConfig config, Entity entity) {
        if (entity instanceof PlayerEntity other) return config.players && !other.isSpectator();
        if (entity instanceof Monster) return config.hostile;
        if (entity instanceof MobEntity) return config.passive;
        return config.other && entity.isAttackable();
    }
}
