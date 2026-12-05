package com.darkclient;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.FurnaceBlockEntity;
import net.minecraft.block.entity.HopperBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.block.entity.TrappedChestBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexRendering;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import org.lwjgl.glfw.GLFW;

public class DarkClient implements ClientModInitializer {
    public static final String NAME = "DarkClient";
    private static KeyBinding guiKey;
    private static boolean openGui;

    @Override
    public void onInitializeClient() {
        Modules.init();
        guiKey = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.darkclient.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.darkclient"));

        // Phone: type /dc in chat to open the menu
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("dc").executes(ctx -> { openGui = true; return 1; })));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            boolean pressed = false;
            while (guiKey.wasPressed()) pressed = true;
            if ((pressed || openGui) && mc.currentScreen == null) mc.setScreen(new ClickGui());
            if (openGui && mc.currentScreen != null) openGui = false;
            if (mc.player != null && mc.world != null) Modules.tick();
        });
        WorldRenderEvents.LAST.register(Render::onWorldRender);
        HudRenderCallback.EVENT.register(Hud::render);
    }

    // ===================== MODULES =====================
    public static abstract class Module {
        protected static final MinecraftClient mc = MinecraftClient.getInstance();
        public final String name, description;
        public boolean enabled;
        protected Module(String name, String description) { this.name = name; this.description = description; }
        public void toggle() { enabled = !enabled; if (enabled) onEnable(); else onDisable(); }
        public void onEnable() {}
        public void onDisable() {}
        public void onTick() {}
    }

    public static class Modules {
        public static final List<Module> list = new ArrayList<>();
        public static void init() {
            list.add(new StorageEsp());
            list.add(new Xray());
            list.add(new PlayerEsp());
            list.add(new Tracers());
            list.add(new Fullbright());
        }
        public static void tick() { for (Module m : list) if (m.enabled) m.onTick(); }
        @SuppressWarnings("unchecked")
        public static <T extends Module> T get(Class<T> c) {
            for (Module m : list) if (c.isInstance(m)) return (T) m;
            return null;
        }
    }

    public static class StorageEsp extends Module {
        public StorageEsp() { super("Storage ESP", "Chests, barrels, shulkers through walls"); }
    }

    public static class PlayerEsp extends Module {
        public PlayerEsp() { super("Player ESP", "Boxes around players through walls"); }
    }

    public static class Tracers extends Module {
        public Tracers() { super("Tracers", "Lines pointing to players"); }
    }

    public static class Fullbright extends Module {
        public Fullbright() { super("Fullbright", "See in the dark"); }
        @Override public void onTick() {
            if (mc.player == null) return;
            mc.player.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 500, 0, false, false, false));
        }
        @Override public void onDisable() {
            if (mc.player != null) mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
        }
    }

    public static class Xray extends Module {
        public final Set<Block> blocks = Set.of(
            Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE,
            Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE,
            Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
            Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
            Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE,
            Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
            Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS,
            Blocks.LAVA, Blocks.CHEST, Blocks.SPAWNER);
        public Xray() { super("Xray", "Show only ores"); }
        @Override public void onEnable()  { if (mc.worldRenderer != null) mc.worldRenderer.reload(); }
        @Override public void onDisable() { if (mc.worldRenderer != null) mc.worldRenderer.reload(); }
    }

    // ===================== RENDER (through walls) =====================
    public static class Render {
        private static final RenderPipeline PIPE = RenderPipeline.builder(RenderPipelines.RENDERTYPE_LINES_SNIPPET)
            .withLocation("darkclient/lines")
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .build();

        private static final RenderLayer LAYER = RenderLayer.of("darkclient_lines", 1536, false, false, PIPE,
            RenderLayer.MultiPhaseParameters.builder()
                .lineWidth(new RenderPhase.LineWidth(OptionalDouble.of(2.0)))
                .build(false));

        public static void onWorldRender(WorldRenderContext ctx) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.world == null || mc.player == null) return;

            StorageEsp storage = Modules.get(StorageEsp.class);
            PlayerEsp esp = Modules.get(PlayerEsp.class);
            Tracers tracers = Modules.get(Tracers.class);
            if (!storage.enabled && !esp.enabled && !tracers.enabled) return;

            MatrixStack m = ctx.matrixStack();
            VertexConsumerProvider vcp = ctx.consumers();
            if (m == null || vcp == null) return;

            Vec3d cam = ctx.camera().getPos();
            m.push();
            m.translate(-cam.x, -cam.y, -cam.z);
            VertexConsumer vc = vcp.getBuffer(LAYER);

            if (storage.enabled) {
                int r = mc.options.getViewDistance().getValue();
                int cx = mc.player.getChunkPos().x, cz = mc.player.getChunkPos().z;
                for (int x = cx - r; x <= cx + r; x++) {
                    for (int z = cz - r; z <= cz + r; z++) {
                        var c = mc.world.getChunkManager().getChunk(x, z, ChunkStatus.FULL, false);
                        if (!(c instanceof WorldChunk wc)) continue;
                        for (BlockEntity be : wc.getBlockEntities().values()) {
                            float[] col = storageColor(be);
                            if (col == null) continue;
                            VertexRendering.drawBox(m, vc, new Box(be.getPos()), col[0], col[1], col[2], 1f);
                        }
                    }
                }
            }

            for (Entity e : mc.world.getEntities()) {
                if (!(e instanceof PlayerEntity p) || p == mc.player) continue;
                if (esp.enabled) VertexRendering.drawBox(m, vc, p.getBoundingBox(), 1f, 0.1f, 0.15f, 1f);
                if (tracers.enabled) {
                    Vec3d s = cam.add(mc.player.getRotationVec(1f));
                    Vec3d t = p.getPos().add(0, p.getHeight() / 2, 0);
                    Vec3d d = t.subtract(s).normalize();
                    MatrixStack.Entry en = m.peek();
                    vc.vertex(en, (float) s.x, (float) s.y, (float) s.z).color(255, 30, 40, 255).normal(en, (float) d.x, (float) d.y, (float) d.z);
                    vc.vertex(en, (float) t.x, (float) t.y, (float) t.z).color(255, 30, 40, 255).normal(en, (float) d.x, (float) d.y, (float) d.z);
                }
            }
            m.pop();

            if (vcp instanceof VertexConsumerProvider.Immediate imm) imm.draw(LAYER);
        }

        private static float[] storageColor(BlockEntity be) {
            if (be instanceof TrappedChestBlockEntity) return new float[]{1f, 0.15f, 0.15f};
            if (be instanceof ChestBlockEntity)        return new float[]{1f, 0.6f, 0.1f};
            if (be instanceof EnderChestBlockEntity)   return new float[]{0.7f, 0.2f, 1f};
            if (be instanceof BarrelBlockEntity)       return new float[]{0.7f, 0.45f, 0.2f};
            if (be instanceof ShulkerBoxBlockEntity)   return new float[]{1f, 0.4f, 0.8f};
            if (be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof FurnaceBlockEntity)
                return new float[]{0.6f, 0.6f, 0.6f};
            return null;
        }
    }

    // ===================== STYLE (skeleton) =====================
    public static class Theme {
        public static final int BG     = 0xF0070708;
        public static final int HEADER = 0xFF141313;
        public static final int ROW    = 0xFF0F0F10;
        public static final int ROW_ON = 0xFF221E1E;
        public static final int BONE   = 0xFFD9D4C3;
        public static final int ACCENT = 0xFFD01828;
        public static final int TEXT   = 0xFFE6E1D0;
        public static final int MUTED  = 0xFF6F6C63;
    }

    public static class Skull {
        private static final String[] PIXELS = {
            "..XXXX..", ".XXXXXX.", "XXXXXXXX", "XooXXooX",
            "XooXXooX", "XXXXXXXX", ".X.XX.X.", "..XXXX.."
        };
        public static void draw(DrawContext g, int x, int y, int s) {
            for (int r = 0; r < PIXELS.length; r++) {
                for (int c = 0; c < PIXELS[r].length(); c++) {
                    char ch = PIXELS[r].charAt(c);
                    if (ch == '.') continue;
                    g.fill(x + c * s, y + r * s, x + (c + 1) * s, y + (r + 1) * s, ch == 'o' ? Theme.ACCENT : Theme.BONE);
                }
            }
        }
    }

    // ===================== HUD =====================
    public static class Hud {
        public static void render(DrawContext g, RenderTickCounter tick) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc.player == null || mc.options.hudHidden) return;
            var tr = mc.textRenderer;

            String title = NAME + "  " + mc.getCurrentFps() + " fps";
            int tw = tr.getWidth(title);
            g.fill(4, 4, 4 + 26 + tw + 8, 24, 0xCC070708);
            g.fill(4, 23, 4 + 26 + tw + 8, 24, Theme.BONE);
            Skull.draw(g, 8, 8, 2);
            g.drawTextWithShadow(tr, title, 30, 11, Theme.TEXT);

            int y = 4;
            int sw = mc.getWindow().getScaledWidth();
            for (Module m : Modules.list) {
                if (!m.enabled) continue;
                int w = tr.getWidth(m.name);
                g.fill(sw - w - 12, y, sw - 2, y + 12, 0xCC070708);
                g.fill(sw - 4, y, sw - 2, y + 12, Theme.BONE);
                g.drawTextWithShadow(tr, m.name, sw - w - 8, y + 2, Theme.TEXT);
                y += 13;
            }
        }
    }

    // ===================== MENU =====================
    public static class ClickGui extends Screen {
        private static final int W = 190, ROW_H = 26, HEAD_H = 34;
        private int x = 30, y = 30;
        private boolean dragging;
        private double dx, dy;

        public ClickGui() { super(Text.literal(NAME)); }

        @Override
        public void render(DrawContext g, int mx, int my, float delta) {
            g.fill(0, 0, width, height, 0xAA000000);
            int h = HEAD_H + ROW_H * Modules.list.size() + 6;

            g.fill(x - 1, y - 1, x + W + 1, y + h + 1, Theme.BONE);
            g.fill(x, y, x + W, y + h, Theme.BG);
            g.fill(x, y, x + W, y + HEAD_H, Theme.HEADER);
            g.fill(x, y + HEAD_H, x + W, y + HEAD_H + 1, Theme.BONE);

            Skull.draw(g, x + 9, y + 9, 2);
            g.drawTextWithShadow(textRenderer, NAME.toUpperCase(), x + 34, y + 9, Theme.BONE);
            g.drawTextWithShadow(textRenderer, "bones & shadows", x + 34, y + 20, Theme.MUTED);

            int ry = y + HEAD_H + 4;
            String hover = null;
            for (Module m : Modules.list) {
                boolean over = mx >= x && mx <= x + W && my >= ry && my < ry + ROW_H;
                g.fill(x + 3, ry, x + W - 3, ry + ROW_H - 2, m.enabled ? Theme.ROW_ON : Theme.ROW);
                if (m.enabled) g.fill(x + 3, ry, x + 6, ry + ROW_H - 2, Theme.BONE);
                else if (over) g.fill(x + 3, ry, x + 5, ry + ROW_H - 2, Theme.ACCENT);
                g.drawTextWithShadow(textRenderer, m.name, x + 14, ry + 8, m.enabled ? Theme.TEXT : Theme.MUTED);
                g.drawTextWithShadow(textRenderer, m.enabled ? "ON" : "OFF", x + W - 30, ry + 8, m.enabled ? Theme.ACCENT : Theme.MUTED);
                if (over) hover = m.description;
                ry += ROW_H;
            }
            if (hover != null) {
                int tw = textRenderer.getWidth(hover);
                g.fill(mx + 6, my + 6, mx + tw + 16, my + 20, 0xF0070708);
                g.drawTextWithShadow(textRenderer, hover, mx + 11, my + 9, Theme.TEXT);
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (mx >= x && mx <= x + W && my >= y && my <= y + HEAD_H) {
                dragging = true; dx = mx - x; dy = my - y; return true;
            }
            int ry = y + HEAD_H + 4;
            for (Module m : Modules.list) {
                if (mx >= x && mx <= x + W && my >= ry && my < ry + ROW_H) { m.toggle(); return true; }
                ry += ROW_H;
            }
            return super.mouseClicked(mx, my, button);
        }

        @Override public boolean mouseDragged(double mx, double my, int b, double ddx, double ddy) {
            if (dragging) { x = (int) (mx - dx); y = (int) (my - dy); return true; }
            return super.mouseDragged(mx, my, b, ddx, ddy);
        }
        @Override public boolean mouseReleased(double mx, double my, int b) { dragging = false; return super.mouseReleased(mx, my, b); }
        @Override public boolean shouldPause() { return false; }
    }
          }
