package net.schwarz.remanaoriginssch.neoforge.power;

import com.google.common.collect.ImmutableSet;
import com.iafenvoy.origins.attachment.OriginDataHolder;
import com.iafenvoy.origins.data._common.KeySettings;
import com.iafenvoy.origins.data.badge.Badge;
import com.iafenvoy.origins.data.badge.PresetBadges;
import com.iafenvoy.origins.data.power.HasCooldownPower;
import com.iafenvoy.origins.data.power.Power;
import com.iafenvoy.origins.data.power.Toggleable;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerPlayer;
import net.schwarz.remanaoriginssch.neoforge.logic.FinalMove;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill1;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill2;
import net.schwarz.remanaoriginssch.neoforge.logic.Skill3;
import net.schwarz.remanaoriginssch.neoforge.logic.Ultimate;

/**
 * An active Kla skill, wired like Origins' own active powers: Origins key binding + "active" badge on the
 * origin screen + Origins cooldown bar. {@code skill} picks the behaviour.
 * JSON: {"type":"remanaoriginssch:iron_skill","skill":"combo","cooldown":200,"hud_render":{...},"key":{"key":"..."}}
 */
public class IronSkillPower extends HasCooldownPower implements Toggleable {
    public static final MapCodec<IronSkillPower> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BaseSettings.CODEC.forGetter(Power::getSettings),
            CooldownSettings.CODEC.forGetter(HasCooldownPower::getCooldown),
            KeySettings.CODEC.forGetter(IronSkillPower::getKey),
            Codec.STRING.fieldOf("skill").forGetter(p -> p.skill)
    ).apply(i, IronSkillPower::new));

    private final KeySettings key;
    private final String skill;

    public IronSkillPower(BaseSettings settings, CooldownSettings cooldown, KeySettings key, String skill) {
        super(settings, cooldown);
        this.key = key;
        this.skill = skill;
    }

    public String getSkill() {
        return skill;
    }

    @Override
    public KeySettings getKey() {
        return key;
    }

    @Override
    public MapCodec<? extends Power> codec() {
        return CODEC;
    }

    @Override
    public void collectBadges(ImmutableSet.Builder<Badge> builder) {
        super.collectBadges(builder);
        builder.add(PresetBadges.ACTIVE);
    }

    @Override
    public void toggle(OriginDataHolder holder, String pressed) {
        if (!key.match(pressed) || !isActive(holder) || !(holder.getEntity() instanceof ServerPlayer p)) return;
        if (net.schwarz.remanaoriginssch.neoforge.logic.LakSon.sealed(p)) return; // power hidden by a Phi Lak Son
        switch (skill) {
            case "combo" -> Skill1.perform(p);
            case "counter" -> Skill2.perform(p);
            case "smash" -> Skill3.perform(p);
            case "iron_body" -> Ultimate.perform(p);
            case "final_move" -> FinalMove.perform(p);
            case "shift" -> net.schwarz.remanaoriginssch.neoforge.item.LekLaiWeapon.shift(p);
            case "ls_erase" -> net.schwarz.remanaoriginssch.neoforge.logic.LakSon.erase(p);
            case "ls_domain" -> net.schwarz.remanaoriginssch.neoforge.logic.LakSon.domain(p);
            case "ls_disarm" -> net.schwarz.remanaoriginssch.neoforge.logic.LakSon.disarm(p);
            case "ls_weightless" -> net.schwarz.remanaoriginssch.neoforge.logic.LakSon.weightless(p);
            case "ls_conceal" -> net.schwarz.remanaoriginssch.neoforge.logic.LakSon.conceal(p);
            case "an_stomp" -> net.schwarz.remanaoriginssch.neoforge.logic.Anon.stomp(p);
            case "an_dam" -> net.schwarz.remanaoriginssch.neoforge.logic.Anon.dam(p);
            case "an_tectonic" -> net.schwarz.remanaoriginssch.neoforge.logic.Anon.tectonic(p);
            case "an_form" -> net.schwarz.remanaoriginssch.neoforge.logic.Anon.form(p);
            case "gj_ankusha" -> net.schwarz.remanaoriginssch.neoforge.logic.Gaja.ankusha(p);
            case "gj_mahapad" -> net.schwarz.remanaoriginssch.neoforge.logic.Gaja.mahapad(p);
            case "gj_dvara" -> net.schwarz.remanaoriginssch.neoforge.logic.Gaja.dvara(p);
            case "gj_prathama" -> net.schwarz.remanaoriginssch.neoforge.logic.Gaja.prathama(p);
            case "fan_lullaby" -> net.schwarz.remanaoriginssch.neoforge.logic.PhiangFan.lullaby(p);
            case "fan_feather" -> net.schwarz.remanaoriginssch.neoforge.logic.PhiangFan.feather(p);
            case "fan_shriek" -> net.schwarz.remanaoriginssch.neoforge.logic.PhiangFan.shriek(p);
            case "fan_karavek" -> net.schwarz.remanaoriginssch.neoforge.logic.PhiangFan.karavek(p);
            default -> { }
        }
    }
}
