package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.SlantedBlock;
import dev.worldphysics.Standing;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Entity.class)
abstract class EntityMixin implements Standing.Rider {
    @Unique
    private @Nullable Standing.Ride worldphysics$ride;

    @Unique
    private boolean worldphysics$reported;

    @Override
    public @Nullable Standing.Ride worldphysics$ride() {
        return this.worldphysics$ride;
    }

    @Override
    public void worldphysics$ride(final @Nullable Standing.Ride ride) {
        this.worldphysics$ride = ride;
    }

    @WrapMethod(method = "move")
    private void worldphysics$moveAlong(final MoverType type, final Vec3 way, final Operation<Void> original) {
        this.worldphysics$reported = type == MoverType.PLAYER;
        original.call(type, this.worldphysics$ride == null ? way : way.add(Standing.carried((Entity) (Object) this)));
    }

    @WrapMethod(method = "collide")
    private Vec3 worldphysics$collide(final Vec3 way, final Operation<Vec3> original) {
        // Real players decide on their own computer where they go; the server follows what it is told.
        final Vec3 result = this.worldphysics$reported ? null : Standing.collide((Entity) (Object) this, way);
        return result == null ? original.call(way) : result;
    }

    @WrapMethod(method = "playStepSound")
    private void worldphysics$stepOnSlope(final BlockPos pos, final BlockState state, final Operation<Void> original) {
        original.call(pos, SlantedBlock.behind(((Entity) (Object) this).level(), pos, state));
    }
}
