package net.schwarz.remanaoriginssch.neoforge.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.world.entity.player.Player;
import net.schwarz.remanaoriginssch.neoforge.power.AnonPower;
import net.schwarz.remanaoriginssch.neoforge.power.GajaPower;
import net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower;
import net.schwarz.remanaoriginssch.neoforge.power.LakSonPower;
import net.schwarz.remanaoriginssch.neoforge.power.PhiangFanPower;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.InteractionHand;
import java.lang.reflect.Field;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import org.lwjgl.glfw.GLFW;

/**
 * Extra activation keys, listed under Origins' own controls category. Origins matches a power's
 * "key" string to these names and sends the toggle packet itself, so no networking lives here.
 */
@EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
public final class ClientKeys {
    private static final String CATEGORY = "category.origins";

    public static final KeyMapping SKILL1 = key("skill1", GLFW.GLFW_KEY_R);
    public static final KeyMapping SKILL2 = key("skill2", GLFW.GLFW_KEY_V);
    public static final KeyMapping SKILL3 = key("skill3", GLFW.GLFW_KEY_C);
    public static final KeyMapping ULT = key("ultimate", GLFW.GLFW_KEY_X);
    public static final KeyMapping FINAL = key("final_move", GLFW.GLFW_KEY_B);
    public static final KeyMapping SHIFT = key("shift", GLFW.GLFW_KEY_Z);
    public static final KeyMapping BEAR = key("bear", GLFW.GLFW_KEY_LEFT_CONTROL);

    private ClientKeys() {}

    private static KeyMapping key(String name, int glfw) {
        return new KeyMapping("key.remanaoriginssch." + name, InputConstants.Type.KEYSYM, glfw, CATEGORY);
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent e) {
        e.register(SKILL1);
        e.register(SKILL2);
        e.register(SKILL3);
        e.register(ULT);
        e.register(FINAL);
        e.register(SHIFT);
        e.register(BEAR);
    }

    /** Controls screen lists only the keys of the origin this player actually has. */
    @SubscribeEvent
    public static void hideForeign(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof KeyBindsScreen)) return;
        Player p = Minecraft.getInstance().player;
        boolean kla = p != null && IronFlowPower.has(p), lak = p != null && LakSonPower.has(p), anon = p != null && AnonPower.has(p),
                newer = p != null && (GajaPower.has(p) || PhiangFanPower.has(p));
        for (var c : e.getScreen().children()) {
            if (!(c instanceof KeyBindsList list)) continue;
            list.children().removeIf(entry -> {
                KeyMapping k = keyOf(entry);
                if (k == null) return false;
                if (k == SHIFT) return !kla;
                if (k == FINAL) return !(kla || lak);
                if (k == BEAR) return !anon;
                if (k == SKILL1 || k == SKILL2 || k == SKILL3 || k == ULT) return !(kla || lak || anon || newer);
                return false;
            });
        }
    }

    /** Fires even for an empty-handed click into the air, which never reaches the server by itself. */
    @SubscribeEvent
    public static void fanShot(InputEvent.InteractionKeyMappingTriggered e) {
        Player p = Minecraft.getInstance().player;
        if (e.isUseItem() && e.getHand() == InteractionHand.MAIN_HAND && p != null && !p.onGround() && PhiangFanPower.has(p))
            PacketDistributor.sendToServer(new FxNet.FanShot());
    }

    private static KeyMapping keyOf(Object entry) {
        for (Field f : entry.getClass().getDeclaredFields()) {
            if (f.getType() != KeyMapping.class) continue;
            try { f.setAccessible(true); return (KeyMapping) f.get(entry); } catch (ReflectiveOperationException ex) { return null; }
        }
        return null;
    }
}
