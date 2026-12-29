package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.Within;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Particles and sounds of blocks in a structure appear where the structure is. Smoke rises, however the furnace lies. See Within. */
@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @Unique
    private Vec3 worldphysics$at(final double x, final double y, final double z) {
        final Within within = Within.of((ClientLevel) (Object) this);
        final Vec3 at = new Vec3(x, y, z);
        return within == null ? at : within.toWorld(at);
    }

    @WrapMethod(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V")
    private void worldphysics$particle(final ParticleOptions particle, final double x, final double y, final double z, final double dx, final double dy, final double dz,
                                       final Operation<Void> original) {
        final Vec3 at = this.worldphysics$at(x, y, z);
        original.call(particle, at.x, at.y, at.z, dx, dy, dz);
    }

    @WrapMethod(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V")
    private void worldphysics$particle(final ParticleOptions particle, final boolean always, final double x, final double y, final double z, final double dx, final double dy,
                                       final double dz, final Operation<Void> original) {
        final Vec3 at = this.worldphysics$at(x, y, z);
        original.call(particle, always, at.x, at.y, at.z, dx, dy, dz);
    }

    @WrapMethod(method = "addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V")
    private void worldphysics$visible(final ParticleOptions particle, final double x, final double y, final double z, final double dx, final double dy, final double dz,
                                      final Operation<Void> original) {
        final Vec3 at = this.worldphysics$at(x, y, z);
        original.call(particle, at.x, at.y, at.z, dx, dy, dz);
    }

    @WrapMethod(method = "addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V")
    private void worldphysics$visible(final ParticleOptions particle, final boolean always, final double x, final double y, final double z, final double dx, final double dy,
                                      final double dz, final Operation<Void> original) {
        final Vec3 at = this.worldphysics$at(x, y, z);
        original.call(particle, always, at.x, at.y, at.z, dx, dy, dz);
    }

    @WrapMethod(method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V")
    private void worldphysics$sound(final double x, final double y, final double z, final SoundEvent sound, final SoundSource source, final float volume, final float pitch,
                                    final boolean delay, final long seed, final Operation<Void> original) {
        final Vec3 at = this.worldphysics$at(x, y, z);
        original.call(at.x, at.y, at.z, sound, source, volume, pitch, delay, seed);
    }
}