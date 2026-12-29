package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.SlantedBlock;
import dev.worldphysics.Within;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    /** Particles of blocks in a structure appear where the structure is. See Within. */
    //#if >=1.21.9
    @WrapMethod(method = "doAddParticle")
    private void worldphysics$particle(final ParticleOptions particle, final boolean always, final boolean far, final double x, final double y, final double z,
                                       final double dx, final double dy, final double dz, final Operation<Void> original) {
        final Within within = Within.of((ClientLevel) (Object) this);
        final Vec3 at = within == null ? null : within.toWorld(new Vec3(x, y, z));
        if (at == null) {
            original.call(particle, always, far, x, y, z, dx, dy, dz);
        } else {
            original.call(particle, always, far, at.x, at.y, at.z, dx, dy, dz); // smoke rises, however the furnace lies
        }
    }
    //#else
    //$$ @WrapMethod(method = {"addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V", "addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"})
    //$$ private void worldphysics$particle(final ParticleOptions particle, final double x, final double y, final double z,
    //$$                                    final double dx, final double dy, final double dz, final Operation<Void> original) {
    //$$     final Vec3 at = this.worldphysics$place(x, y, z);
    //$$     original.call(particle, at.x, at.y, at.z, dx, dy, dz); // smoke rises, however the furnace lies
    //$$ }
    //$$
    //#if >=1.21.4
    //$$ @WrapMethod(method = "addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V")
    //#else
    //$$ @WrapMethod(method = {"addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V", "addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V"})
    //#endif
    //$$ private void worldphysics$particle(final ParticleOptions particle, final boolean always, final double x, final double y, final double z,
    //$$                                    final double dx, final double dy, final double dz, final Operation<Void> original) {
    //$$     final Vec3 at = this.worldphysics$place(x, y, z);
    //$$     original.call(particle, always, at.x, at.y, at.z, dx, dy, dz);
    //$$ }
    //$$
    //#if >=1.21.4
    //$$ @WrapMethod(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZZDDDDDD)V")
    //$$ private void worldphysics$particle(final ParticleOptions particle, final boolean always, final boolean far, final double x, final double y, final double z,
    //$$                                    final double dx, final double dy, final double dz, final Operation<Void> original) {
    //$$     final Vec3 at = this.worldphysics$place(x, y, z);
    //$$     original.call(particle, always, far, at.x, at.y, at.z, dx, dy, dz);
    //$$ }
    //$$
    //#endif
    //$$ @org.spongepowered.asm.mixin.Unique
    //$$ private Vec3 worldphysics$place(final double x, final double y, final double z) {
    //$$     final Within within = Within.of((ClientLevel) (Object) this);
    //$$     return within == null ? new Vec3(x, y, z) : within.toWorld(new Vec3(x, y, z));
    //$$ }
    //#endif

    @WrapMethod(method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V")
    private void worldphysics$sound(final double x, final double y, final double z, final SoundEvent sound, final SoundSource source, final float volume, final float pitch,
                                    final boolean delay, final long seed, final Operation<Void> original) {
        final Within within = Within.of((ClientLevel) (Object) this);
        final Vec3 at = within == null ? null : within.toWorld(new Vec3(x, y, z));
        if (at == null) {
            original.call(x, y, z, sound, source, volume, pitch, delay, seed);
        } else {
            original.call(at.x, at.y, at.z, sound, source, volume, pitch, delay, seed);
        }
    }

    //#if >=1.21.9
    /** Sound and particles while a cut block is hit. */
    //#if >=26.3
    @WrapOperation(method = "addBreakingBlockEffects", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    //#else
    //$$ @WrapOperation(method = "addBreakingBlockEffect", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    //#endif
    private BlockState worldphysics$hitSource(final ClientLevel level, final BlockPos pos, final Operation<BlockState> original) {
        return SlantedBlock.behind(level, pos, original.call(level, pos));
    }
    //#endif
}
