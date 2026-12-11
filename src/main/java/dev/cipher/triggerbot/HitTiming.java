// Java 21, HitTiming.java, Fabric client mod, Minecraft 1.21.4. Все значения в тиках (1 тик = 50 мс).
package dev.cipher.triggerbot;

import java.util.Random;

public final class HitTiming {
    public static final int NO_TARGET = Integer.MIN_VALUE;

    // реакция на новую цель
    private static final double REACTION_MEAN = 3.0;
    private static final double REACTION_DEVIATION = 1.2;
    private static final int REACTION_MIN = 1;
    private static final int REACTION_MAX = 6;

    // пауза после того, как удар стал возможен
    private static final double STRIKE_MEAN = 1.2;
    private static final double STRIKE_DEVIATION = 1.0;
    private static final int STRIKE_MIN = 0;
    private static final int STRIKE_MAX = 4;

    // столько тиков цель можно терять из прицела без новой реакции
    private static final int LOST_GRACE = 5;

    private final Random random;
    private int target_id = NO_TARGET;
    private int lost_ticks;
    private int reaction_left;
    private int strike_left = -1;

    public HitTiming() {
        this(new Random());
    }

    public HitTiming(Random random) {
        this.random = random;
    }

    public void reset() {
        target_id = NO_TARGET;
        lost_ticks = 0;
        reaction_left = 0;
        strike_left = -1;
    }

    /**
     * Вызывать каждый тик. true = бить сейчас.
     *
     * @param seen_id     id цели в прицеле или NO_TARGET
     * @param ready       CritBrain разрешил удар (CRIT или SWEEP)
     * @param last_chance это крит, и на следующем тике игрок уже приземлится
     */
    public boolean update(int seen_id, boolean ready, boolean last_chance) {
        if (seen_id == NO_TARGET) {
            if (target_id != NO_TARGET && ++lost_ticks > LOST_GRACE) reset();
            strike_left = -1;
            return false;
        }
        lost_ticks = 0;

        if (seen_id != target_id) {
            target_id = seen_id;
            reaction_left = roll(REACTION_MEAN, REACTION_DEVIATION, REACTION_MIN, REACTION_MAX);
            strike_left = -1;
        }
        if (reaction_left > 0) {
            reaction_left--;
            return false;
        }
        if (!ready) {
            strike_left = -1;
            return false;
        }
        if (strike_left < 0) strike_left = roll(STRIKE_MEAN, STRIKE_DEVIATION, STRIKE_MIN, STRIKE_MAX);
        if (strike_left > 0 && !last_chance) {
            strike_left--;
            return false;
        }
        strike_left = -1;
        return true;
    }

    private int roll(double mean, double deviation, int min, int max) {
        long value = Math.round(mean + random.nextGaussian() * deviation);
        return (int) Math.max(min, Math.min(max, value));
    }
}
