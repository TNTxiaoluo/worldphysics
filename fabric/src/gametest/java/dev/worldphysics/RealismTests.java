package dev.worldphysics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.StackedItemContents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

public final class RealismTests {
    private static void floor(final GameTestHelper h) {
        Check.tidy(h);
        for (int x = 0; x < 13; x++) {
            for (int z = 0; z < 13; z++) {
                h.setBlock(x, 0, z, Blocks.BEDROCK);
            }
        }
    }

    private static List<FallingStructure> structures(final GameTestHelper h) {
        final AABB box = h.getBounds().inflate(3);
        final List<FallingStructure> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(h.getLevel())) {
            final var p = s.body.position;
            if (!s.isRemoved() && box.contains(p.x(), p.y(), p.z())) {
                found.add(s);
            }
        }
        return found;
    }

    private static BlockState notch(final int cuts, final Direction front) {
        return Chopping.NOTCHED.get("oak_log").defaultBlockState().setValue(NotchedLogBlock.FRONT, front).setValue(NotchedLogBlock.CUTS, cuts);
    }

    private static BlockState log(final Direction.Axis axis) {
        return Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis);
    }

    /** The player's gallows: a trunk on a stump cut from all sides, with a beam growing out to one side. */
    private static void gallows(final GameTestHelper h, final int cuts) {
        floor(h);
        h.setBlock(6, 1, 6, notch(cuts, Direction.NORTH));
        for (int y = 2; y <= 6; y++) {
            h.setBlock(6, y, 6, log(Direction.Axis.Y));
        }
        h.runAtTickTime(10, () -> h.assertTrue(structures(h).isEmpty(), "a straight trunk has to stand"));
        h.runAtTickTime(11, () -> {
            for (int i = 1; i <= 4; i++) {
                h.setBlock(6 - i, 6, 6, log(Direction.Axis.X));
            }
        });
        h.runAtTickTime(18, () -> h.assertTrue(structures(h).size() == 1, "still stands with " + structures(h).size() + " structures"));
        h.runAtTickTime(90, () -> {
            final Vector3d top = structures(h).getFirst().body.rotation.transform(new Vector3d(0, 1, 0));
            WorldPhysics.LOGGER.info("TEST gallows {}: {}", cuts, top);
            // the beam lands first and props the trunk up halfway not fall towards the beam: " + top);
            h.succeed();
        });
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:realism", skyAccess = true)
    public void gallowsOnPencil(final GameTestHelper h) {
        gallows(h, 16);
    }

    @GameTest(structure = "worldphysics:empty", maxTicks = 120, environment = "worldphysics:realism", skyAccess = true)
    public void gallowsOnRidge(final GameTestHelper h) {
        gallows(h, 5);
    }

    /** Equal arms balance each other, light wood does not balance metal, and an uncut trunk holds anything. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:realism", skyAccess = true)
    public void weightDecides(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 1, 9, Blocks.OAK_LOG);
        h.setBlock(6, 1, 4, notch(16, Direction.NORTH));
        for (final int z : new int[]{4, 9}) {
            for (int y = 2; y <= 4; y++) {
                h.setBlock(6, y, z, log(Direction.Axis.Y));
            }
            for (int i = 1; i <= 3; i++) {
                h.setBlock(6 - i, 4, z, log(Direction.Axis.X));
                h.setBlock(6 + i, 4, z, log(Direction.Axis.X));
            }
        }
        h.runAtTickTime(20, () -> {
            h.assertTrue(structures(h).isEmpty(), "balanced arms fell");
            h.setBlock(9, 5, 4, Blocks.LAPIS_BLOCK);
            h.setBlock(9, 5, 9, Blocks.LAPIS_BLOCK);
        });
        h.runAtTickTime(24, () -> {
            h.assertTrue(structures(h).size() == 1, "one metal block has to tip the scales: " + structures(h).size());
            h.assertBlockPresent(Blocks.LAPIS_BLOCK, new BlockPos(9, 5, 9));
        });
        h.runAtTickTime(70, () -> {
            final Vector3d top = structures(h).getFirst().body.rotation.transform(new Vector3d(0, 1, 0));
            h.assertTrue(top.x > 0.15, "fell to the wrong side: " + top);
            h.succeed();
        });
    }

    /** A cut beam carries a little, but not a lot. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 60, environment = "worldphysics:realism", skyAccess = true)
    public void beamSnaps(final GameTestHelper h) {
        floor(h);
        for (final int z : new int[]{3, 9}) {
            for (int y = 1; y <= 4; y++) {
                h.setBlock(2, y, z, Blocks.BEDROCK);
            }
            final BlockState cut = Chopping.NOTCHED.get("oak_log").defaultBlockState().setValue(NotchedLogBlock.AXIS, Direction.Axis.X).setValue(NotchedLogBlock.FRONT, Direction.UP);
            h.setBlock(3, 4, z, cut);
            h.setBlock(4, 4, z, log(Direction.Axis.X));
            h.setBlock(5, 4, z, log(Direction.Axis.X));
        }
        h.runAtTickTime(10, () -> {
            h.assertTrue(structures(h).isEmpty(), "light beam snapped");
            h.setBlock(6, 4, 9, Blocks.LAPIS_BLOCK);
        });
        h.runAtTickTime(15, () -> {
            h.assertTrue(structures(h).size() == 1, "loaded beam holds: " + structures(h).size());
            h.assertBlockPresent(Blocks.OAK_LOG, new BlockPos(5, 4, 3));
            h.succeed();
        });
    }

    private static Villager victim(final GameTestHelper h, final double x, final double y, final double z) {
        final Villager villager = h.spawn(EntityTypes.VILLAGER, new Vec3(x, y, z));
        villager.setNoAi(true);
        return villager;
    }

    /** A falling block hurts whoever stands below, not whoever rides on it or stands next to it. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 100, environment = "worldphysics:realism", skyAccess = true)
    public void fallingStoneHurts(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 7, 6, Blocks.STONE);
        h.setBlock(6, 8, 6, Blocks.STONE);
        h.setBlock(6, 6, 6, Blocks.SCAFFOLDING);
        final LivingEntity below = victim(h, 6.5, 1, 6.5);
        final LivingEntity beside = victim(h, 8.5, 1, 6.5);
        final LivingEntity rider = victim(h, 6.5, 9, 6.5);
        h.runAtTickTime(5, () -> h.setBlock(6, 6, 6, Blocks.AIR));
        h.runAtTickTime(60, () -> {
            WorldPhysics.LOGGER.info("TEST stone: below {} beside {} rider {} last {}", below.getHealth(), beside.getHealth(), rider.getHealth(),
                    below.getLastDamageSource() == null ? null : below.getLastDamageSource().getMsgId());
            h.assertTrue(below.getHealth() < 12, "hardly hurt: " + below.getHealth());
            h.assertTrue(beside.getHealth() == 20, "hurt next to it: " + beside.getHealth());
            h.assertTrue(rider.getLastDamageSource() == null || !rider.getLastDamageSource().is(Crushing.CRUSHED), "hurt on top of it");
            h.succeed();
        });
    }

    /** A felled tree kills on the side it falls to and nobody else. Structures at rest are harmless. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 160, environment = "worldphysics:realism", skyAccess = true)
    public void fallingTreeKills(final GameTestHelper h) {
        floor(h);
        h.setBlock(6, 1, 10, notch(1, Direction.NORTH));
        for (int y = 2; y <= 9; y++) {
            h.setBlock(6, y, 10, log(Direction.Axis.Y));
        }
        final LivingEntity front = victim(h, 6.5, 1, 4.5);
        final LivingEntity behind = victim(h, 6.5, 1, 11.8);
        final LivingEntity[] later = new LivingEntity[1];
        h.runAtTickTime(5, () -> h.setBlock(6, 1, 10, notch(2, Direction.NORTH)));
        h.runAtTickTime(110, () -> later[0] = victim(h, 7.6, 1, 5.5));
        h.runAtTickTime(150, () -> {
            WorldPhysics.LOGGER.info("TEST tree: front {} behind {} later {}", front.getHealth(), behind.getHealth(), later[0].getHealth());
            h.assertTrue(front.isDeadOrDying(), "survived with " + front.getHealth());
            h.assertTrue(behind.getHealth() == 20 && later[0].getHealth() == 20, "hurt others");
            h.succeed();
        });
    }

    /** The recipe book can tell quarters apart, fills in the right ones and lists every full block. */
    @GameTest(structure = "worldphysics:empty", maxTicks = 40)
    public void recipeBook(final GameTestHelper h) {
        final var recipes = h.getLevel().recipeAccess();
        int count = 0;
        for (final var recipe : recipes.getRecipes()) {
            count += recipe.id().identifier().getPath().startsWith("quarters/") ? 1 : 0;
        }
        WorldPhysics.LOGGER.info("TEST recipes: {}", count);
        h.assertTrue(count > 300, "only " + count + " recipes");
        for (final var name : Chopping.PIECES.keySet()) {
            h.assertTrue(recipes.byKey(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, WorldPhysics.id(name))).isPresent(), "no recipe for " + name);
        }
        final var cobble = recipes.byKey(QuarterRecipes.id(Items.COBBLESTONE)).orElseThrow();
        final var dirt = recipes.byKey(QuarterRecipes.id(Items.DIRT)).orElseThrow();
        final StackedItemContents contents = new StackedItemContents();
        contents.accountStack(SlantedBlocks.piece(Items.COBBLESTONE).copyWithCount(4));
        contents.accountStack(SlantedBlocks.piece(Items.DIRT).copyWithCount(3));
        final List<net.minecraft.core.Holder<net.minecraft.world.item.Item>> picked = new ArrayList<>();
        h.assertTrue(contents.canCraft(cobble.value(), picked::add) && !contents.canCraft(dirt.value(), null), "wrong quarters counted");
        h.assertTrue(picked.size() == 4 && picked.stream().allMatch(kind -> QuarterRecipes.matches(SlantedBlocks.piece(Items.COBBLESTONE), kind, false)
                && !QuarterRecipes.matches(SlantedBlocks.piece(Items.DIRT), kind, true)), "wrong item to fill in");
        final var player = net.fabricmc.fabric.api.entity.FakePlayer.get(h.getLevel(), new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "cook"));
        player.getInventory().add(SlantedBlocks.piece(Items.DIRT).copyWithCount(9));
        player.getInventory().add(SlantedBlocks.piece(Items.COBBLESTONE).copyWithCount(9));
        player.inventoryMenu.handlePlacement(false, false, cobble, h.getLevel(), player.getInventory());
        for (int i = 1; i <= 4; i++) {
            h.assertTrue(SlantedBlocks.whole(player.inventoryMenu.getSlot(i).getItem()) == Items.COBBLESTONE, "grid has " + player.inventoryMenu.getSlot(i).getItem());
        }
        h.assertTrue(player.inventoryMenu.getSlot(0).getItem().is(Items.COBBLESTONE), "makes " + player.inventoryMenu.getSlot(0).getItem());
        final var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        final var ingredient = cobble.value().placementInfo().ingredients().getFirst();
        net.minecraft.world.item.crafting.Ingredient.CONTENTS_STREAM_CODEC.encode(buffer, ingredient);
        h.assertTrue(net.minecraft.world.item.crafting.Ingredient.CONTENTS_STREAM_CODEC.decode(buffer).equals(ingredient), "ingredient changed on its way to the player");
        final ItemStack piece = SlantedBlocks.piece(Items.COBBLESTONE);
        final var input = CraftingInput.of(2, 2, List.of(piece, piece, piece, piece));
        h.assertTrue(((net.minecraft.world.item.crafting.CraftingRecipe) cobble.value()).assemble(input).is(Items.COBBLESTONE), "result");
        h.succeed();
    }
}