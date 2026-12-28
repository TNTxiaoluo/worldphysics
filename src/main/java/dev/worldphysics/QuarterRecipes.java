package dev.worldphysics;

import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.EmptyBlockGetter;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.ArrayList;
import java.util.List;

/** Shows "four quarters make a block" in the recipe book, for the blocks of all mods. */
final class QuarterRecipes {
    private QuarterRecipes() {
    }

    static ResourceLocation id(final Item whole) {
        final ResourceLocation item = BuiltInRegistries.ITEM.getKey(whole);
        return ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "quarters/" + item.getNamespace() + "/" + item.getPath());
    }

    static void onReload(final AddReloadListenerEvent event) {
        final RecipeManager manager = event.getServerResources().getRecipeManager();
        // Runs after the recipes themselves were loaded.
        event.addListener((ResourceManagerReloadListener) resources -> addTo(manager));
    }

    private static void addTo(final RecipeManager manager) {
        final List<RecipeHolder<?>> all = new ArrayList<>(manager.getRecipes());
        for (final Item item : BuiltInRegistries.ITEM) {
            if (item instanceof final BlockItem block && isFull(block)) {
                final Ingredient quarter = DataComponentIngredient.of(false, SlantedBlocks.OF, item, SlantedBlocks.PIECE.get());
                all.add(new RecipeHolder<>(id(item), new ShapelessRecipe("", CraftingBookCategory.BUILDING, new ItemStack(item), NonNullList.of(Ingredient.EMPTY, quarter, quarter, quarter, quarter))));
            }
        }
        manager.replaceRecipes(all);
    }

    private static boolean isFull(final BlockItem item) {
        try {
            return SlantedBlock.couldBe(item.getBlock().defaultBlockState(), EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (final RuntimeException e) {
            return false; // some blocks only know their shape inside a world
        }
    }

    /** Whoever has a quarter knows what to do with it. */
    static void onPlayerTick(final PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof final ServerPlayer player) || player.tickCount % 20 != 0) {
            return;
        }
        final List<RecipeHolder<?>> learned = new ArrayList<>();
        for (final ItemStack stack : player.getInventory().items) {
            final ResourceLocation id;
            if (stack.is(SlantedBlocks.PIECE.get())) {
                id = id(SlantedBlocks.whole(stack));
            } else if (Chopping.PIECES.values().stream().anyMatch(stack::is)) {
                id = BuiltInRegistries.ITEM.getKey(stack.getItem()).withPath(path -> path.substring("quarter_".length()));
            } else {
                continue;
            }
            if (!player.getRecipeBook().contains(id)) {
                player.server.getRecipeManager().byKey(id).ifPresent(learned::add);
            }
        }
        if (!learned.isEmpty()) {
            player.awardRecipes(learned);
        }
    }
}
