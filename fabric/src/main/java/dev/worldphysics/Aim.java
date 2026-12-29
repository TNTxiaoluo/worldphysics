package dev.worldphysics;

import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;

/** Somebody holds a block against a structure. Which way it will face depends on how the structure lies, not on the compass. */
final class Aim extends UseOnContext {
    private final BlockHitResult hit;
    /** The way the player looks, in the coordinates of the structure. */
    private final Vec3 look;

    Aim(final Player player, final InteractionHand hand, final BlockHitResult hit, final FallingStructure structure) {
        super(player, hand, hit);
        this.hit = hit;
        final Vec3 middle = structure.toLocal(structure.position());
        this.look = structure.toLocal(structure.position().add(player.getLookAngle())).subtract(middle);
    }

    BlockPlaceContext place() {
        return new Place(this.getPlayer(), this.getHand(), this.getItemInHand(), this.hit, this.look);
    }

    @Override
    public Direction getHorizontalDirection() {
        return horizontal(this.look);
    }

    @Override
    public float getRotation() {
        return rotation(this.look);
    }

    private static Direction horizontal(final Vec3 look) {
        return Math.abs(look.x) > Math.abs(look.z) ? look.x > 0 ? Direction.EAST : Direction.WEST : look.z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static float rotation(final Vec3 look) {
        return (float) Math.toDegrees(Math.atan2(-look.x, look.z));
    }

    private static final class Place extends BlockPlaceContext {
        /** Not there yet while the constructor of the game asks whether the block can be replaced. */
        private final @Nullable Vec3 look;

        Place(final Player player, final InteractionHand hand, final ItemStack stack, final BlockHitResult hit, final Vec3 look) {
            super(player, hand, stack, hit);
            this.look = look;
        }

        @Override
        public Direction getHorizontalDirection() {
            return this.look == null ? super.getHorizontalDirection() : horizontal(this.look);
        }

        @Override
        public float getRotation() {
            return this.look == null ? super.getRotation() : rotation(this.look);
        }

        @Override
        public Direction getNearestLookingDirection() {
            return this.look == null ? super.getNearestLookingDirection() : this.nearest()[0];
        }

        @Override
        public Direction getNearestLookingVerticalDirection() {
            return this.look == null ? super.getNearestLookingVerticalDirection() : this.look.y > 0 ? Direction.UP : Direction.DOWN;
        }

        /** As in the original: first the side that was clicked, then the others by how much one looks at them. */
        @Override
        public Direction[] getNearestLookingDirections() {
            if (this.look == null) {
                return super.getNearestLookingDirections();
            }
            final Direction[] all = this.nearest();
            if (!this.replaceClicked) {
                final Direction clicked = this.getClickedFace().getOpposite();
                Arrays.sort(all, Comparator.comparing(d -> d != clicked)); // keeps the order of the rest
            }
            return all;
        }

        private Direction[] nearest() {
            final Direction[] all = Direction.values();
            Arrays.sort(all, Comparator.comparingDouble(d -> -(d.getStepX() * this.look.x + d.getStepY() * this.look.y + d.getStepZ() * this.look.z)));
            return all;
        }
    }
}