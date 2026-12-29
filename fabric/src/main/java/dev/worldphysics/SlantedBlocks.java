package dev.worldphysics;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Registrations for cutting blocks other than logs: one block and one item stand in for all of them. */
final class SlantedBlocks {
    static final SlantedBlock BLOCK = block("slanted_block", SlantedBlock::new);
    static final BlockEntityType<SlantedBlockEntity> ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, WorldPhysics.id("slanted_block"),
            //#if >=26.2
            new BlockEntityType<>(SlantedBlockEntity::new, Set.of(BLOCK)));
            //#else
            //$$ net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder.create(SlantedBlockEntity::new, BLOCK).build());
            //#endif
    static final DataComponentType<Item> OF = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, WorldPhysics.id("quarter_of"),
            DataComponentType.<Item>builder().persistent(BuiltInRegistries.ITEM.byNameCodec()).networkSynchronized(ByteBufCodecs.registry(Registries.ITEM)).build());
    static final Item PIECE = item("quarter_block", Quarter::new);
    static final RecipeSerializer<Recipe> RECIPE = Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, WorldPhysics.id("quarter_block"),
            //#if >=26.1
            new RecipeSerializer<>(MapCodec.unit(Recipe.INSTANCE), StreamCodec.unit(Recipe.INSTANCE)));
            //#else
            //$$ new RecipeSerializer<Recipe>() {
            //$$     private final MapCodec<Recipe> codec = MapCodec.unit(Recipe.INSTANCE);
            //$$     private final StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, Recipe> network = StreamCodec.unit(Recipe.INSTANCE);
            //$$
            //$$     @Override
            //$$     public MapCodec<Recipe> codec() {
            //$$         return this.codec;
            //$$     }
            //$$
            //$$     @Override
            //$$     public StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, Recipe> streamCodec() {
            //$$         return this.network;
            //$$     }
            //$$ });
            //#endif

    private SlantedBlocks() {
    }

    static void init() {
        // Loading this class registers everything.
    }

    static <T extends Block> T block(final String name, final Function<BlockBehaviour.Properties, T> factory) {
        final Identifier id = WorldPhysics.id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id))));
    }

    static Item item(final String name, final Function<Item.Properties, Item> factory) {
        final Identifier id = WorldPhysics.id(name);
        return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))));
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
        final ItemStack stack = new ItemStack(PIECE);
        stack.set(OF, whole);
        return stack;
    }

    static Item whole(final ItemStack piece) {
        return piece.getOrDefault(OF, Items.STONE);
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
            return Component.translatable(this.getDescriptionId(), new ItemStack(whole(stack)).getItemName());
        }
    }

    /** Four quarters of the same block, in any arrangement. */
    static final class Recipe extends CustomRecipe {
        static final Recipe INSTANCE = new Recipe();

        //#if <26.1
        //$$ private Recipe() {
        //$$     super(net.minecraft.world.item.crafting.CraftingBookCategory.MISC);
        //$$ }
        //#endif

        @Override
        public boolean matches(final CraftingInput input, final Level level) {
            Item whole = null;
            int count = 0;
            for (final ItemStack stack : input.items()) {
                if (stack.isEmpty()) {
                    continue;
                }
                if (!stack.is(PIECE) || (whole != null && whole != whole(stack))) {
                    return false;
                }
                whole = whole(stack);
                count++;
            }
            return count == 4;
        }

        @Override
        //#if >=26.1
        public ItemStack assemble(final CraftingInput input) {
        //#else
        //$$ public ItemStack assemble(final CraftingInput input, final net.minecraft.core.HolderLookup.Provider registries) {
        //#endif
            return input.items().stream().filter(s -> !s.isEmpty()).findFirst().map(s -> new ItemStack(whole(s))).orElse(ItemStack.EMPTY);
        }

        @Override
        public RecipeSerializer<Recipe> getSerializer() {
            return RECIPE;
        }
    }
}