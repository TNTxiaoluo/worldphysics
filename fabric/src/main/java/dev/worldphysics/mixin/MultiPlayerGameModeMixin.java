package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.worldphysics.Chopping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    private int destroyDelay;
    @Unique
    private boolean worldphysics$goOn;

    @WrapMethod(method = "startDestroyBlock")
    private boolean worldphysics$start(final BlockPos pos, final Direction face, final Operation<Boolean> original) {
        Chopping.rememberFace(this.minecraft.player, face);
        return original.call(pos, face);
    }

    /** No pause between the quarters of one block, so mining it takes as long as ever. */
    @WrapMethod(method = "continueDestroyBlock")
    private boolean worldphysics$noPause(final BlockPos pos, final Direction face, final Operation<Boolean> original) {
        Chopping.rememberFace(this.minecraft.player, face);
        this.worldphysics$goOn = false;
        final boolean result = original.call(pos, face);
        if (this.worldphysics$goOn) {
            this.destroyDelay = 0;
        }
        return result;
    }

    //#if <26.3
    //$$ /** The sound while a cut block is hit. */
    //$$ @WrapOperation(method = "continueDestroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getSoundType()Lnet/minecraft/world/level/block/SoundType;"))
    //$$ private net.minecraft.world.level.block.SoundType worldphysics$hitSound(final BlockState state, final Operation<net.minecraft.world.level.block.SoundType> original, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) final BlockPos pos) {
    //$$     return original.call(dev.worldphysics.SlantedBlock.behind(this.minecraft.level, pos, state));
    //$$ }
    //$$
    //#endif
    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
    private boolean worldphysics$chop(final Level level, final BlockPos pos, final BlockState empty, final int flags, final Operation<Boolean> original) {
        final Player player = this.minecraft.player;
        final BlockState state = level.getBlockState(pos);
        if (Chopping.chops(state, player, pos)) {
            Chopping.chop(level, pos, state, player);
            this.worldphysics$goOn = !player.hasInfiniteMaterials() && !level.getBlockState(pos).isAir();
            return false; // the block is still there
        }
        return original.call(level, pos, empty, flags);
    }
}