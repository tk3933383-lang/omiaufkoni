package de.redclient;

import de.redclient.mixin.OverlayAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.util.Identifier;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.item.Items;

public class RedClient implements ClientModInitializer {
    public static Config config;
    public static KeyBinding zoom;
    private static KeyBinding menu;
    public static final Deque<Long> clicks = new ArrayDeque<>();

    private static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("redclient", "main"));

    private static KeyBinding key(String name, InputUtil.Type type, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.redclient." + name, type, code, CATEGORY));
    }

    @Override
    public void onInitializeClient() {
        config = Config.load();
        menu = key("menu", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_6);
        zoom = key("zoom", InputUtil.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_5);

        ClientLifecycleEvents.CLIENT_STARTED.register(c -> applyHitColor());

        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            while (menu.wasPressed()) c.setScreen(new MenuScreen());
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
            dispatcher.register(ClientCommandManager.literal("fpsboost").executes(ctx -> {
                config.noParticles = !config.noParticles;
                config.save();
                ctx.getSource().sendFeedback(Text.literal("FPS Boost: " + (config.noParticles ? "AN" : "AUS")));
                return 1;
            })));

        WorldFx.register();

        HudElementRegistry.addLast(Identifier.of("redclient", "hud"), (ctx, tick) -> drawHud(ctx));
    }

    private static final long START = System.currentTimeMillis();

    private static void drawHud(DrawContext ctx) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null || c.options.hudHidden || c.getDebugHud().shouldShowDebugHud()) return;
        long now = System.currentTimeMillis();
        while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000) clicks.pollFirst();
        int w = ctx.getScaledWindowWidth(), h = ctx.getScaledWindowHeight();

        List<String[]> lines = new ArrayList<>();
        if (config.on("fps")) lines.add(new String[]{"fps", "FPS: " + c.getCurrentFps()});
        if (config.on("ping") && c.getNetworkHandler() != null) {
            var entry = c.getNetworkHandler().getPlayerListEntry(c.player.getUuid());
            if (entry != null) lines.add(new String[]{"ping", "Ping: " + entry.getLatency() + " ms"});
        }
        if (config.on("cps")) lines.add(new String[]{"cps", "CPS: " + clicks.size()});
        if (config.on("coords")) lines.add(new String[]{"coords", "XYZ: " + c.player.getBlockPos().toShortString()});
        if (config.on("clock")) {
            long min = (now - START) / 60000;
            lines.add(new String[]{"clock", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) + " | " + min + " min"});
        }
        if (config.on("ram")) {
            Runtime r = Runtime.getRuntime();
            lines.add(new String[]{"ram", "RAM: " + (r.totalMemory() - r.freeMemory()) / 1048576 + " / " + r.maxMemory() / 1048576 + " MB"});
        }
        if (config.on("totems")) lines.add(new String[]{"totems", "Totems: " + c.player.getInventory().count(Items.TOTEM_OF_UNDYING)});
        if (config.on("potions")) for (var e : c.player.getStatusEffects()) {
            String time = e.isInfinite() ? "∞" : String.format("%d:%02d", e.getDuration() / 1200, e.getDuration() / 20 % 60);
            lines.add(new String[]{"potions", e.getEffectType().value().getName().getString() + " " + (e.getAmplifier() + 1) + " - " + time});
        }
        int y = 5;
        for (String[] line : lines) {
            box(ctx, c, line[1], 6 + dx(line[0]), y + dy(line[0]), WorldFx.argb(line[0]));
            y += 13;
        }

        if (config.on("armor")) {
            int ay = h - 90 + dy("armor"), ax = w - 22 + dx("armor");
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                var stack = c.player.getEquippedStack(slot);
                if (stack.isEmpty()) continue;
                ctx.drawItem(stack, ax, ay);
                if (stack.isDamageable())
                    box(ctx, c, "" + (stack.getMaxDamage() - stack.getDamage()), ax - 28, ay + 4, WorldFx.argb("armor"));
                ay += 18;
            }
        }
        if (config.on("keys")) {
            var o = c.options;
            int x = w - 62 + dx("keys"), ky = 5 + dy("keys");
            cap(ctx, c, "W", x + 20, ky, 18, o.forwardKey.isPressed());
            cap(ctx, c, "A", x, ky + 20, 18, o.leftKey.isPressed());
            cap(ctx, c, "S", x + 20, ky + 20, 18, o.backKey.isPressed());
            cap(ctx, c, "D", x + 40, ky + 20, 18, o.rightKey.isPressed());
            cap(ctx, c, "LMB", x, ky + 40, 28, o.attackKey.isPressed());
            cap(ctx, c, "RMB", x + 30, ky + 40, 28, o.useKey.isPressed());
        }
        if (config.on("crosshair") && c.options.getPerspective().isFirstPerson()) {
            int n = config.get("crosshair.size", 4), color = WorldFx.argb("crosshair");
            ctx.fill(w / 2 - n - 1, h / 2, w / 2 + n, h / 2 + 1, color);
            ctx.fill(w / 2 - 1, h / 2 - n, w / 2, h / 2 + n + 1, color);
        }
    }

    private static int dx(String id) { return config.get(id + ".x", 0); }
    private static int dy(String id) { return config.get(id + ".y", 0); }

    private static void box(DrawContext ctx, MinecraftClient c, String text, int x, int y, int color) {
        ctx.fill(x - 2, y - 2, x + 2 + c.textRenderer.getWidth(text), y + 10, 0x90000000);
        ctx.drawTextWithShadow(c.textRenderer, text, x, y, color);
    }

    private static void cap(DrawContext ctx, MinecraftClient c, String text, int x, int y, int w, boolean down) {
        ctx.fill(x, y, x + w, y + 18, down ? WorldFx.argb("keys") : 0x90000000);
        ctx.drawCenteredTextWithShadow(c.textRenderer, text, x + w / 2, y + 5, 0xFFFFFFFF);
    }

    public static void applyHitColor() {
        var overlay = MinecraftClient.getInstance().gameRenderer.getOverlayTexture();
        NativeImageBackedTexture tex = ((OverlayAccessor) overlay).redclient$getTexture();
        NativeImage img = tex.getImage();
        if (img == null) return;
        // kleineres Alpha = kräftigeres Rot
        int color = 0xB2FF0000;
        if (config.on("hit")) {
            int[] alpha = {0x99, 0x66, 0x33};
            int a = alpha[Math.floorMod(config.get("hit.power", 2) - 1, 3)];
            color = a << 24 | (WorldFx.argb("hit") & 0xFFFFFF);
        }
        for (int y = 0; y < 8; y++)
            for (int x = 0; x < 16; x++) img.setColorArgb(x, y, color);
        tex.upload();
    }
}
