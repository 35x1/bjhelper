package com.bjhelper;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.CRC32;

public class BJHelper implements ClientModInitializer {

    // map hash -> "A","2".."10","J","Q","K" or "X" (ignored: suits / decoration)
    static final Map<String, String> CARDS = new LinkedHashMap<>();

    // ---- settings (all editable in the GUI, saved to config/bjhelper.json)
    static boolean enabled = true;
    static boolean split = false;      // separate YOU / HOST (needs table set with B)
    static boolean useHand = true;     // count maps you hold
    static boolean verdict = false;    // show WIN/LOSE/BUST (only when split is on)
    static int pos = 1;                // 0-2 top L/C/R, 3-5 bottom L/C/R
    static float scale = 2f;
    static int radius = 8;
    static int colorIdx = 0;
    static final int[] COLORS = {0xFFFFFFFF, 0xFF55FF55, 0xFFFFFF55, 0xFF55FFFF, 0xFFFF5555, 0xFFFFAA00};
    static final String[] COLOR_NAMES = {"White", "Green", "Yellow", "Cyan", "Red", "Orange"};
    static final String[] POS_NAMES = {"Top Left", "Top Center", "Top Right", "Bottom Left", "Bottom Center", "Bottom Right"};

    static Vec3d center;               // table centre (set with B)
    static double rx, rz;              // "right" as seen from the viewer
    static KeyBinding setTableKey, openGuiKey;
    static final KeyBinding.Category CATEGORY = KeyBinding.Category.create(Identifier.of("bjhelper", "main"));
    static Summary summary = new Summary();
    static int tick;

    static final Path CFG = FabricLoader.getInstance().getConfigDir().resolve("bjhelper.json");
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @Override
    public void onInitializeClient() {
        load();

        setTableKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.bjhelper.set_table", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY));
        openGuiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.bjhelper.open_gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (setTableKey.wasPressed()) setTable(mc);
            while (openGuiKey.wasPressed()) if (mc.currentScreen == null) mc.setScreen(new BJScreen());
            if (++tick % 4 == 0) summary = compute(mc);
        });

        HudElementRegistry.addLast(Identifier.of("bjhelper", "counter"), (ctx, tc) -> render(ctx));

        // optional quick commands (the GUI does the same thing)
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> {
            var root = ClientCommandManager.literal("bj");
            root.then(ClientCommandManager.literal("learn")
                    .then(ClientCommandManager.argument("value", StringArgumentType.word()).executes(c -> {
                        String v = norm(StringArgumentType.getString(c, "value"));
                        String h = targetHash();
                        if (v == null || h == null) { msg("Look at a card map first. Values: A 2-10 J Q K X"); return 0; }
                        CARDS.put(h, v); save();
                        msg("Learned = " + v); return 1;
                    })));
            dispatcher.register(root);
        });
    }

    // ------------------------------------------------------------- helpers
    static void msg(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.literal("[BJ] " + s), false);
    }

    static String norm(String s) {
        s = s.toUpperCase(Locale.ROOT);
        if (s.equals("1")) s = "A";
        if (s.equals("IGNORE")) s = "X";
        return s.matches("A|2|3|4|5|6|7|8|9|10|J|Q|K|X") ? s : null;
    }

    static String hash(ItemStack st, World w) {
        if (st == null || !st.isOf(Items.FILLED_MAP) || w == null) return null;
        MapState ms = FilledMapItem.getMapState(st, w);
        if (ms == null) return null;
        CRC32 crc = new CRC32();
        crc.update(ms.colors);
        return Long.toHexString(crc.getValue());
    }

    /** hash of the map you're looking at (item frame) or holding */
    static String targetHash() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return null;
        Entity e = mc.targetedEntity;
        if (e instanceof ItemFrameEntity f) {
            String h = hash(f.getHeldItemStack(), mc.world);
            if (h != null) return h;
        }
        return hash(mc.player.getMainHandStack(), mc.world);
    }

    static void setTable(MinecraftClient mc) {
        if (mc.player == null) return;
        HitResult hr = mc.crosshairTarget;
        Vec3d c = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        if (hr instanceof BlockHitResult b && hr.getType() == HitResult.Type.BLOCK) c = Vec3d.ofCenter(b.getBlockPos());
        else if (hr instanceof EntityHitResult er) c = new Vec3d(er.getEntity().getX(), er.getEntity().getY(), er.getEntity().getZ());
        center = c;
        double yaw = Math.toRadians(mc.player.getYaw());
        rx = -Math.cos(yaw);
        rz = -Math.sin(yaw);
        save();
        msg("Table set (left = YOU, right = HOST).");
    }

    // ------------------------------------------------------------- scanning
    static class Summary {
        List<String> you = new ArrayList<>(), host = new ArrayList<>();
        int unknown;
    }

    static void add(Summary s, boolean hostSide, ItemStack st, World w, boolean countUnknown) {
        String h = hash(st, w);
        if (h == null) return;
        String v = CARDS.get(h);
        if (v == null) { if (countUnknown) s.unknown++; return; }
        if (v.equals("X")) return;
        (hostSide ? s.host : s.you).add(v);
    }

    static Summary compute(MinecraftClient mc) {
        Summary s = new Summary();
        if (!enabled || mc.world == null || mc.player == null) return s;
        boolean useSplit = split && center != null;
        Vec3d origin = center != null ? center : new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Box box = new Box(origin, origin).expand(radius);
        for (ItemFrameEntity f : mc.world.getEntitiesByClass(ItemFrameEntity.class, box, e -> true)) {
            ItemStack st = f.getHeldItemStack();
            if (!st.isOf(Items.FILLED_MAP)) continue;
            if (useSplit) {
                Vec3d d = new Vec3d(f.getX() - center.x, f.getY() - center.y, f.getZ() - center.z);
                double side = d.x * rx + d.z * rz;
                if (Math.abs(side) < 0.6) continue; // middle column (lever / picture)
                add(s, side > 0, st, mc.world, true);
            } else {
                add(s, false, st, mc.world, true);
            }
        }
        if (useHand) {
            add(s, false, mc.player.getMainHandStack(), mc.world, false);
            add(s, false, mc.player.getOffHandStack(), mc.world, false);
        }
        return s;
    }

    static int total(List<String> cards) {
        int t = 0, aces = 0;
        for (String v : cards) {
            switch (v) {
                case "A" -> { aces++; t += 1; }
                case "J", "Q", "K" -> t += 10;
                default -> t += Integer.parseInt(v);
            }
        }
        if (aces > 0 && t + 10 <= 21) t += 10;
        return t;
    }

    // ------------------------------------------------------------------ HUD
    record Line(String text, int color) {}

    static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!enabled || mc.player == null || mc.options.hudHidden) return;
        Summary s = summary;
        int col = COLORS[colorIdx];
        List<Line> lines = new ArrayList<>();

        if (split && center != null) {
            int p = total(s.you), h = total(s.host);
            lines.add(new Line("YOU  " + p + "  [" + String.join(" ", s.you) + "]", col));
            lines.add(new Line("HOST " + h + "  [" + String.join(" ", s.host) + "]", 0xFFFFD27F));
            if (verdict && !s.you.isEmpty()) {
                String v; int c;
                if (p > 21) { v = "BUST"; c = 0xFFFF5555; }
                else if (h > 21) { v = "WIN (host bust)"; c = 0xFF55FF55; }
                else if (p > h) { v = "WIN"; c = 0xFF55FF55; }
                else if (p == h) { v = "LOSE (tie)"; c = 0xFFFF5555; }
                else { v = "LOSE"; c = 0xFFFF5555; }
                lines.add(new Line(v, c));
            }
        } else {
            if (split) lines.add(new Line("Look at the lever + press B to set the table", 0xFFFFFF55));
            lines.add(new Line("COUNT " + total(s.you) + "  [" + String.join(" ", s.you) + "]", col));
        }
        if (s.unknown > 0) lines.add(new Line(s.unknown + " unknown map(s) - press F7 to teach", 0xFFFFAA00));

        var tr = mc.textRenderer;
        int lw = 0;
        for (Line l : lines) lw = Math.max(lw, tr.getWidth(l.text()));
        int boxW = (int) (lw * scale), boxH = (int) (lines.size() * 10 * scale);
        int sw = mc.getWindow().getScaledWidth(), sh = mc.getWindow().getScaledHeight();
        int px = switch (pos % 3) { case 0 -> 6; case 1 -> (sw - boxW) / 2; default -> sw - boxW - 6; };
        int py = pos < 3 ? 6 : sh - boxH - 45;

        var m = ctx.getMatrices();
        m.pushMatrix();
        m.translate((float) px, (float) py);
        m.scale(scale, scale);
        for (int i = 0; i < lines.size(); i++)
            ctx.drawTextWithShadow(tr, lines.get(i).text(), 0, i * 10, lines.get(i).color());
        m.popMatrix();
    }

    // --------------------------------------------------------------- config
    static void load() {
        try {
            if (!Files.exists(CFG)) return;
            JsonObject o = JsonParser.parseString(Files.readString(CFG)).getAsJsonObject();
            if (o.has("cards")) o.getAsJsonObject("cards").entrySet()
                    .forEach(e -> CARDS.put(e.getKey(), e.getValue().getAsString()));
            if (o.has("enabled")) enabled = o.get("enabled").getAsBoolean();
            if (o.has("split")) split = o.get("split").getAsBoolean();
            if (o.has("hand")) useHand = o.get("hand").getAsBoolean();
            if (o.has("verdict")) verdict = o.get("verdict").getAsBoolean();
            if (o.has("pos")) pos = o.get("pos").getAsInt();
            if (o.has("scale")) scale = o.get("scale").getAsFloat();
            if (o.has("radius")) radius = o.get("radius").getAsInt();
            if (o.has("color")) colorIdx = o.get("color").getAsInt();
            if (o.has("table")) {
                JsonArray a = o.getAsJsonArray("table");
                center = new Vec3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
                rx = a.get(3).getAsDouble(); rz = a.get(4).getAsDouble();
            }
        } catch (Exception ignored) {}
    }

    static void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject c = new JsonObject();
            CARDS.forEach(c::addProperty);
            o.add("cards", c);
            o.addProperty("enabled", enabled);
            o.addProperty("split", split);
            o.addProperty("hand", useHand);
            o.addProperty("verdict", verdict);
            o.addProperty("pos", pos);
            o.addProperty("scale", scale);
            o.addProperty("radius", radius);
            o.addProperty("color", colorIdx);
            if (center != null) {
                JsonArray a = new JsonArray();
                a.add(center.x); a.add(center.y); a.add(center.z); a.add(rx); a.add(rz);
                o.add("table", a);
            }
            Files.writeString(CFG, GSON.toJson(o));
        } catch (Exception ignored) {}
    }
}
