package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.Standing;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Player.class)
abstract class PlayerMixin {
    /** Sneaking players stop at the edge of a structure, not in the middle of it. */
    @WrapMethod(method = "canFallAtLeast")
    //#if >=1.21.5
    private boolean worldphysics$floor(final double x, final double z, final double distance, final Operation<Boolean> original) {
    //#else
    //$$ private boolean worldphysics$floor(final double x, final double z, final float distance, final Operation<Boolean> original) {
    //#endif
        if (!original.call(x, z, distance)) {
            return false;
        }
        final Player player = (Player) (Object) this;
        final AABB box = player.getBoundingBox();
        return !Standing.touches(player.level(), new AABB(box.minX + x, box.minY - distance - 0.01, box.minZ + z, box.maxX + x, box.minY, box.maxZ + z));
    }
}
