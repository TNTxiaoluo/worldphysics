package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.worldphysics.Chopping;
import dev.worldphysics.SlantedBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    @Shadow
    @Final
    protected ServerPlayer player;

    @WrapMethod(method = "handleBlockBreakAction")
    private void worldphysics$face(final BlockPos pos, final ServerboundPlayerActionPacket.Action action, final Direction face, final int maxY, final int sequence, final Operation<Void> original) {
        Chopping.rememberFace(this.player, face);
        original.call(pos, action, face, maxY, sequence);
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean worldphysics$chop(final ServerLevel level, final BlockPos pos, final boolean moving, final Operation<Boolean> original) {
        final BlockState state = level.getBlockState(pos);
        if (Chopping.chops(state, this.player, pos)) {
            Chopping.chop(level, pos, state, this.player);
            return false; // the block is still there, so no drops of the whole log
        }
        return original.call(level, pos, moving);
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;hasCorrectToolForDrops(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean worldphysics$toolForSource(final ServerPlayer by, final BlockState state, final Operation<Boolean> original, @Local final @Nullable BlockEntity entity) {
        return original.call(by, SlantedBlock.behind(entity, state));
    }

    @WrapOperation(method = "destroyBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;mineBlock(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/player/Player;)V"))
    private void worldphysics$wearToolOncePerLog(final ItemStack tool, final Level level, final BlockState state, final BlockPos pos, final Player by, final Operation<Void> original, @Local final @Nullable BlockEntity entity) {
        if (Chopping.wearsTool(state, by, pos)) {
            original.call(tool, level, SlantedBlock.behind(entity, state), pos, by);
        }
    }
}