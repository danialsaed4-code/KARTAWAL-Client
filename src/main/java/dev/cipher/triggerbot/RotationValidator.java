// Java 21 | RotationValidator.java | look-ray vs target hitbox, Minecraft 1.21.4 Yarn | read-only, never rotates the camera
package dev.cipher.triggerbot;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Checks that the player's current view ray (yaw/pitch as the client holds them right now)
 * actually passes through the target's hitbox within reach. Needed because
 * MinecraftClient.crosshairTarget is refreshed per rendered frame, not per tick,
 * so it can describe a ray the player no longer has.
 * Coordinates: Minecraft world space, Y up, yaw/pitch handled by Entity#getRotationVec.
 */
public final class RotationValidator {
    public record Result(boolean ok, String reason, double distance) {
        static Result pass(double distance) { return new Result(true, "ok", distance); }
        static Result fail(String reason) { return new Result(false, reason, Double.NaN); }
    }

    private RotationValidator() {
    }

    public static Result validate(ClientPlayerEntity player, Entity target) {
        float yaw = player.getYaw();
        float pitch = player.getPitch();
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return Result.fail("bad_rotation");

        Vec3d eye = player.getEyePos();
        Vec3d look = player.getRotationVec(1.0F);
        double length_sq = look.lengthSquared();
        if (length_sq < 0.99 || length_sq > 1.01) return Result.fail("bad_direction");

        Box box = target.getBoundingBox().expand(target.getTargetingMargin());
        double reach = player.getEntityInteractionRange();
        double entry = ray_box_entry(eye.x, eye.y, eye.z, look.x, look.y, look.z,
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, reach);
        if (Double.isNaN(entry)) return Result.fail("ray_misses_hitbox");
        return Result.pass(entry);
    }

    /** Euclidean distance from a point to the closest point of an axis-aligned box (0 when inside). */
    public static double box_distance(double px, double py, double pz,
                                      double min_x, double min_y, double min_z,
                                      double max_x, double max_y, double max_z) {
        double dx = Math.max(Math.max(min_x - px, 0.0), px - max_x);
        double dy = Math.max(Math.max(min_y - py, 0.0), py - max_y);
        double dz = Math.max(Math.max(min_z - pz, 0.0), pz - max_z);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * Slab test. Returns the ray parameter t (distance for a unit direction) where the ray first
     * touches the box, 0 if the origin is inside, or NaN if it misses or the entry is beyond max_t.
     */
    public static double ray_box_entry(double ox, double oy, double oz,
                                       double dx, double dy, double dz,
                                       double min_x, double min_y, double min_z,
                                       double max_x, double max_y, double max_z,
                                       double max_t) {
        double t_min = 0.0;
        double t_max = max_t;
        double[] origin = {ox, oy, oz};
        double[] dir = {dx, dy, dz};
        double[] lo = {min_x, min_y, min_z};
        double[] hi = {max_x, max_y, max_z};
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(dir[axis]) < 1.0E-12) {
                if (origin[axis] < lo[axis] || origin[axis] > hi[axis]) return Double.NaN;
                continue;
            }
            double t1 = (lo[axis] - origin[axis]) / dir[axis];
            double t2 = (hi[axis] - origin[axis]) / dir[axis];
            if (t1 > t2) {
                double swap = t1;
                t1 = t2;
                t2 = swap;
            }
            t_min = Math.max(t_min, t1);
            t_max = Math.min(t_max, t2);
            if (t_min > t_max) return Double.NaN;
        }
        return t_min;
    }
}
