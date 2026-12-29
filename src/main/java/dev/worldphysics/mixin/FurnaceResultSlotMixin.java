package dev.worldphysics.mixin;

import dev.worldphysics.Opening;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.FurnaceResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FurnaceResultSlot.class)
abstract class FurnaceResultSlotMixin {
    @Shadow
    @Final
    private Player player;

    /** Furnaces in structures give experience as well. */
    @Inject(method = "checkTakeAchievements", at = @At("TAIL"))
    private void worldphysics$experience(final ItemStack taken, final CallbackInfo ci) {
        if (this.player instanceof final ServerPlayer by) {
            Opening.award(((Slot) (Object) this).container, by);
        }
    }
}