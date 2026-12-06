package net.schwarz.remanaoriginssch.neoforge.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.schwarz.remanaoriginssch.Remanaoriginssch;
import net.schwarz.remanaoriginssch.neoforge.fx.ModParticles;

/** Heavy black liquid-iron droplet: falls, slides when it lands, shrinks through 4 sprites. */
public class LiquidIronParticle extends TextureSheetParticle {
    private final SpriteSet sprites;

    LiquidIronParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.gravity = 0.9f;
        this.friction = 0.94f;
        this.hasPhysics = true;
        this.lifetime = 16 + random.nextInt(16);
        this.quadSize *= 1.1f + random.nextFloat() * 0.9f;
        setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        if (onGround) {
            xd *= 0.6;
            zd *= 0.6;
        }
        setSpriteFromAge(sprites);
    }

    @Override
    public float getQuadSize(float partialTick) {
        float t = (age + partialTick) / lifetime;
        return quadSize * (1f - t * t * 0.6f);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double vx, double vy, double vz) {
            return new LiquidIronParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }

    @EventBusSubscriber(modid = Remanaoriginssch.MOD_ID, value = Dist.CLIENT)
    public static final class Register {
        private Register() {}

        @SubscribeEvent
        public static void providers(RegisterParticleProvidersEvent e) {
            e.registerSpriteSet(ModParticles.LIQUID_IRON.get(), Provider::new);
        }
    }
}
