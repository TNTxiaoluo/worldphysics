package dev.worldphysics.mixin;

import dev.worldphysics.Blasting;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {
    @Inject(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/ServerExplosion;hurtEntities()V"))
    //#if >=1.21.9
    private void worldphysics$blast(final CallbackInfoReturnable<Integer> cir) {
    //#else
    //$$ private void worldphysics$blast(final org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
    //#endif
        Blasting.onExplosion((ServerExplosion) (Object) this);
    }
}