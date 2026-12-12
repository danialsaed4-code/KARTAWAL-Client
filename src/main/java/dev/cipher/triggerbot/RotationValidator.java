// Java 21 | RotationValidator.java | view ray vs target hitbox, Minecraft 1.21.4 Yarn | read-only, never rotates the camera
package dev.cipher.triggerbot;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Checks that the player's current view ray passes through the target's hitbox within reach.
 * MinecraftClient.crosshairTarget is refreshed per rendered frame, not per tick, so it can
 * describe a ray the player no longer has.
 * Coordinates: Minecraft world space, +Y up, yaw 0 = +Z (south), pitch -90 = straight up, degrees.
 * Hitbox = Entity#getBoundingBox expanded by Entity#getTargetingMargin (same as vanilla targeting).
 */
public final class RotationValidator {
    public record Result(boolean ok, String reason, double distance, double angle_to_center_deg) {
        static Result pass(double distance, double angle) { return new Result(true, "ok", distance, angle); }
        static Result fail(String reason) { return new Result(false, reason, Double.NaN, Double.NaN); }
    }

    // MathHelper.sin/cos use a 65536-entry table (error ~1e-4), so the cross-check must be looser than that.
    private static final double DIRECTION_TOLERANCE = 2.0E-3;

    private RotationValidator() {
    }

    public static Result validate(ClientPlayerEntity player, Entity target) {
        float yaw = player.getYaw();
        float pitch = player.getPitch();
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) return Result.fail("bad_rotation");
        if (pitch < -90.0F || pitch > 90.0F) return Result.fail("pitch_out_of_range");

        Vec3d eye = player.getEyePos();
        if (!finite(eye.x, eye.y, eye.z)) return Result.fail("bad_eye_position");

        Vec3d look = player.getRotationVec(1.0F);
        double[] expected = look_vector(yaw, pitch);
        if (Math.abs(look.x - expected[0]) > DIRECTION_TOLERANCE
                || Math.abs(look.y - expected[1]) > DIRECTION_TOLERANCE
                || Math.abs(look.z - expected[2]) > DIRECTION_TOLERANCE) {
            return Result.fail("direction_mismatch");
        }

        Box box = target.getBoundingBox().expand(target.getTargetingMargin());
        if (!finite(box.minX, box.minY, box.minZ) || !finite(box.maxX, box.maxY, box.maxZ)) {
            return Result.fail("bad_target_box");
        }
        double reach = player.getEntityInteractionRange();
        double entry = ray_box_entry(eye.x, eye.y, eye.z, look.x, look.y, look.z,
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, reach);
        if (Double.isNaN(entry)) return Result.fail("ray_misses_hitbox");

        double angle = angle_degrees(look.x, look.y, look.z,
                (box.minX + box.maxX) * 0.5 - eye.x,
                (box.minY + box.maxY) * 0.5 - eye.y,
                (box.minZ + box.maxZ) * 0.5 - eye.z);
        return Result.pass(entry, angle);
    }

    /** Minecraft's own convention (Entity#getRotationVector): {x, y, z} unit vector. */
    public static double[] look_vector(float yaw_deg, float pitch_deg) {
        double pitch = pitch_deg * (Math.PI / 180.0);
        double yaw = -yaw_deg * (Math.PI / 180.0);
        double cos_yaw = Math.cos(yaw);
        double sin_yaw = Math.sin(yaw);
        double cos_pitch = Math.cos(pitch);
        double sin_pitch = Math.sin(pitch);
        return new double[]{sin_yaw * cos_pitch, -sin_pitch, cos_yaw * cos_pitch};
    }

    /** Angle between two vectors in degrees; NaN if either has no length. */
    public static double angle_degrees(double ax, double ay, double az, double bx, double by, double bz) {
        double la = Math.sqrt(ax * ax + ay * ay + az * az);
        double lb = Math.sqrt(bx * bx + by * by + bz * bz);
        if (!(la > 0.0) || !(lb > 0.0)) return Double.NaN;
        double cos = (ax * bx + ay * by + az * bz) / (la * lb);
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, cos))));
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

    private static boolean finite(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
