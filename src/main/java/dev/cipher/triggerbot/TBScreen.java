// Java 21 | TBScreen.java | menu and HUD, Minecraft 1.21.4
package dev.cipher.triggerbot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

public final class TBScreen extends Screen {
    private static final int[][] THEMES = {
            {-7643914, -10262799}, {-15817239, -16337196}, {-15681151, -14498466}, {-770210, -429290}};
    private static final String[] THEME_NAMES = {"Фиолет", "Океан", "Мята", "Закат"};
    private static final String[] TABS = {"Умные криты", "Цели", "Вид"};
    private static final String[] CORNERS = {"Лев. верх", "Прав. верх", "Лев. низ", "Прав. низ"};

    private static final int C_BG = -267316967;
    private static final int C_SIDE = -15263966;
    private static final int C_CARD = -14869205;
    private static final int C_CARD_HI = -14211271;
    private static final int C_TXT = -1184265;
    private static final int C_DIM = -7500378;
    private static final int C_OFF = -12895406;
    private static final int C_WHITE = -1;
    private static final int C_ON = -11870592;
    private static final int C_BAD = -495247;

    private static final int WIN_W = 360;
    private static final int WIN_H = 224;
    private static final int TITLE_H = 26;
    private static final int SIDE_W = 92;

    private static int tab = 0;
    private static int win_x = -1;
    private static int win_y = -1;

    private final Screen parent;
    private final List<WItem> items = new ArrayList<>();
    private int ww;
    private int wh;
    private long t_open;
    private long t_last;
    private float dt;
    private float fade;
    private boolean moving;
    private int move_dx;
    private int move_dy;

    public TBScreen(Screen parent) {
        super(Text.literal("Триггербот"));
        this.parent = parent;
    }

    // ---- drawing helpers (ARGB) ----

    static int mix(int a, int b, float t) {
        t = Math.max(0.0F, Math.min(1.0F, t));
        int out = 0;
        for (int shift = 24; shift >= 0; shift -= 8) {
            int from = (a >>> shift) & 255;
            int to = (b >>> shift) & 255;
            out |= (Math.round(from + (to - from) * t) & 255) << shift;
        }
        return out;
    }

    static int with_alpha(int color, float alpha) {
        int a = Math.round(((color >>> 24) & 255) * Math.max(0.0F, Math.min(1.0F, alpha)));
        return a << 24 | color & 0xFFFFFF;
    }

    static void rrect(DrawContext context, int x, int y, int w, int h, int r, int color) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) {
            context.fill(x, y, x + w, y + h, color);
            return;
        }
        context.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt((double) r * r - dy * dy));
            context.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            context.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, color);
        }
    }

    private static void hgrad(DrawContext context, int x, int y, int w, int h, int left, int right) {
        for (int i = 0; i < w; i += 4) {
            context.fill(x + i, y, x + Math.min(w, i + 4), y + h, mix(left, right, (i + 2.0F) / w));
        }
    }

    private static boolean in(int px, int py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private static int acc1() {
        return THEMES[TBConfig.get().theme][0];
    }

    private static int acc2() {
        return THEMES[TBConfig.get().theme][1];
    }

    private int fd(int color) {
        return with_alpha(color, fade);
    }

    private void rr(DrawContext context, int x, int y, int w, int h, int r, int color) {
        rrect(context, x, y, w, h, r, fd(color));
    }

    private void tx(DrawContext context, String text, int x, int y, int color, boolean shadow) {
        int faded = fd(color);
        if ((faded >>> 24) < 8) return;
        context.drawText(textRenderer, text, x, y, faded, shadow);
    }

    private void txc(DrawContext context, String text, int center_x, int y, int color, boolean shadow) {
        tx(context, text, center_x - textRenderer.getWidth(text) / 2, y, color, shadow);
    }

    private List<String> wrap(String text, int max_width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && textRenderer.getWidth(candidate) > max_width) {
                lines.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(candidate);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    // ---- layout ----

    private int close_x() {
        return win_x + ww - 60;
    }

    private int tab_y(int index) {
        return win_y + TITLE_H + 6 + index * 22;
    }

    private void clamp_window() {
        win_x = Math.max(0, Math.min(width - ww, win_x));
        win_y = Math.max(0, Math.min(height - wh, win_y));
    }

    private void lay_out() {
        int y = win_y + TITLE_H + 10;
        for (WItem item : items) {
            item.x = win_x + SIDE_W + 10;
            item.y = y;
            item.w = ww - SIDE_W - 20;
            y += item.height() + 4;
        }
    }

    private void build_items() {
        items.clear();
        TBConfig config = TBConfig.get();
        switch (tab) {
            case 0 -> {
                items.add(new WSmartCrits());
                items.add(new WNote("Прыгаешь или держишь пробел - только криты."));
                items.add(new WNote("1.3 с без прыжка на земле или в воде - сплеши."));
                items.add(new WNote("Тайминги бот выбирает сам. Кого бить - вкладка Цели."));
            }
            case 1 -> {
                items.add(new WToggle("Игроки", "Другие игроки на сервере",
                        () -> config.players, value -> config.players = value));
                items.add(new WToggle("Враждебные мобы", "Зомби, скелеты, криперы и т.п.",
                        () -> config.hostile, value -> config.hostile = value));
                items.add(new WToggle("Мирные мобы", "Животные, жители, големы",
                        () -> config.passive, value -> config.passive = value));
                items.add(new WToggle("Прочие сущности", "Стойки для брони, лодки, кристаллы",
                        () -> config.other, value -> config.other = value));
            }
            default -> {
                items.add(new WToggle("Индикатор на экране", "Статус бота в углу экрана",
                        () -> config.hud, value -> config.hud = value));
                items.add(new WSegment("Угол индикатора", CORNERS,
                        () -> config.hudPos, value -> config.hudPos = value));
                items.add(new WSegment("Цвет меню", THEME_NAMES,
                        () -> config.theme, value -> config.theme = value));
                items.add(new WToggle("Режим отладки", "Подробный лог в latest.log и CPS на экране",
                        () -> config.debug, value -> config.debug = value));
            }
        }
    }

    // ---- screen ----

    @Override
    protected void init() {
        ww = Math.min(WIN_W, width - 8);
        wh = Math.min(WIN_H, height - 8);
        if (win_x < 0) {
            win_x = (width - ww) / 2;
            win_y = (height - wh) / 2;
        }
        clamp_window();
        t_open = System.currentTimeMillis();
        t_last = System.nanoTime();
        build_items();
    }

    @Override
    public void render(DrawContext context, int mouse_x, int mouse_y, float delta) {
        long now = System.nanoTime();
        dt = Math.min(0.1F, (now - t_last) / 1.0E9F);
        t_last = now;
        float progress = Math.min(1.0F, (System.currentTimeMillis() - t_open) / 180.0F);
        fade = 1.0F - (1.0F - progress) * (1.0F - progress);
        clamp_window();
        lay_out();
        boolean enabled = TBConfig.get().enabled;

        rr(context, 0, 0, width, height, 0, 0x88000000);
        for (int i = 3; i >= 1; i--) {
            rr(context, win_x - i, win_y - i, ww + 2 * i, wh + 2 * i, 9 + i, 0x16000000);
        }
        rr(context, win_x, win_y, ww, wh, 9, C_BG);

        rr(context, win_x + 10, win_y + 7, 12, 12, 4, acc1());
        txc(context, "T", win_x + 16, win_y + 9, C_WHITE, true);
        String heading = "Триггербот";
        tx(context, heading, win_x + 28, win_y + 9, C_TXT, true);
        int pill_x = win_x + 28 + textRenderer.getWidth(heading) + 8;
        rr(context, pill_x, win_y + 6, 38, 14, 7, mix(C_CARD, enabled ? C_ON : C_BAD, 0.22F));
        txc(context, enabled ? "вкл" : "выкл", pill_x + 19, win_y + 9, enabled ? C_ON : C_BAD, false);

        boolean over_close = in(mouse_x, mouse_y, close_x(), win_y + 5, 50, 16);
        rr(context, close_x(), win_y + 5, 50, 16, 6, over_close ? mix(C_CARD_HI, C_BAD, 0.4F) : C_CARD);
        txc(context, "Закрыть", close_x() + 25, win_y + 9, C_TXT, false);

        hgrad(context, win_x + 10, win_y + TITLE_H - 2, ww - 20, 1, fd(acc1()), fd(acc2()));
        rr(context, win_x + 6, win_y + TITLE_H, SIDE_W - 6, wh - TITLE_H - 6, 7, C_SIDE);

        for (int i = 0; i < TABS.length; i++) {
            int y = tab_y(i);
            boolean selected = i == tab;
            if (selected) {
                rr(context, win_x + 8, y, SIDE_W - 10, 20, 5, mix(C_SIDE, acc1(), 0.3F));
                rr(context, win_x + 8, y + 4, 3, 12, 1, acc1());
            } else if (in(mouse_x, mouse_y, win_x + 8, y, SIDE_W - 10, 20)) {
                rr(context, win_x + 8, y, SIDE_W - 10, 20, 5, C_CARD);
            }
            tx(context, TABS[i], win_x + 15, y + 6, selected ? C_TXT : C_DIM, selected);
        }

        tx(context, "G: вкл/выкл", win_x + 12, win_y + wh - 36, C_DIM, false);
        tx(context, "RShift: меню", win_x + 12, win_y + wh - 24, C_DIM, false);

        for (WItem item : items) item.draw(context, mouse_x, mouse_y);
    }

    @Override
    public boolean mouseClicked(double mouse_x, double mouse_y, int button) {
        if (button != 0) return super.mouseClicked(mouse_x, mouse_y, button);
        int mx = (int) Math.floor(mouse_x);
        int my = (int) Math.floor(mouse_y);

        if (in(mx, my, close_x(), win_y + 5, 50, 16)) {
            close();
            return true;
        }
        for (int i = 0; i < TABS.length; i++) {
            if (in(mx, my, win_x + 8, tab_y(i), SIDE_W - 10, 20)) {
                if (tab != i) {
                    tab = i;
                    build_items();
                }
                return true;
            }
        }
        lay_out();
        for (WItem item : items) {
            if (item.hit(mx, my)) {
                item.click(mx, my);
                TBConfig.save();
                return true;
            }
        }
        if (in(mx, my, win_x, win_y, ww, TITLE_H)) {
            moving = true;
            move_dx = mx - win_x;
            move_dy = my - win_y;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouse_x, double mouse_y, int button, double delta_x, double delta_y) {
        if (moving) {
            win_x = (int) mouse_x - move_dx;
            win_y = (int) mouse_y - move_dy;
            clamp_window();
            return true;
        }
        return super.mouseDragged(mouse_x, mouse_y, button, delta_x, delta_y);
    }

    @Override
    public boolean mouseReleased(double mouse_x, double mouse_y, int button) {
        moving = false;
        return super.mouseReleased(mouse_x, mouse_y, button);
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public void removed() {
        TBConfig.save();
    }

    public static void draw_hud(DrawContext context) {
        TBConfig config = TBConfig.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!config.hud || mc.player == null || mc.currentScreen instanceof TBScreen) return;

        TextRenderer font = mc.textRenderer;
        String title = config.enabled ? "Триггербот включён" : "Триггербот выключен";
        String line = config.enabled ? "Режим: " + TriggerBot.state : "G: включить";
        int w = Math.max(font.getWidth(title), font.getWidth(line)) + 22;
        int h = 28;
        int x = (config.hudPos & 1) == 0 ? 6 : mc.getWindow().getScaledWidth() - w - 6;
        int y = (config.hudPos & 2) == 0 ? 6 : mc.getWindow().getScaledHeight() - h - 6;

        rrect(context, x, y, w, h, 6, -1072623335);
        rrect(context, x + 5, y + 5, 3, h - 10, 1, config.enabled ? C_ON : C_BAD);
        context.drawText(font, title, x + 13, y + 5, C_TXT, true);
        context.drawText(font, line, x + 13, y + 16, C_DIM, false);
    }

    // ---- widgets ----

    private abstract class WItem {
        int x;
        int y;
        int w;

        abstract int height();

        abstract void draw(DrawContext context, int mouse_x, int mouse_y);

        void click(int mouse_x, int mouse_y) {}

        boolean hit(int mouse_x, int mouse_y) {
            return in(mouse_x, mouse_y, x, y, w, height());
        }
    }

    private final class WSmartCrits extends WItem {
        @Override
        int height() {
            return 46;
        }

        @Override
        void draw(DrawContext context, int mouse_x, int mouse_y) {
            boolean on = TBConfig.get().enabled;
            boolean over = hit(mouse_x, mouse_y);
            int back = on ? mix(C_CARD, acc1(), over ? 0.85F : 0.7F) : (over ? C_CARD_HI : C_CARD);
            rr(context, x, y, w, height(), 8, back);
            txc(context, "Умные быстрые криты", x + w / 2, y + 12, C_TXT, true);
            txc(context, on ? "ВКЛЮЧЕНЫ" : "Нажми, чтобы включить", x + w / 2, y + 28, on ? C_WHITE : C_DIM, false);
        }

        @Override
        void click(int mouse_x, int mouse_y) {
            TBConfig config = TBConfig.get();
            config.enabled = !config.enabled;
        }
    }

    private final class WNote extends WItem {
        private final String text;

        WNote(String text) {
            this.text = text;
        }

        @Override
        int height() {
            return wrap(text, w - 4).size() * 10 + 2;
        }

        @Override
        void draw(DrawContext context, int mouse_x, int mouse_y) {
            int line_y = y + 1;
            for (String line : wrap(text, w - 4)) {
                tx(context, line, x + 2, line_y, C_DIM, false);
                line_y += 10;
            }
        }
    }

    private final class WToggle extends WItem {
        private final String label;
        private final String hint;
        private final BooleanSupplier get;
        private final Consumer<Boolean> set;
        private float anim = -1.0F;

        WToggle(String label, String hint, BooleanSupplier get, Consumer<Boolean> set) {
            this.label = label;
            this.hint = hint;
            this.get = get;
            this.set = set;
        }

        @Override
        int height() {
            return 28;
        }

        @Override
        void draw(DrawContext context, int mouse_x, int mouse_y) {
            float goal = get.getAsBoolean() ? 1.0F : 0.0F;
            if (anim < 0.0F) anim = goal;
            anim += (goal - anim) * Math.min(1.0F, dt * 16.0F);

            rr(context, x, y, w, 28, 6, hit(mouse_x, mouse_y) ? C_CARD_HI : C_CARD);
            tx(context, label, x + 9, y + 5, C_TXT, true);
            tx(context, hint, x + 9, y + 16, C_DIM, false);
            int knob_x = x + w - 36;
            rr(context, knob_x, y + 7, 28, 14, 7, mix(C_OFF, acc1(), anim));
            rr(context, knob_x + 2 + Math.round(anim * 14.0F), y + 9, 10, 10, 5, C_WHITE);
        }

        @Override
        void click(int mouse_x, int mouse_y) {
            set.accept(!get.getAsBoolean());
        }
    }

    private final class WSegment extends WItem {
        private final String label;
        private final String[] options;
        private final IntSupplier get;
        private final IntConsumer set;

        WSegment(String label, String[] options, IntSupplier get, IntConsumer set) {
            this.label = label;
            this.options = options;
            this.get = get;
            this.set = set;
        }

        @Override
        int height() {
            return 34;
        }

        @Override
        void draw(DrawContext context, int mouse_x, int mouse_y) {
            tx(context, label, x + 2, y + 1, C_DIM, false);
            int top = y + 13;
            rr(context, x, top, w, 20, 6, C_CARD);
            int current = get.getAsInt();
            for (int i = 0; i < options.length; i++) {
                int left = x + i * w / options.length;
                int right = x + (i + 1) * w / options.length;
                if (i == current) {
                    rr(context, left + 2, top + 2, right - left - 4, 16, 5, acc1());
                } else if (in(mouse_x, mouse_y, left, top, right - left, 20)) {
                    rr(context, left + 2, top + 2, right - left - 4, 16, 5, C_CARD_HI);
                }
                txc(context, options[i], (left + right) / 2, top + 6, i == current ? C_WHITE : C_DIM, i == current);
            }
        }

        @Override
        void click(int mouse_x, int mouse_y) {
            if (mouse_y < y + 13 || mouse_y >= y + 33) return;
            set.accept(Math.max(0, Math.min(options.length - 1, (mouse_x - x) * options.length / w)));
        }
    }
          }
