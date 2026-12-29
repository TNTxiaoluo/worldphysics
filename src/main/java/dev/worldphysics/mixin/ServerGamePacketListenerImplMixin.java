package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.Standing;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerGamePacketListenerImplMixin {
    /** Standing on a structure is not flying, so nobody gets kicked for it. */
    @WrapMethod(method = "noBlocksAround")
    private boolean worldphysics$standing(final Entity entity, final Operation<Boolean> original) {
        return original.call(entity) && !Standing.touches(entity.level(), entity.getBoundingBox().inflate(0.5));
    }
}
