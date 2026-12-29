package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ChoppingTests {
    private static void floor(final GameTestHelper h) {
        Check.tidy(h);
        for (int x = 0; x < 13; x++) {
            for (int z = 0; z < 13; z++) {
                h.setBlock(x, 0, z, Blocks.BEDROCK);
            }
        }
    }

    private static List<FallingStructure> structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(2);
        final List<FallingStructure> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(h.getLevel())) {
            final var p = s.body.position;
            if (!s.isRemoved() && box.contains(p.x(), p.y(), p.z())) {
                found.add(s);
            }
        }
        return found;
    }

    private static FakePlayer player(final GameTestHelper h, final GameType mode) {
        final FakePlayer player = FakePlayer.get(h.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "chopper"));
        player.gameMode.changeGameModeForPlayer(mode);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        return player;
    }

    /** The same calls the server makes for a real hit. */
    private static void hit(final GameTestHelper h, final FakePlayer player, final BlockPos absolute, final Direction face) {
        Chopping.rememberFace(player, face);
        player.gameMode.destroyBlock(absolute);
    }

    private static int items(final GameTestHelper h, final Item item) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(6)).stream()
                .map(ItemEntity::getItem).filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    /** Writes down how the first structure moves, for judging how a fall looks. */
    private static void trace(final GameTestHelper h, final String name, final Direction side, final int from, final int to) {
        final StringBuilder line = new StringBuilder();
        final Vec3 origin = Vec3.atLowerCornerOf(h.absolutePos(BlockPos.ZERO));
        for (int t = from; t <= to; t += 6) {
            h.runAtTickTime(t, () -> structures(h).stream().findFirst().ifPresent(s -> {
                final Vector3d top = s.body.rotation.transform(new Vector3d(0, 1, 0));
                final var p = s.body.position;
                line.append(String.format("%.0f/%.2f@%.1f,%.1f,%.1f ", Math.toDegrees(Math.acos(Math.clamp(top.y, -1, 1))),
                        top.dot(side.getStepX(), 0, side.getStepZ()), p.x() - origin.x, p.y() - origin.y, p.z() - origin.z));
            }));
        }
        h.runAtTickTime(to + 1, () -> WorldPhysics.LOGGER.info("TEST trace {}: {}", name, line));
    }

    private static void fell(final GameTestHelper h, final Direction side) {
        trace(h, side.getName(), side, 17, 101);
        floor(h);
        for (int y = 1; y <= 5; y++) {
            h.setBlock(6, y, 6, Blocks.OAK_LOG);
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = 4; y <= 5; y++) {
                    final int distance = Math.abs(dx) + Math.abs(dz);
                    if (distance > 0) {
                        h.setBlock(6 + dx, y, 6 + dz, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, distance));
                    }
                }
            }
        }
        final BlockPos cut = new BlockPos(6, 2, 6);
        final Block notched = Chopping.NOTCHED.get("oak_log");
        final Item piece = Chopping.PIECES.get("oak_log");
        final FakePlayer player = player(h, GameType.SURVIVAL);
        h.runAtTickTime(5, () -> hit(h, player, h.absolutePos(cut), side));
        h.runAtTickTime(15, () -> {
            h.assertTrue(structures(h).isEmpty(), "fell after the first hit");
            h.assertBlockPresent(notched, cut);
            h.assertBlockProperty(cut, NotchedLogBlock.CUTS, 1);
            h.assertBlockProperty(cut, NotchedLogBlock.FRONT, side);
            h.assertTrue(items(h, piece) == 1, "expected 1 quarter, found " + items(h, piece));
            hit(h, player, h.absolutePos(cut), side);
        });
        h.runAtTickTime(18, () -> {
            h.assertTrue(structures(h).size() == 1, "expected 1 falling tree, found " + structures(h).size());
            h.assertBlockProperty(cut, NotchedLogBlock.CUTS, 2);
            h.assertBlockPresent(Blocks.AIR, new BlockPos(6, 3, 6));
            h.assertBlockPresent(Blocks.AIR, new BlockPos(6, 5, 7));
            h.assertTrue(items(h, piece) == 2 && items(h, Items.OAK_LOG) == 0, "wrong drops");
            h.assertTrue(player.getMainHandItem().getDamageValue() == 1, "axe damage " + player.getMainHandItem().getDamageValue());
        });
        h.runAtTickTime(110, () -> {
            final FallingStructure tree = structures(h).getFirst();
            // A small tree may roll over its crown, so what counts is where it went.
            final Vec3 way = tree.position().subtract(Vec3.atCenterOf(h.absolutePos(cut)));
            final double toward = way.x * side.getStepX() + way.z * side.getStepZ(), aside = Math.abs(way.x * side.getStepZ()) + Math.abs(way.z * side.getStepX());
            WorldPhysics.LOGGER.info("TEST felled {}: tilt {} degrees, {} blocks towards the notch, {} aside", side, tree.body.turnedOver(), toward, aside);
            h.assertTrue(toward > 2 && aside < 0.7 && tree.body.turnedOver() > 60, "tree did not fall towards the notch: " + toward + ", aside " + aside);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void fellsNorth(final GameTestHelper h) {
        fell(h, Direction.NORTH);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void fellsSouth(final GameTestHelper h) {
        fell(h, Direction.SOUTH);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void fellsWest(final GameTestHelper h) {
        fell(h, Direction.WEST);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void fellsEast(final GameTestHelper h) {
        fell(h, Direction.EAST);
    }

    /** A thick 2x2 trunk only falls once all four logs are cut half through. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void thickTrunk(final GameTestHelper h) {
        floor(h);
        for (final BlockPos p : BlockPos.betweenClosed(5, 1, 5, 6, 8, 6)) {
            h.setBlock(p, Blocks.DARK_OAK_LOG);
        }
        final FakePlayer player = player(h, GameType.SURVIVAL);
        trace(h, "thick", Direction.NORTH, 23, 131);
        final BlockPos[] trunk = {new BlockPos(5, 2, 5), new BlockPos(6, 2, 5), new BlockPos(5, 2, 6), new BlockPos(6, 2, 6)};
        for (int i = 0; i < 4; i++) {
            final int n = i;
            h.runAtTickTime(5 + 5 * i, () -> {
                h.assertTrue(structures(h).isEmpty(), "fell after " + n + " logs");
                hit(h, player, h.absolutePos(trunk[n]), Direction.NORTH);
                hit(h, player, h.absolutePos(trunk[n]), Direction.NORTH);
            });
        }
        h.runAtTickTime(28, () -> h.assertTrue(structures(h).size() == 1, "thick trunk did not come loose"));
        h.runAtTickTime(140, () -> {
            final Vector3d top = structures(h).getFirst().body.rotation.transform(new Vector3d(0, 1, 0));
            WorldPhysics.LOGGER.info("TEST thick trunk points {}", top);
            h.assertTrue(-top.z > 0.7, "thick trunk did not fall towards the notch: " + top);
            h.succeed();
        });
    }

    /** Notched from several sides a tree keeps standing until a player walks into it, and falls the way it is pushed. */
    private static void bump(final GameTestHelper h, final Direction push, final Direction... sides) {
        floor(h);
        for (int y = 1; y <= 6; y++) {
            h.setBlock(6, y, 6, Blocks.BIRCH_LOG);
        }
        h.setBlock(6, 7, 6, Blocks.BIRCH_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 1));
        final BlockPos cut = new BlockPos(6, 2, 6);
        final FakePlayer player = player(h, GameType.SURVIVAL);
        for (final Direction side : sides) {
            hit(h, player, h.absolutePos(cut), side);
        }
        final CollapseManager manager = new CollapseManager();
        final Vec3 feet = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(6, 1, 6)));
        final var packet = new Bumping.Bump(h.absolutePos(cut), (float) Math.atan2(push.getStepZ(), push.getStepX()));
        h.runAtTickTime(20, () -> {
            h.assertTrue(structures(h).isEmpty(), "fell without being touched");
            h.assertTrue(items(h, Chopping.PIECES.get("birch_log")) == sides.length, "wrong number of quarters");
            // too far away to touch it
            player.setPos(feet.add(-3 * push.getStepX(), 0, -3 * push.getStepZ()));
            Bumping.receive(player, packet, manager);
            h.assertTrue(structures(h).isEmpty(), "fell although nobody touched it");
            // standing right in front of it
            player.setPos(feet.add(-0.81 * push.getStepX(), 0, -0.81 * push.getStepZ()));
            Bumping.receive(player, packet, manager);
        });
        h.runAtTickTime(22, () -> {
            h.assertTrue(structures(h).size() == 1, "did not come loose when bumped");
            h.assertBlockPresent(Chopping.NOTCHED.get("birch_log"), cut);
        });
        trace(h, "bump " + push + " of " + List.of(sides), push, 22, 112);
        h.runAtTickTime(115, () -> {
            final Vector3d top = structures(h).getFirst().body.rotation.transform(new Vector3d(0, 1, 0));
            h.assertTrue(top.dot(push.getStepX(), 0, push.getStepZ()) > 0.7, "did not fall where it was pushed: " + top);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpOverNotch(final GameTestHelper h) {
        bump(h, Direction.NORTH, Direction.NORTH, Direction.SOUTH);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpAlongRidge(final GameTestHelper h) {
        bump(h, Direction.EAST, Direction.NORTH, Direction.SOUTH);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpAgainstWood(final GameTestHelper h) {
        bump(h, Direction.SOUTH, Direction.NORTH, Direction.EAST);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpPencil(final GameTestHelper h) {
        bump(h, Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    }

    /** Chopping on instead of pushing: the last hit takes the rest away and the tree goes down on that side. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void lastHitDecides(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 6; y++) {
            h.setBlock(6, y, 6, Blocks.BIRCH_LOG);
        }
        final BlockPos cut = new BlockPos(6, 2, 6);
        final FakePlayer player = player(h, GameType.SURVIVAL);
        for (final Direction side : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.EAST}) {
            hit(h, player, h.absolutePos(cut), side);
        }
        trace(h, "last hit", Direction.EAST, 3, 93);
        h.runAtTickTime(100, () -> {
            h.assertBlockPresent(Blocks.AIR, cut);
            h.assertTrue(items(h, Chopping.PIECES.get("birch_log")) == 4, "wrong number of quarters");
            final Vector3d top = structures(h).getFirst().body.rotation.transform(new Vector3d(0, 1, 0));
            h.assertTrue(top.x > 0.7, "did not fall towards the last hit: " + top);
            h.succeed();
        });
    }
    /** One cut is enough to bump a tree over, in either direction. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpSingleNotch(final GameTestHelper h) {
        bump(h, Direction.NORTH, Direction.NORTH);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 150, environment = "worldphysics:fell", skyAccess = true)
    public void bumpSingleNotchBackwards(final GameTestHelper h) {
        bump(h, Direction.EAST, Direction.WEST);
    }

    /** A pillar of any material, bumped by a player flying ten blocks above the cut. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:fell", skyAccess = true)
    public void bumpStonePillarHighUp(final GameTestHelper h) {
        floor(h);
        for (int y = 1; y <= 14; y++) {
            h.setBlock(6, y, 6, Blocks.STONE_BRICKS);
        }
        h.setBlock(6, 6, 6, Blocks.DIAMOND_BLOCK);
        final FakePlayer player = player(h, GameType.CREATIVE);
        final BlockPos cut = h.absolutePos(new BlockPos(6, 2, 6));
        final BlockPos carried = h.absolutePos(new BlockPos(6, 13, 6));
        hit(h, player, cut, Direction.SOUTH);
        h.runAtTickTime(5, () -> {
            h.assertTrue(h.getLevel().getBlockState(cut).getBlock() instanceof SlantedBlock, "no notch");
            final Vec3 feet = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(6, 12, 6)));
            player.setPos(feet.add(0, 0, -0.81));
            h.assertTrue(cut.equals(Bumping.findNotch(h.getLevel(), player.getBoundingBox(), new Vector3d(0, 0, 1), null)), "notch not found from above");
            Bumping.receive(player, new Bumping.Bump(cut, (float) (Math.PI / 2)), new CollapseManager());
        });
        trace(h, "stone pillar", Direction.SOUTH, 6, 60);
        h.runAtTickTime(46, () -> {
            // It hits the wall around the test and may break there, so what counts is where the blocks went.
            double way = 0;
            int blocks = 0;
            for (final FallingStructure s : structures(h)) {
                way += s.states.length * (s.getZ() - cut.getZ() - 0.5);
                blocks += s.states.length;
            }
            WorldPhysics.LOGGER.info("TEST pillar: {} blocks in {} parts, {} towards the push", blocks, structures(h).size(), way / blocks);
            h.assertTrue(blocks > 10 && way / blocks > 1.5, "pillar did not fall: " + way / blocks);
            h.succeed();
        });
    }

    private static int pieces(final GameTestHelper h, final Item whole) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, h.getBounds().inflate(6)).stream().map(ItemEntity::getItem)
                .filter(s -> s.is(SlantedBlocks.PIECE) && SlantedBlocks.whole(s) == whole).mapToInt(ItemStack::getCount).sum();
    }

    /** Every full block can be cut; what it drops still adds up to what it always dropped. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void everyFullBlock(final GameTestHelper h) {
        floor(h);
        final Block[] blocks = {Blocks.STONE, Blocks.GRASS_BLOCK, Blocks.OAK_PLANKS, Blocks.DIAMOND_ORE, Blocks.SAND, Blocks.CHEST, Blocks.CLAY, Blocks.GLASS, Blocks.OBSIDIAN};
        final FakePlayer player = player(h, GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        for (int i = 0; i < blocks.length; i++) {
            h.setBlock(i + 2, 1, 6, blocks[i]);
        }
        for (int i = 0; i < blocks.length; i++) {
            final BlockPos pos = new BlockPos(i + 2, 1, 6);
            final boolean cuts = blocks[i] != Blocks.SAND && blocks[i] != Blocks.CHEST;
            final float whole = blocks[i].defaultBlockState().getDestroyProgress(player, h.getLevel(), h.absolutePos(pos));
            hit(h, player, h.absolutePos(pos), Direction.NORTH);
            h.assertTrue(h.getBlockState(pos).getBlock() instanceof SlantedBlock == cuts, blocks[i] + " became " + h.getBlockState(pos));
            if (cuts) {
                h.assertTrue(SlantedBlock.source(h.getLevel(), h.absolutePos(pos)).is(blocks[i]), "source of " + blocks[i]);
                final float later = h.getBlockState(pos).getDestroyProgress(player, h.getLevel(), h.absolutePos(pos));
                h.assertTrue(Math.abs(later - whole) < 1.0E-6, blocks[i] + " speed changed from " + whole + " to " + later);
                // survives saving and loading
                final var saved = h.getLevel().getBlockEntity(h.absolutePos(pos)).saveWithFullMetadata(h.getLevel().registryAccess());
                final var loaded = (SlantedBlockEntity) net.minecraft.world.level.block.entity.BlockEntity.loadStatic(h.absolutePos(pos), h.getBlockState(pos), saved, h.getLevel().registryAccess());
                h.assertTrue(loaded.source().is(blocks[i]), "saved source of " + blocks[i]);
                for (final Direction side : new Direction[]{Direction.SOUTH, Direction.EAST, Direction.EAST}) {
                    hit(h, player, h.absolutePos(pos), side);
                }
            }
            h.assertBlockPresent(Blocks.AIR, pos);
        }
        h.runAtTickTime(5, () -> {
            h.assertTrue(pieces(h, Items.COBBLESTONE) == 4 && items(h, Items.COBBLESTONE) == 0, "stone: " + pieces(h, Items.COBBLESTONE));
            h.assertTrue(pieces(h, Items.DIRT) == 4, "grass: " + pieces(h, Items.DIRT));
            h.assertTrue(pieces(h, Items.OAK_PLANKS) == 4, "planks");
            h.assertTrue(items(h, Items.DIAMOND) == 1 && pieces(h, Items.DIAMOND_ORE) == 0, "ore: " + items(h, Items.DIAMOND));
            h.assertTrue(items(h, Items.SAND) == 1 && items(h, Items.CHEST) == 1, "sand or chest");
            h.assertTrue(items(h, Items.CLAY_BALL) == 4, "clay: " + items(h, Items.CLAY_BALL));
            h.assertTrue(pieces(h, Items.GLASS) == 0 && pieces(h, Items.OBSIDIAN) == 0 && items(h, Items.OBSIDIAN) == 0, "glass or obsidian");
            final ItemStack piece = SlantedBlocks.piece(Items.COBBLESTONE);
            final ItemStack other = SlantedBlocks.piece(Items.DIRT);
            for (final ItemStack last : new ItemStack[]{piece, other}) {
                final var input = CraftingInput.of(2, 2, List.of(piece, piece, piece, last));
                final ItemStack made = h.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel())
                        .map(r -> r.value().assemble(input)).orElse(ItemStack.EMPTY);
                h.assertTrue(last == piece ? made.is(Items.COBBLESTONE) && made.getCount() == 1 : made.isEmpty(), "crafted " + made);
            }
            h.succeed();
        });
    }

    /** Explosions and sneaking give back exactly what is left, and a structure keeps its cut blocks when it falls. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void cutBlocksKeepTheirIdentity(final GameTestHelper h) {
        floor(h);
        final FakePlayer player = player(h, GameType.SURVIVAL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        final BlockPos bricks = new BlockPos(2, 1, 2);
        h.setBlock(bricks, Blocks.BRICKS);
        hit(h, player, h.absolutePos(bricks), Direction.NORTH);
        final FakePlayer sneaking = player(h, GameType.SURVIVAL);
        sneaking.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        sneaking.setShiftKeyDown(true);
        hit(h, sneaking, h.absolutePos(bricks), Direction.NORTH);
        for (int y = 1; y <= 3; y++) {
            h.setBlock(7, y, 7, Blocks.STONE);
        }
        h.setBlock(7, 3, 7, Blocks.GOLD_BLOCK);
        hit(h, player, h.absolutePos(new BlockPos(7, 3, 7)), Direction.NORTH);
        h.runAtTickTime(5, () -> h.setBlock(7, 1, 7, Blocks.AIR));
        h.runAtTickTime(12, () -> {
            h.assertTrue(pieces(h, Items.BRICKS) == 4, "bricks: " + pieces(h, Items.BRICKS));
            int gold = 0;
            for (final BlockState source : structures(h).getFirst().sources) {
                gold += source != null && source.is(Blocks.GOLD_BLOCK) ? 1 : 0;
            }
            h.assertTrue(gold == 1, "the cut gold block got lost");
            h.succeed();
        });
    }
    /** Four quarters per log, no matter how it is taken apart; sneaking breaks it whole; creative drops nothing. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60)
    public void amountOfWoodStaysTheSame(final GameTestHelper h) {
        floor(h);
        final BlockPos a = new BlockPos(3, 1, 3);
        final BlockPos b = new BlockPos(9, 1, 3);
        final BlockPos c = new BlockPos(3, 1, 9);
        final BlockPos d = new BlockPos(9, 1, 9);
        h.setBlock(a, Blocks.BIRCH_LOG);
        h.setBlock(b, Blocks.SPRUCE_LOG);
        h.setBlock(c, Blocks.CHERRY_LOG);
        h.setBlock(d, Blocks.JUNGLE_LOG);
        final FakePlayer player = player(h, GameType.SURVIVAL);
        final FakePlayer sneaking = player(h, GameType.SURVIVAL);
        sneaking.setShiftKeyDown(true);
        final FakePlayer creative = player(h, GameType.CREATIVE);
        // a quarter takes a quarter of the time
        final BlockState log = Blocks.BIRCH_LOG.defaultBlockState();
        final float ratio = log.getDestroyProgress(player, h.getLevel(), h.absolutePos(a)) / log.getDestroyProgress(sneaking, h.getLevel(), h.absolutePos(a));
        h.assertTrue(Math.abs(ratio - 4) < 0.01, "speed ratio " + ratio);
        for (int i = 0; i < 4; i++) {
            hit(h, player, h.absolutePos(a), Direction.NORTH);
            hit(h, creative, h.absolutePos(d), Direction.NORTH);
        }
        hit(h, sneaking, h.absolutePos(b), Direction.NORTH);
        hit(h, player, h.absolutePos(c), Direction.EAST);
        hit(h, sneaking, h.absolutePos(c), Direction.EAST);
        h.runAtTickTime(5, () -> {
            for (final BlockPos p : new BlockPos[]{a, b, c, d}) {
                h.assertBlockPresent(Blocks.AIR, p);
            }
            h.assertTrue(items(h, Chopping.PIECES.get("birch_log")) == 4 && items(h, Items.BIRCH_LOG) == 0, "birch");
            h.assertTrue(items(h, Items.SPRUCE_LOG) == 1 && items(h, Chopping.PIECES.get("spruce_log")) == 0, "sneaking");
            h.assertTrue(items(h, Chopping.PIECES.get("cherry_log")) == 4, "notched log broken whole");
            h.assertTrue(items(h, Chopping.PIECES.get("jungle_log")) == 0 && items(h, Items.JUNGLE_LOG) == 0, "creative");
            h.succeed();
        });
    }

    /** A log that already lies around as a physics structure can be chopped too, and its wood lands next to it. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100)
    public void fallenLogCanBeChopped(final GameTestHelper h) {
        floor(h);
        h.setBlock(5, 1, 6, Blocks.STONE);
        for (int x = 5; x <= 8; x++) {
            h.setBlock(x, 2, 6, Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        }
        h.runAtTickTime(5, () -> h.setBlock(5, 1, 6, Blocks.AIR));
        final FakePlayer player = player(h, GameType.SURVIVAL);
        h.runAtTickTime(40, () -> {
            final FallingStructure fallen = structures(h).getFirst();
            final int log = 0;
            // hit on the end of the log while standing south of it
            final Vec3 eye = fallen.toWorld(new Vec3(fallen.cells[0] - 0.5, fallen.cells[1] + 0.5, fallen.cells[2] + 2.5));
            player.setPos(eye.x, eye.y - player.getEyeHeight(), eye.z);
            Hitting.breakBlock(h.getLevel(), player, fallen, log, Direction.WEST);
            final BlockState state = fallen.states[log];
            h.assertTrue(state.getBlock() instanceof NotchedLogBlock && state.getValue(NotchedLogBlock.FRONT) == Direction.SOUTH, "wrong cut " + state);
            Hitting.breakBlock(h.getLevel(), player, fallen, log, Direction.SOUTH);
        });
        h.runAtTickTime(50, () -> {
            final int found = items(h, Chopping.PIECES.get("oak_log"));
            h.assertTrue(found == 2, "expected 2 quarters near the log, found " + found);
            h.assertTrue(structures(h).size() == 1, "structures " + structures(h).size());
            h.succeed();
        });
    }

    /** A quarter of a log burns a quarter as long as a log, which is 300 ticks. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 120)
    public void fuel(final GameTestHelper h) {
        final BlockPos pos = new BlockPos(6, 1, 6);
        h.setBlock(pos.below(), Blocks.BEDROCK);
        h.setBlock(pos, Blocks.FURNACE);
        final var furnace = h.getBlockEntity(pos, net.minecraft.world.level.block.entity.FurnaceBlockEntity.class);
        furnace.setItem(0, new ItemStack(Items.COBBLESTONE, 4));
        furnace.setItem(1, new ItemStack(Chopping.PIECES.get("oak_log")));
        final var lit = net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;
        h.runAtTickTime(70, () -> h.assertTrue(h.getBlockState(pos).getValue(lit), "went out too early"));
        h.runAtTickTime(85, () -> {
            h.assertTrue(!h.getBlockState(pos).getValue(lit), "still burns");
            h.succeed();
        });
    }

    /** What really arrives from a player: the side comes from the message, creative players break at once. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 20)
    public void hitMessage(final GameTestHelper h) {
        final FakePlayer player = player(h, GameType.CREATIVE);
        final BlockPos pos = new BlockPos(6, 1, 6), at = h.absolutePos(pos);
        player.setPos(Vec3.atBottomCenterOf(at.north(2)));
        h.setBlock(pos, Blocks.OAK_LOG);
        for (final Direction side : new Direction[]{Direction.EAST, Direction.EAST}) {
            player.gameMode.handleBlockBreakAction(at, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, side, h.getLevel().getMaxY(), 0);
        }
        final BlockState state = h.getBlockState(pos);
        h.assertTrue(state.getBlock() instanceof NotchedLogBlock && state.getValue(NotchedLogBlock.FRONT) == Direction.EAST && state.getValue(NotchedLogBlock.CUTS) == 2, "log " + state);
        player.setShiftKeyDown(true);
        player.gameMode.handleBlockBreakAction(at, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.EAST, h.getLevel().getMaxY(), 0);
        h.assertBlockPresent(Blocks.AIR, pos);
        h.succeed();
    }

    /** Shapes hold the right amount of wood in every orientation, and every kind has its recipe. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 40)
    public void shapesAndRecipes(final GameTestHelper h) {
        final Item[] whole = {Items.OAK_LOG, Items.SPRUCE_LOG, Items.BIRCH_LOG, Items.JUNGLE_LOG, Items.ACACIA_LOG, Items.DARK_OAK_LOG,
                Items.MANGROVE_LOG, Items.CHERRY_LOG, Items.PALE_OAK_LOG,
                //#if >=26.3
                Items.POPLAR_LOG,
                //#endif
                Items.CRIMSON_STEM, Items.WARPED_STEM};
        int i = 0;
        for (final String name : Chopping.PIECES.keySet()) {
            final ItemStack piece = new ItemStack(Chopping.PIECES.get(name));
            final var input = CraftingInput.of(2, 2, List.of(piece, piece, piece, piece));
            final ItemStack made = h.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel())
                    .map(r -> r.value().assemble(input)).orElse(ItemStack.EMPTY);
            h.assertTrue(made.is(whole[i]) && made.getCount() == 1, name + " crafts " + made);
            //#if >=26.3
            h.assertTrue(piece.has(net.minecraft.core.component.DataComponents.COOKING_FUEL) == name.endsWith("_log"), name + " as fuel");
            //#else
            //$$ h.assertTrue(h.getLevel().fuelValues().burnDuration(piece) == (name.endsWith("_log") ? 75 : 0), name + " as fuel");
            //#endif
            i++;
            for (final BlockState state : Chopping.NOTCHED.get(name).getStateDefinition().getPossibleStates()) {
                h.assertTrue(state.is(net.minecraft.tags.BlockTags.LOGS) && state.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE), name + " tags");
                if (state.getValue(NotchedLogBlock.FRONT).getAxis() == state.getValue(NotchedLogBlock.AXIS)) {
                    continue;
                }
                double volume = 0;
                final Vector3d center = new Vector3d();
                for (final AABB box : state.getShape(h.getLevel(), BlockPos.ZERO).toAabbs()) {
                    final double part = box.getXsize() * box.getYsize() * box.getZsize();
                    volume += part;
                    center.add(new Vector3d(box.getCenter().x - 0.5, box.getCenter().y - 0.5, box.getCenter().z - 0.5).mul(part));
                }
                final boolean oneSide = state.getValue(NotchedLogBlock.CUTS) <= 3;
                h.assertTrue(oneSide ? Math.abs(volume - (1 - NotchedLogBlock.total(state) / 4.0)) < 0.001 : volume > 0.2 && volume < 0.65, state + " volume " + volume);
                h.assertTrue(NotchedLogBlock.weakened(state) == !oneSide, state + " balance");
                final Direction front = state.getValue(NotchedLogBlock.FRONT);
                final Direction up = NotchedLogBlock.up(state);
                h.assertTrue(up.getAxis() == state.getValue(NotchedLogBlock.AXIS)
                        && (!oneSide || center.dot(front.getStepX(), front.getStepY(), front.getStepZ()) < 0)
                        && center.dot(up.getStepX(), up.getStepY(), up.getStepZ()) < 0, state + " wood on the wrong side");
            }
        }
        h.succeed();
    }
}
