package dev.worldphysics.mixin;

import dev.worldphysics.Within;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerMixin {
    /** The client would look for the sign in the world and not find it. */
    @Inject(method = "openTextEdit", at = @At("HEAD"), cancellable = true)
    private void worldphysics$noText(final CallbackInfo ci) {
        if (Within.onServer() != null) {
            ci.cancel();
        }
    }
}