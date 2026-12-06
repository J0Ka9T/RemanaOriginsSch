package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.network.PacketDistributor;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;

/**
 * Lek Lai form switching. Tap the shift key: next form. Hold it: a radial wheel opens (Fist top, Sword right,
 * Scythe bottom, Staff left); flick the mouse toward a form or scroll, release to reshape. The camera is held
 * still while the wheel is open.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class FormWheel {
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "textures/gui/kla_hud.png");
    private static final String[] NAMES = {"fist", "sword", "scythe", "staff"};
    private static final int HOLD_TICKS = 4, RADIUS = 34;
    private static boolean down, open;
    private static int held, selection;
    private static float ax, ay, startYaw, startPitch;

    private FormWheel() {}

    private static int currentForm(LocalPlayer p) {
        ItemStack s = p.getMainHandItem();
        return s.getItem() instanceof LekLaiWeapon ? LekLaiWeapon.form(s) : 0;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        while (ClientKeys.SHIFT.consumeClick()) { } // we read isDown(); don't let clicks pile up
        if (p == null || mc.screen != null || !IronFlowPower.has(p)) {
            down = open = false;
            return;
        }
        boolean pressed = ClientKeys.SHIFT.isDown();
        if (pressed && !down) {
            down = true;
            held = 0;
            open = false;
        } else if (pressed) {
            if (++held >= HOLD_TICKS && !open) {
                open = true;
                startYaw = p.getYRot();
                startPitch = p.getXRot();
                ax = ay = 0;
                selection = currentForm(p);
            }
        } else if (down) {
            down = false;
            PacketDistributor.sendToServer(new FxNet.Shift(open ? selection : -1));
            open = false;
        }
    }

    /** While open, mouse movement steers the selection instead of the camera. */
    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre e) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!open || p == null) return;
        ax += p.getYRot() - startYaw;
        ay += p.getXRot() - startPitch;
        p.setYRot(startYaw);
        p.setXRot(startPitch);
        p.yRotO = startYaw;
        p.xRotO = startPitch;
        float len = Mth.sqrt(ax * ax + ay * ay);
        if (len > 30f) { // keep it responsive: only the latest flick direction matters
            ax *= 30f / len;
            ay *= 30f / len;
        }
        if (len > 6f) {
            double angle = Math.atan2(ax, -ay); // 0 = up, +90 = right
            selection = Math.floorMod((int) Math.round(angle / (Math.PI / 2)), 4);
        }
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent e) {
        if (!open) return;
        selection = Math.floorMod(selection + (e.getScrollDeltaY() > 0 ? -1 : 1), 4);
        ax = ay = 0;
        e.setCanceled(true);
    }

    @SubscribeEvent
    public static void layers(RegisterGuiLayersEvent e) {
        e.registerAbove(VanillaGuiLayers.CROSSHAIR, ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "form_wheel"), FormWheel::render);
    }

    private static void render(GuiGraphics g, DeltaTracker dt) {
        if (!open) return;
        Minecraft mc = Minecraft.getInstance();
        int cx = g.guiWidth() / 2, cy = g.guiHeight() / 2;
        for (int i = 0; i < 4; i++) {
            double a = i * Math.PI / 2;
            int x = cx + (int) Math.round(Math.sin(a) * RADIUS) - 11;
            int y = cy - (int) Math.round(Math.cos(a) * RADIUS) - 11;
            boolean sel = i == selection;
            g.pose().pushPose();
            if (sel) { // selected slot pops forward a little
                g.pose().translate(x + 11, y + 11, 0);
                g.pose().scale(1.25f, 1.25f, 1f);
                g.pose().translate(-(x + 11), -(y + 11), 0);
            }
            g.blit(SHEET, x, y, sel ? 44 : 0, 0, 22, 22, 128, 64);
            g.renderItem(Forms.stack(i + 1), x + 3, y + 3);
            g.pose().popPose();
        }
        Component name = Component.translatable("item.remanaoriginssch.lek_lai.form." + NAMES[selection]);
        g.drawCenteredString(mc.font, name, cx, cy + RADIUS + 16, 0xFFE0283C);
    }
}
