package dev.worldphysics;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

/** Registrations for cutting blocks other than logs: one block and one item stand in for all of them. */
final class SlantedBlocks {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(WorldPhysics.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(WorldPhysics.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, WorldPhysics.MOD_ID);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, WorldPhysics.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, WorldPhysics.MOD_ID);

    static final DeferredBlock<SlantedBlock> BLOCK = BLOCKS.register("slanted_block", SlantedBlock::new);
    static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SlantedBlockEntity>> ENTITY = ENTITIES.register("slanted_block",
            () -> BlockEntityType.Builder.of(SlantedBlockEntity::new, BLOCK.get()).build(null));
    static final DeferredHolder<DataComponentType<?>, DataComponentType<Item>> OF = COMPONENTS.registerComponentType("quarter_of",
            b -> b.persistent(BuiltInRegistries.ITEM.byNameCodec()).networkSynchronized(ByteBufCodecs.registry(Registries.ITEM)));
    static final DeferredItem<Item> PIECE = ITEMS.registerItem("quarter_block", Quarter::new);
    static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<Recipe>> RECIPE = RECIPES.register("quarter_block",
            () -> new SimpleCraftingRecipeSerializer<>(Recipe::new));

    private SlantedBlocks() {
    }

    static void init(final IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        COMPONENTS.register(modBus);
        RECIPES.register(modBus);
    }

    /** @return a quarter of what a block drops, or nothing unless it drops exactly one whole block */
    static ItemStack pieceOf(final List<ItemStack> drops) {
        if (drops.size() != 1 || drops.getFirst().getCount() != 1 || !(drops.getFirst().getItem() instanceof BlockItem)
                || !drops.getFirst().getComponentsPatch().isEmpty()) {
            return ItemStack.EMPTY;
        }
        return piece(drops.getFirst().getItem());
    }

    static ItemStack piece(final Item whole) {
        final ItemStack stack = new ItemStack(PIECE.get());
        stack.set(OF.get(), whole);
        return stack;
    }

    static Item whole(final ItemStack piece) {
        return piece.getOrDefault(OF.get(), Items.STONE);
    }

    private static final class Quarter extends Item {
        Quarter(final Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResult useOn(final UseOnContext context) {
            return Placing.use(context, whole(context.getItemInHand()));
        }

        @Override
        public Component getName(final ItemStack stack) {
            return Component.translatable(this.getDescriptionId(stack), whole(stack).getDescription());
        }
    }

    /** Four quarters of the same block, in any arrangement. */
    static final class Recipe extends CustomRecipe {
        Recipe(final CraftingBookCategory category) {
            super(category);
        }

        @Override
        public boolean matches(final CraftingInput input, final Level level) {
            Item whole = null;
            int count = 0;
            for (final ItemStack stack : input.items()) {
                if (stack.isEmpty()) {
                    continue;
                }
                if (!stack.is(PIECE.get()) || (whole != null && whole != whole(stack))) {
                    return false;
                }
                whole = whole(stack);
                count++;
            }
            return count == 4;
        }

        @Override
        public ItemStack assemble(final CraftingInput input, final HolderLookup.Provider registries) {
            return input.items().stream().filter(s -> !s.isEmpty()).findFirst().map(s -> new ItemStack(whole(s))).orElse(ItemStack.EMPTY);
        }

        @Override
        public boolean canCraftInDimensions(final int width, final int height) {
            return width * height >= 4;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return RECIPE.get();
        }
    }
}
