package dev.worldphysics;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableMultimap;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
//#if >=26.1
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
//#endif
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
//#if >=26.1
import net.minecraft.world.item.ItemStackTemplate;
//#endif
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.level.EmptyBlockGetter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Shows "four quarters make a block" in the recipe book, for the blocks of all mods. */
public final class QuarterRecipes {
    /** The recipe book counts by kind of item. Quarters of different blocks are the same item, so each gets a kind of its own. */
    private static final Map<Item, Holder<Item>> KINDS = new ConcurrentHashMap<>();

    private QuarterRecipes() {
    }

    static void init() {
        CustomIngredientSerializer.register(Quarter.SERIALIZER);
    }

    static ResourceKey<Recipe<?>> id(final Item whole) {
        final Identifier item = BuiltInRegistries.ITEM.getKey(whole);
        return key(WorldPhysics.id("quarters/" + item.getNamespace() + "/" + item.getPath()));
    }

    private static ResourceKey<Recipe<?>> key(final Identifier id) {
        return ResourceKey.create(Registries.RECIPE, id);
    }

    /** Called with the recipes that were just loaded. */
    public static void addTo(final ImmutableMultimap.Builder<RecipeType<?>, RecipeHolder<?>> byType, final ImmutableMap.Builder<ResourceKey<Recipe<?>>, RecipeHolder<?>> byKey) {
        for (final Item item : BuiltInRegistries.ITEM) {
            if (item instanceof final BlockItem block && isFull(block)) {
                final Ingredient quarter = new Quarter(item).toVanilla();
                //#if >=26.1
                final RecipeHolder<?> recipe = new RecipeHolder<>(id(item), new ShapelessRecipe(new Recipe.CommonInfo(true),
                        new CraftingRecipe.CraftingBookInfo(CraftingBookCategory.BUILDING, ""), new ItemStackTemplate(item), List.of(quarter, quarter, quarter, quarter)));
                //#else
                //$$ final RecipeHolder<?> recipe = new RecipeHolder<>(id(item), new ShapelessRecipe("", CraftingBookCategory.BUILDING, new ItemStack(item), List.of(quarter, quarter, quarter, quarter)));
                //#endif
                byType.put(RecipeType.CRAFTING, recipe);
                byKey.put(recipe.id(), recipe);
            }
        }
    }

    private static boolean isFull(final BlockItem item) {
        try {
            return SlantedBlock.couldBe(item.getBlock().defaultBlockState(), EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (final RuntimeException e) {
            return false; // some blocks only know their shape inside a world
        }
    }

    /** Whoever has a quarter knows what to do with it. */
    static void onLevelTick(final ServerLevel level) {
        for (final ServerPlayer player : level.players()) {
            if (player.tickCount % 20 != 0) {
                continue;
            }
            final List<RecipeHolder<?>> learned = new ArrayList<>();
            for (final ItemStack stack : player.getInventory().getNonEquipmentItems()) {
                final ResourceKey<Recipe<?>> id;
                if (stack.is(SlantedBlocks.PIECE)) {
                    id = id(SlantedBlocks.whole(stack));
                } else if (Chopping.PIECES.containsValue(stack.getItem())) {
                    id = key(BuiltInRegistries.ITEM.getKey(stack.getItem()).withPath(path -> path.substring("quarter_".length())));
                } else {
                    continue;
                }
                if (!player.getRecipeBook().contains(id)) {
                    level.getServer().getRecipeManager().byKey(id).ifPresent(learned::add);
                }
            }
            if (!learned.isEmpty()) {
                player.awardRecipes(learned);
            }
        }
    }

    private static Holder<Item> kind(final Item whole) {
        //#if >=26.1
        return KINDS.computeIfAbsent(whole, w -> Holder.direct(SlantedBlocks.PIECE,
                DataComponentMap.builder().addAll(SlantedBlocks.PIECE.components()).set(SlantedBlocks.OF, w).build()));
        //#else
        //$$ return KINDS.computeIfAbsent(whole, w -> new Kind());
        //#endif
    }

    //#if <26.1
    //$$ /** A quarter that is only equal to itself, unlike the usual holders. */
    //$$ private static final class Kind implements Holder<Item> {
    //$$     @Override
    //$$     public Item value() {
    //$$         return SlantedBlocks.PIECE;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean isBound() {
    //$$         return true;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean is(final Identifier id) {
    //$$         return false;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean is(final ResourceKey<Item> key) {
    //$$         return false;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean is(final java.util.function.Predicate<ResourceKey<Item>> test) {
    //$$         return false;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean is(final net.minecraft.tags.TagKey<Item> tag) {
    //$$         return false;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean is(final Holder<Item> other) {
    //$$         return other == this;
    //$$     }
    //$$
    //$$     @Override
    //$$     public Stream<net.minecraft.tags.TagKey<Item>> tags() {
    //$$         return Stream.of();
    //$$     }
    //$$
    //$$     @Override
    //$$     public com.mojang.datafixers.util.Either<ResourceKey<Item>, Item> unwrap() {
    //$$         return com.mojang.datafixers.util.Either.right(SlantedBlocks.PIECE);
    //$$     }
    //$$
    //$$     @Override
    //$$     public java.util.Optional<ResourceKey<Item>> unwrapKey() {
    //$$         return java.util.Optional.empty();
    //$$     }
    //$$
    //$$     @Override
    //$$     public Holder.Kind kind() {
    //$$         return Holder.Kind.DIRECT;
    //$$     }
    //$$
    //$$     @Override
    //$$     public boolean canSerializeIn(final net.minecraft.core.HolderOwner<Item> owner) {
    //$$         return true;
    //$$     }
    //$$ }
    //$$
    //#endif

    /** What the recipe book counts a stack as. */
    public static Holder<Item> kind(final ItemStack stack, final Holder<Item> usual) {
        return stack.is(SlantedBlocks.PIECE) ? kind(SlantedBlocks.whole(stack)) : usual;
    }

    /** Whether a stack is what the recipe book asked for. */
    public static boolean matches(final ItemStack stack, final Holder<Item> wanted, final boolean usual) {
        return wanted.value() == SlantedBlocks.PIECE && wanted.kind() == Holder.Kind.DIRECT ? kind(stack, null) == wanted : usual;
    }

    /** A quarter of one certain block. */
    private record Quarter(Item whole) implements CustomIngredient {
        static final CustomIngredientSerializer<Quarter> SERIALIZER = new CustomIngredientSerializer<>() {
            private final MapCodec<Quarter> codec = BuiltInRegistries.ITEM.byNameCodec().fieldOf("of").xmap(Quarter::new, Quarter::whole);
            private final StreamCodec<RegistryFriendlyByteBuf, Quarter> network = ByteBufCodecs.registry(Registries.ITEM).map(Quarter::new, Quarter::whole);

            @Override
            public Identifier getIdentifier() {
                return WorldPhysics.id("quarter");
            }

            @Override
            public MapCodec<Quarter> getCodec() {
                return this.codec;
            }

            @Override
            //#if >=26.1
            public StreamCodec<RegistryFriendlyByteBuf, Quarter> getStreamCodec() {
            //#else
            //$$ public StreamCodec<RegistryFriendlyByteBuf, Quarter> getPacketCodec() {
            //#endif
                return this.network;
            }
        };

        @Override
        public boolean test(final ItemStack stack) {
            return stack.is(SlantedBlocks.PIECE) && SlantedBlocks.whole(stack) == this.whole;
        }

        @Override
        //#if >=26.1
        public Stream<Holder<Item>> items() {
        //#elseif >=1.21.4
        //$$ public Stream<Holder<Item>> getMatchingItems() {
        //#else
        //$$ public java.util.List<Holder<Item>> getMatchingItems() {
        //#endif
            //#if >=1.21.4
            return Stream.of(kind(this.whole));
            //#else
            //$$ return java.util.List.of(kind(this.whole));
            //#endif
        }

        @Override
        public boolean requiresTesting() {
            return true;
        }

        @Override
        public CustomIngredientSerializer<?> getSerializer() {
            return SERIALIZER;
        }

        @Override
        //#if >=26.1
        public SlotDisplay display() {
            return new SlotDisplay.ItemStackSlotDisplay(new ItemStackTemplate(SlantedBlocks.PIECE, DataComponentPatch.builder().set(SlantedBlocks.OF, this.whole).build()));
        //#else
        //$$ public SlotDisplay toDisplay() {
        //$$     return new SlotDisplay.ItemStackSlotDisplay(SlantedBlocks.piece(this.whole));
        //#endif
        }
    }
}