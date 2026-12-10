// Java 21 | TriggerBotClient.java | Fabric client entrypoint, Minecraft 1.21.4
package dev.cipher.triggerbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class TriggerBotClient implements ClientModInitializer {
    private static KeyBinding open_key;
    private static KeyBinding toggle_key;

    @Override
    public void onInitializeClient() {
        TBConfig.load();

        open_key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.triggerbot.menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.triggerbot"));
        toggle_key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.triggerbot.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.triggerbot"));

        ClientTickEvents.START_CLIENT_TICK.register(TriggerBot::before_tick);
        ClientTickEvents.END_CLIENT_TICK.register(TriggerBotClient::end_tick);
        HudRenderCallback.EVENT.register((context, tick_counter) -> TBScreen.draw_hud(context));

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof GameMenuScreen) {
                Screens.getButtons(screen).add(ButtonWidget
                        .builder(Text.literal("Триггербот"), button -> client.setScreen(new TBScreen(screen)))
                        .dimensions(6, 6, 90, 20)
                        .build());
            }
        });
    }

    private static void end_tick(MinecraftClient client) {
        while (toggle_key.wasPressed()) {
            TBConfig config = TBConfig.get();
            config.enabled = !config.enabled;
            TBConfig.save();
            if (client.player != null) {
                String status = config.enabled ? "§aвключён" : "§cвыключен";
                client.player.sendMessage(Text.literal("Триггербот: " + status), true);
            }
        }
        while (open_key.wasPressed()) {
            if (client.currentScreen == null) client.setScreen(new TBScreen(null));
        }
        TriggerBot.after_tick(client);
    }
}
