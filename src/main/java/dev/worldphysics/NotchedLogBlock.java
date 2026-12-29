package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * A log with slanted quarters cut away, from one side or from several.
 * <p>
 * {@code front} is the side of the first cut and {@code axis} runs along the trunk. The wood that is left
 * always sits at the lower end of the trunk, so the slopes face outwards and {@link #up}.
 */
public class NotchedLogBlock extends Block {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final DirectionProperty FRONT = DirectionProperty.create("front");
    public static final IntegerProperty CUTS = IntegerProperty.create("cuts", 1, 16);
    /**
     * Quarters taken from the front and the three sides following clockwise, for each value of {@link #CUTS}.
     * The models are generated from the same table in tools/generate-resources.ps1.
     */
    private static final String[] LEVELS = {"1000", "2000", "3000", "1100", "1010", "1001", "2100", "2010", "2001",
            "1200", "1020", "1002", "1110", "1011", "1101", "1111"};
    private static final int STEPS = 8;

    private final Block log;
    private final Supplier<ItemStack> quarter;
    private final boolean burns;
    private final VoxelShape[] shapes;

    NotchedLogBlock(final Block log, final Supplier<ItemStack> quarter, final boolean burns) {
        this(BlockBehaviour.Properties.ofFullCopy(log).noOcclusion(), log, quarter, burns);
    }

    NotchedLogBlock(final BlockBehaviour.Properties properties, final Block log, final Supplier<ItemStack> quarter, final boolean burns) {
        super(properties);
        this.log = log;
        this.quarter = quarter;
        this.burns = burns;
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(AXIS, Direction.Axis.Y).setValue(FRONT, Direction.NORTH).setValue(CUTS, 1));
        this.shapes = new VoxelShape[3 * 6 * LEVELS.length];
        for (final BlockState state : this.stateDefinition.getPossibleStates()) {
            this.shapes[index(state)] = createShape(state);
        }
    }

    Block log() {
        return this.log;
    }

    ItemStack quarters(final int count) {
        final ItemStack stack = this.quarter.get();
        stack.setCount(count);
        return stack;
    }

    /** Half through from a single side: nothing holds the next block along the trunk any more. */
    static boolean severed(final BlockState state) {
        return state.getBlock() instanceof NotchedLogBlock && (state.getValue(CUTS) == 2 || state.getValue(CUTS) == 3);
    }

    /** Half through, but from different sides: the trunk still balances on what is left until somebody bumps into it. */
    static boolean weakened(final BlockState state) {
        return state.getBlock() instanceof NotchedLogBlock && state.getValue(CUTS) > 3;
    }

    /** Quarters taken from one of the four {@link #side}s. */
    static int level(final BlockState state, final int side) {
        return LEVELS[state.getValue(CUTS) - 1].charAt(side) - '0';
    }

    /** What is left at the cut end of an upright trunk: min x, max x, min z, max z. */
    static double[] rest(final BlockState state) {
        final double[] rest = {0, 1, 0, 1};
        for (int i = 0; i < 4; i++) {
            final Direction side = side(state, i);
            final double depth = Math.min(1, level(state, i) / 2.0);
            final int index = side.getAxis() == Direction.Axis.X ? 0 : 2;
            if (side.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
                rest[index + 1] = 1 - depth;
            } else {
                rest[index] = depth;
            }
        }
        for (int i = 0; i < 4; i += 2) {
            if (rest[i] > rest[i + 1]) {
                // Two slopes meet below the end and leave a ridge.
                final double ridge = rest[i] / (rest[i] + 1 - rest[i + 1]);
                rest[i] = ridge;
                rest[i + 1] = ridge;
            }
        }
        return rest;
    }

    /** Quarters taken off so far. */
    static int total(final BlockState state) {
        return LEVELS[state.getValue(CUTS) - 1].chars().map(c -> c - '0').sum();
    }

    /** The sides in the order used by {@link #LEVELS}: the front, then clockwise seen from the cut end. */
    static Direction side(final BlockState state, final int index) {
        final Direction front = state.getValue(FRONT);
        final Direction second = Direction.getNearest(Vec3.atLowerCornerOf(front.getNormal()).cross(Vec3.atLowerCornerOf(up(state).getNormal())));
        return switch (index) {
            case 0 -> front;
            case 1 -> second;
            case 2 -> front.getOpposite();
            default -> second.getOpposite();
        };
    }

    /** @return the state after one more hit from that side, or null if nothing is left */
    static @Nullable BlockState cut(final BlockState state, final Direction from) {
        final char[] levels = LEVELS[state.getValue(CUTS) - 1].toCharArray();
        for (int i = 0; i < 4; i++) {
            if (side(state, i) == from) {
                levels[i]++;
            }
        }
        final int next = List.of(LEVELS).indexOf(new String(levels));
        return next < 0 ? null : state.setValue(CUTS, next + 1);
    }

    /**
     * The opposite of {@link #cut}: puts a quarter back, on the given side if something is missing there.
     *
     * @return null if only one quarter was missing, so the block is whole again
     */
    static @Nullable BlockState uncut(final BlockState state, final Direction wanted) {
        final String levels = LEVELS[state.getValue(CUTS) - 1];
        BlockState best = null;
        int bestScore = 0;
        for (int i = 0; i < 4; i++) {
            final int level = levels.charAt(i) - '0';
            final int score = side(state, i) == wanted ? 9 : level;
            if (level == 0 || score <= bestScore) {
                continue;
            }
            final char[] less = levels.toCharArray();
            less[i]--;
            for (int front = 0; front < 4; front++) {
                // The table starts at the first cut, which may be another side now.
                final String turned = new String(less).substring(front) + new String(less).substring(0, front);
                final int next = List.of(LEVELS).indexOf(turned);
                if (next < 0) {
                    continue;
                }
                final BlockState result = state.setValue(FRONT, side(state, front)).setValue(CUTS, next + 1);
                if (up(result) == up(state)) {
                    best = result;
                    bestScore = score;
                    break;
                }
            }
        }
        return best;
    }

    /** The end of the trunk piece that is cut off. Has to agree with the rotations in the block state files. */
    static Direction up(final BlockState state) {
        final Direction.Axis axis = state.getValue(AXIS);
        final Direction front = state.getValue(FRONT);
        if (axis == Direction.Axis.Y) {
            return Direction.UP;
        }
        if (front == Direction.DOWN) {
            return axis == Direction.Axis.Z ? Direction.NORTH : Direction.EAST;
        }
        if (front == Direction.UP) {
            return axis == Direction.Axis.Z ? Direction.SOUTH : Direction.WEST;
        }
        return front.getClockWise();
    }

    @Override
    protected void createBlockStateDefinition(final StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, FRONT, CUTS);
    }

    private static int index(final BlockState state) {
        return (state.getValue(AXIS).ordinal() * 6 + state.getValue(FRONT).ordinal()) * LEVELS.length + state.getValue(CUTS) - 1;
    }

    /** Collision shapes only know boxes, so the slope is approximated by thin steps. */
    private static VoxelShape createShape(final BlockState state) {
        final Direction front = state.getValue(FRONT);
        if (front.getAxis() == state.getValue(AXIS)) {
            return Shapes.block(); // never placed
        }
        final Direction up = up(state);
        final String levels = LEVELS[state.getValue(CUTS) - 1];
        VoxelShape shape = Shapes.empty();
        if (state.getValue(CUTS) <= 3) {
            // A single slope is made of upright slices: a tree tipping over it rolls less than over flat ones.
            for (int i = 0; i < STEPS; i++) {
                final double depth = (i + 0.5) / STEPS;
                final double top = switch (state.getValue(CUTS)) {
                    case 1 -> Math.min(1, depth * 2);
                    case 2 -> depth;
                    default -> depth / 2;
                };
                final double[] min = {0, 0, 0};
                final double[] max = {1, 1, 1};
                limit(min, max, up, 0, top);
                limit(min, max, front.getOpposite(), (double) i / STEPS, (i + 1.0) / STEPS);
                shape = Shapes.or(shape, Shapes.box(min[0], min[1], min[2], max[0], max[1], max[2]));
            }
            return shape.optimize();
        }
        for (int i = 0; i < STEPS; i++) {
            final double height = (i + 0.5) / STEPS;
            final double[] min = {0, 0, 0};
            final double[] max = {1, 1, 1};
            limit(min, max, up, (double) i / STEPS, (i + 1.0) / STEPS);
            boolean empty = false;
            for (int side = 0; side < 4; side++) {
                final double depth = switch (levels.charAt(side)) {
                    case '0' -> 0;
                    case '1' -> height / 2;
                    case '2' -> height;
                    default -> height * 2;
                };
                empty |= depth >= 1;
                cutFrom(min, max, side(state, side), depth);
            }
            final double size = Math.min(max[0] - min[0], Math.min(max[1] - min[1], max[2] - min[2]));
            if (!empty && size > 1.0E-4) {
                shape = Shapes.or(shape, Shapes.box(min[0], min[1], min[2], max[0], max[1], max[2]));
            }
        }
        return shape.optimize();
    }

    private static void cutFrom(final double[] min, final double[] max, final Direction side, final double depth) {
        final int axis = side.getAxis().ordinal();
        if (side.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            max[axis] = Math.min(max[axis], 1 - depth);
        } else {
            min[axis] = Math.max(min[axis], depth);
        }
    }

    private static void limit(final double[] min, final double[] max, final Direction toward, final double from, final double to) {
        final int axis = toward.getAxis().ordinal();
        final boolean positive = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        min[axis] = positive ? from : 1 - to;
        max[axis] = positive ? to : 1 - from;
    }

    @Override
    protected VoxelShape getShape(final BlockState state, final BlockGetter level, final BlockPos pos, final CollisionContext context) {
        return this.shapes[index(state)];
    }

    /** Whatever breaks the block, it always yields exactly the wood that is left. */
    @Override
    protected List<ItemStack> getDrops(final BlockState state, final LootParams.Builder params) {
        return new ArrayList<>(List.of(this.quarters(4 - total(state))));
    }

    @Override
    public ItemStack getCloneItemStack(final LevelReader level, final BlockPos pos, final BlockState state) {
        return new ItemStack(this.log);
    }

    @Override
    protected BlockState rotate(final BlockState state, final Rotation rotation) {
        final Direction.Axis axis = state.getValue(AXIS);
        final boolean swap = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90;
        final Direction.Axis turned = !swap || axis == Direction.Axis.Y ? axis : axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        return state.setValue(AXIS, turned).setValue(FRONT, rotation.rotate(state.getValue(FRONT)));
    }

    @Override
    protected BlockState mirror(final BlockState state, final Mirror mirror) {
        final String levels = LEVELS[state.getValue(CUTS) - 1];
        final String swapped = "" + levels.charAt(0) + levels.charAt(3) + levels.charAt(2) + levels.charAt(1);
        return state.setValue(FRONT, mirror.mirror(state.getValue(FRONT))).setValue(CUTS, List.of(LEVELS).indexOf(swapped) + 1);
    }

    @Override
    public int getFlammability(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction direction) {
        return this.burns ? 5 : 0;
    }

    @Override
    public int getFireSpreadSpeed(final BlockState state, final BlockGetter level, final BlockPos pos, final Direction direction) {
        return this.burns ? 5 : 0;
    }
}
