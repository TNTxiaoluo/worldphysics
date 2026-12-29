package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.Nearby;
import dev.worldphysics.Within;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the level stands for a structure, what happens there happens where the structure is. See Within. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Unique
    private @Nullable Within worldphysics$within() {
        return Within.of((ServerLevel) (Object) this);
    }

    /** Who is at that place in the world has nothing to do with the structure. See Nearby. */
    @ModifyReturnValue(method = "getEntities()Lnet/minecraft/world/level/entity/LevelEntityGetter;", at = @At("RETURN"))
    private LevelEntityGetter<Entity> worldphysics$nearby(final LevelEntityGetter<Entity> all) {
        final Within within = this.worldphysics$within();
        return within == null ? all : new Nearby(within, all);
    }

    @Inject(method = "addEntity", at = @At("HEAD"), cancellable = true)
    private void worldphysics$add(final Entity entity, final CallbackInfoReturnable<Boolean> cir) {
        final Within within = this.worldphysics$within();
        if (within != null) {
            within.add(entity);
            cir.setReturnValue(true);
        }
    }

    /** Whoever clicked hears it too, since the client does not know beforehand. */
    @WrapMethod(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V")
    private void worldphysics$sound(final @Nullable Player except, final double x, final double y, final double z, final Holder<SoundEvent> sound, final SoundSource source,
                                    final float volume, final float pitch, final long seed, final Operation<Void> original) {
        final Within within = this.worldphysics$within();
        final Vec3 at = within == null ? null : within.toWorld(new Vec3(x, y, z));
        if (at == null) {
            original.call(except, x, y, z, sound, source, volume, pitch, seed);
        } else {
            original.call(null, at.x, at.y, at.z, sound, source, volume, pitch, seed);
        }
    }

    @WrapMethod(method = "levelEvent")
    private void worldphysics$event(final @Nullable Player source, final int type, final BlockPos pos, final int data, final Operation<Void> original) {
        final Within within = this.worldphysics$within();
        original.call(within == null ? source : null, type, within == null ? pos : within.toWorld(pos), data);
        if (within != null && type == LevelEvent.PARTICLES_AND_SOUND_PLANT_GROWTH) {
            within.sparkle(pos); // the client looks for the plant in the world
        }
    }

    @WrapMethod(method = "gameEvent")
    private void worldphysics$gameEvent(final Holder<GameEvent> event, final Vec3 at, final GameEvent.Context context, final Operation<Void> original) {
        final Within within = this.worldphysics$within();
        original.call(event, within == null ? at : within.toWorld(at), context);
    }

    @Inject(method = "blockEvent", at = @At("HEAD"), cancellable = true)
    private void worldphysics$blockEvent(final BlockPos pos, final Block block, final int a, final int b, final CallbackInfo ci) {
        final Within within = this.worldphysics$within();
        if (within != null) {
            within.event(pos, block, a, b);
            ci.cancel();
        }
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), cancellable = true)
    private void worldphysics$noUpdate(final BlockPos pos, final BlockState old, final BlockState current, final int flags, final CallbackInfo ci) {
        if (this.worldphysics$within() != null) {
            ci.cancel();
        }
    }
}