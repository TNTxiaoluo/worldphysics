package dev.worldphysics.mixin;

import dev.worldphysics.HittingClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow
    public @Nullable MultiPlayerGameMode gameMode;
    @Shadow
    private int rightClickDelay;

    /** Clicks on structures come before anything behind them. */
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void worldphysics$open(final CallbackInfo ci) {
        if (this.gameMode != null && !this.gameMode.isDestroying() && HittingClient.use((Minecraft) (Object) this)) {
            this.rightClickDelay = 4;
            ci.cancel();
        }
    }
}