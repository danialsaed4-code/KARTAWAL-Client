// Java 21 | TriggerBot.java | thin facade kept for TriggerBotClient, TBScreen and the sprint mixin
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;

public final class TriggerBot {
    public static boolean block_sprint;
    public static String state = "";

    private static final AttackController CONTROLLER = new AttackController();

    private TriggerBot() {
    }

    public static void before_tick(MinecraftClient client) {
        try {
            CONTROLLER.before_tick(client);
        } catch (RuntimeException e) {
            CONTROLLER.on_error(e);
        }
        block_sprint = CONTROLLER.block_sprint();
    }

    public static void after_tick(MinecraftClient client) {
        try {
            CONTROLLER.after_tick(client);
        } catch (RuntimeException e) {
            CONTROLLER.on_error(e);
        }
        block_sprint = CONTROLLER.block_sprint();
        state = CONTROLLER.status();
    }
}
