package com.bjhelper;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

public class BJScreen extends Screen {

    private static final String[] VALUES = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "X"};
    private final String target; // map you were looking at when you opened the GUI

    public BJScreen() {
        super(Text.literal("BJ Helper"));
        this.target = BJHelper.targetHash();
    }

    private ButtonWidget btn(int x, int y, int w, String label, Runnable action) {
        return ButtonWidget.builder(Text.literal(label), b -> {
            action.run();
            BJHelper.save();
            clearAndInit(); // rebuild so labels update
        }).dimensions(x, y, w, 20).build();
    }

    private static String onOff(boolean b) { return b ? "ON" : "OFF"; }

    @Override
    protected void init() {
        int L = width / 2 - 155, R = width / 2 + 5, W = 150, y = 28, step = 24;

        addDrawableChild(btn(L, y, W, "Counter: " + onOff(BJHelper.enabled), () -> BJHelper.enabled = !BJHelper.enabled));
        addDrawableChild(btn(R, y, W, "Split YOU/HOST: " + onOff(BJHelper.split), () -> BJHelper.split = !BJHelper.split));
        y += step;
        addDrawableChild(btn(L, y, W, "Count held maps: " + onOff(BJHelper.useHand), () -> BJHelper.useHand = !BJHelper.useHand));
        addDrawableChild(btn(R, y, W, "Win/Lose text: " + onOff(BJHelper.verdict), () -> BJHelper.verdict = !BJHelper.verdict));
        y += step;
        addDrawableChild(btn(L, y, W, "Position: " + BJHelper.POS_NAMES[BJHelper.pos],
                () -> BJHelper.pos = (BJHelper.pos + 1) % BJHelper.POS_NAMES.length));
        addDrawableChild(btn(R, y, W, "Color: " + BJHelper.COLOR_NAMES[BJHelper.colorIdx],
                () -> BJHelper.colorIdx = (BJHelper.colorIdx + 1) % BJHelper.COLORS.length));
        y += step;
        // - / + pairs
        addDrawableChild(btn(L, y, 20, "-", () -> BJHelper.scale = Math.max(1f, BJHelper.scale - 0.5f)));
        addDrawableChild(ButtonWidget.builder(Text.literal("Size: " + BJHelper.scale), b -> {})
                .dimensions(L + 22, y, W - 44, 20).build());
        addDrawableChild(btn(L + W - 20, y, 20, "+", () -> BJHelper.scale = Math.min(5f, BJHelper.scale + 0.5f)));
        addDrawableChild(btn(R, y, 20, "-", () -> BJHelper.radius = Math.max(3, BJHelper.radius - 1)));
        addDrawableChild(ButtonWidget.builder(Text.literal("Range: " + BJHelper.radius), b -> {})
                .dimensions(R + 22, y, W - 44, 20).build());
        addDrawableChild(btn(R + W - 20, y, 20, "+", () -> BJHelper.radius = Math.min(24, BJHelper.radius + 1)));
        y += step;

        addDrawableChild(btn(L, y, 100, "Set table here", () -> BJHelper.setTable(client)));
        addDrawableChild(btn(L + 105, y, 100, "Forget this map", () -> { if (target != null) BJHelper.CARDS.remove(target); }));
        addDrawableChild(btn(L + 210, y, 100, "Reset all cards", BJHelper.CARDS::clear));
        y += step + 22;

        // card teaching grid: click the value that the targeted map is
        int gx = width / 2 - (7 * 44) / 2;
        for (int i = 0; i < VALUES.length; i++) {
            String v = VALUES[i];
            int bx = gx + (i % 7) * 44, by = y + (i / 7) * 24;
            addDrawableChild(btn(bx, by, 42, v.equals("X") ? "Skip" : v, () -> { if (target != null) BJHelper.CARDS.put(target, v); }));
        }
        y += 2 * 24 + 6;

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width / 2 - 50, y, 100, 20).build());
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        super.render(ctx, mx, my, delta); // also draws the background (don't draw it twice)
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("BJ Helper"), width / 2, 12, 0xFFFFFFFF);

        int ty = 28 + 24 * 5 + 5;
        String status;
        if (target == null) status = "Teach: look at a card map, then press F7";
        else {
            String known = BJHelper.CARDS.get(target);
            status = "Teach: that map is " + (known == null ? "NOT learned" : known.equals("X") ? "skipped" : "= " + known)
                    + "  -  click its value:";
        }
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(status), width / 2, ty, 0xFFFFFF55);
        ctx.drawCenteredTextWithShadow(textRenderer,
                Text.literal(BJHelper.CARDS.size() + " maps learned  |  Skip = suits / non-number maps"),
                width / 2, ty + 11, 0xFFAAAAAA);
    }

    @Override
    public boolean shouldPause() { return false; }
}
