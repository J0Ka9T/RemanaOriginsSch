package net.schwarz.remanaoriginssch.neoforge.item;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.phys.Vec3;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.Forms;
import net.schwarz.remanaoriginssch.neoforge.fx.FxNet;
import net.schwarz.remanaoriginssch.neoforge.fx.HitStop;
import net.schwarz.remanaoriginssch.neoforge.logic.Fx;

/**
 * Lek Lai: one living weapon that reshapes between four forms (Kla's shift key cycles them).
 * Fist: fast and close. Sword: balanced, sweeping. Scythe: long reach, cleaves the crowd around the target.
 * Staff: longest reach, slow, heavy knockback with a ground crack. Unbreakable; melts away if left on the ground.
 */
public class LekLaiWeapon extends SwordItem {
    public static final int FIST = 0, SWORD = 1, SCYTHE = 2, STAFF = 3, FORMS = 4;
    // per form: bonus damage (on top of 1), attack speed modifier (on top of 4), extra reach
    private static final float[] DAMAGE = {6f, 8f, 9f, 11f};
    private static final float[] SPEED = {-1.2f, -2.2f, -2.8f, -3.1f};
    private static final float[] REACH = {-0.5f, 0f, 1.5f, 2.0f};
    private static final String[] NAMES = {"fist", "sword", "scythe", "staff"};
    private static final ResourceLocation REACH_ID = ResourceLocation.fromNamespaceAndPath(Remanaoriginssch.MOD_ID, "lek_lai_reach");

    public LekLaiWeapon(Properties props) {
        super(Tiers.NETHERITE, props.attributes(attributes(FIST)).component(DataComponents.UNBREAKABLE, new Unbreakable(false))
                .component(ModItems.FORM.get(), FIST));
    }

    public static int form(ItemStack stack) {
        return stack.getOrDefault(ModItems.FORM.get(), FIST);
    }

    public static void setForm(ItemStack stack, int form) {
        stack.set(ModItems.FORM.get(), form);
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, attributes(form));
    }

    /** Which Forms.* model the form matches (for the combo / giant displays). */
    public static int displayForm(int form) {
        return form + 1;
    }

    static ItemAttributeModifiers attributes(int form) {
        return ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE, new AttributeModifier(BASE_ATTACK_DAMAGE_ID, DAMAGE[form], AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED, new AttributeModifier(BASE_ATTACK_SPEED_ID, SPEED[form], AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(REACH_ID, REACH[form], AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
                .build();
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable(getDescriptionId(stack),
                Component.translatable("item.remanaoriginssch.lek_lai.form." + NAMES[form(stack)]));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.translatable("item.remanaoriginssch.lek_lai.tip." + NAMES[form(stack)]).withStyle(ChatFormatting.DARK_RED));
        tip.add(Component.translatable("item.remanaoriginssch.lek_lai.tip.shift").withStyle(ChatFormatting.GRAY));
    }

    /** No vanilla sweep (its particle is not living metal); the scythe has its own reaping arc. */
    @Override
    public boolean canPerformAction(ItemStack stack, net.neoforged.neoforge.common.ItemAbility ability) {
        return ability != net.neoforged.neoforge.common.ItemAbilities.SWORD_SWEEP && super.canPerformAction(stack, ability);
    }

    /** Form-specific follow-ups on a melee hit, with the matching liquid-iron effect. */
    @Override
    public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        boolean r = super.hurtEnemy(stack, target, attacker);
        if (!(attacker.level() instanceof ServerLevel lv)) return r;
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
        Vec3 look = attacker.getLookAngle().multiply(1, 0, 1).normalize();
        Fx.impact(lv, at, look, new float[]{0.7f, 0.8f, 0.95f, 1.2f}[form(stack)]);
        switch (form(stack)) {
            case FIST -> {
                Fx.splash(lv, at, 0.35f);
                HitStop.freeze(target, 1);
            }
            case SWORD -> {
                Fx.splash(lv, at, 0.3f);
                HitStop.freeze(target, 1);
            }
            case SCYTHE -> { // reaping arc: everyone else close to the target takes 60%
                float dmg = (float) attacker.getAttributeValue(Attributes.ATTACK_DAMAGE) * 0.6f;
                for (LivingEntity o : lv.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.5),
                        e -> e != target && e != attacker && e.isAlive() && !e.isAlliedTo(attacker))) {
                    o.hurt(attacker.damageSources().mobAttack(attacker), dmg);
                }
                HitStop.freeze(target, 2);
            }
            default -> { // staff: heavy blow that cracks the ground and launches
                Vec3 push = target.position().subtract(attacker.position()).multiply(1, 0, 1).normalize().scale(1.1);
                target.setDeltaMovement(target.getDeltaMovement().add(push.x, 0.3, push.z));
                target.hurtMarked = true;
                Fx.cracks(lv, target.position(), 2.2f, 6, 30);
                Fx.ring(lv, target.position(), 2.8f, 9);
                FxNet.shake(lv, target.position(), 8, 0.25f, 5f);
                Fx.sound(lv, target.position(), SoundEvents.ANVIL_LAND, 0.6f, 0.7f);
                HitStop.freeze(target, 2);
            }
        }
        return r;
    }

    /** Living metal doesn't lie around: a dropped Lek Lai melts back into the ground after 5 s. */
    @Override
    public boolean onEntityItemUpdate(ItemStack stack, ItemEntity entity) {
        if (!entity.level().isClientSide && entity.getAge() > 100) {
            if (entity.level() instanceof ServerLevel lv) Fx.splash(lv, entity.position(), 0.5f);
            entity.discard();
            return true;
        }
        return false;
    }

    /** Shift to {@code form} (0..3), or to the next form when {@code form < 0}. Only Kla can reshape Lek Lai. */
    public static void shiftTo(ServerPlayer p, int form) {
        if (!net.schwarz.remanaoriginssch.neoforge.power.IronFlowPower.has(p)) return;
        if (!(p.getMainHandItem().getItem() instanceof LekLaiWeapon)) {
            shift(p); // pull it into the empty hand first
            if (form < 0 || !(p.getMainHandItem().getItem() instanceof LekLaiWeapon)) return;
        } else if (form < 0) {
            shift(p);
            return;
        }
        ItemStack held = p.getMainHandItem();
        if (form(held) == Math.floorMod(form, FORMS)) return;
        setForm(held, Math.floorMod(form, FORMS));
        Forms.reshape(p, Forms.handPos(p), 0);
        FxNet.shake(p.serverLevel(), p.position(), 2, 0.1f, 18f);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.7f, 0.8f + 0.15f * form);
    }

    /** Cycle the form of the held Lek Lai, or pull it into an empty hand. */
    public static void shift(ServerPlayer p) {
        ItemStack held = p.getMainHandItem();
        if (!(held.getItem() instanceof LekLaiWeapon)) {
            if (!held.isEmpty()) return;
            int slot = -1;
            for (int i = 0; i < p.getInventory().items.size(); i++) {
                if (p.getInventory().items.get(i).getItem() instanceof LekLaiWeapon) {
                    slot = i;
                    break;
                }
            }
            if (slot >= 0) { // the metal flows from the pack into the hand
                ItemStack w = p.getInventory().items.get(slot);
                p.getInventory().items.set(slot, ItemStack.EMPTY);
                p.getInventory().items.set(p.getInventory().selected, w);
            } else { // none anywhere: Kla draws it out of his own body
                p.getInventory().items.set(p.getInventory().selected, new ItemStack(ModItems.LEK_LAI.get()));
            }
            Forms.reshape(p, Forms.handPos(p), 0);
            return;
        }
        int next = (form(held) + 1) % FORMS;
        setForm(held, next);
        Forms.reshape(p, Forms.handPos(p), 0);
        FxNet.shake(p.serverLevel(), p.position(), 2, 0.1f, 18f);
        p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.7f, 0.8f + 0.15f * next);
    }
}
