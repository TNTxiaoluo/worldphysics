//#only <1.21.5
package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Quarters in the inventory and in the hand, cut out of the model of the whole block. */
//#if >=1.21.4
final class QuarterModel implements net.minecraft.client.renderer.item.ItemModel {
//#else
//$$ final class QuarterModel implements BakedModel {
//#endif
    /** Any whole block, for how blocks are held. */
    private static final ResourceLocation LIKE = ResourceLocation.withDefaultNamespace("block/stone");

    //#if >=1.21.4
    /** @param of the whole block, or nothing if the stack itself knows it */
    record Unbaked(java.util.Optional<Block> of) implements net.minecraft.client.renderer.item.ItemModel.Unbaked {
        static final com.mojang.serialization.MapCodec<Unbaked> CODEC = BuiltInRegistries.BLOCK.byNameCodec().optionalFieldOf("of").xmap(Unbaked::new, Unbaked::of);

        @Override
        public com.mojang.serialization.MapCodec<Unbaked> type() {
            return CODEC;
        }

        @Override
        public void resolveDependencies(final Resolver resolver) {
            resolver.resolve(LIKE);
        }

        @Override
        public net.minecraft.client.renderer.item.ItemModel bake(final net.minecraft.client.renderer.item.ItemModel.BakingContext context) {
            return new QuarterModel(this.of.orElse(null), context.bake(LIKE).getTransforms());
        }
    }
    //#else
    //$$ /** @param of the whole block, or nothing if the stack itself knows it */
    //$$ private record Unbaked(@Nullable Block of) implements net.minecraft.client.resources.model.UnbakedModel {
    //$$     @Override
    //$$     public void resolveDependencies(final Resolver resolver) {
    //$$         resolver.resolve(LIKE);
    //$$     }
    //$$
    //$$     @Override
    //$$     public BakedModel bake(final net.minecraft.client.resources.model.ModelBaker baker,
    //$$                            final java.util.function.Function<net.minecraft.client.resources.model.Material, net.minecraft.client.renderer.texture.TextureAtlasSprite> sprites,
    //$$                            final net.minecraft.client.resources.model.ModelState how) {
    //$$         return new QuarterModel(this.of, baker.bake(LIKE, net.minecraft.client.resources.model.BlockModelRotation.X0_Y0).getTransforms());
    //$$     }
    //$$ }
    //$$
    //$$ static net.minecraft.client.resources.model.UnbakedModel unbaked(final @Nullable ResourceLocation id, final net.minecraft.client.resources.model.UnbakedModel file) {
    //$$     final String start = "item/quarter_";
    //$$     if (id == null || !id.getNamespace().equals(WorldPhysics.MOD_ID) || !id.getPath().startsWith(start)) {
    //$$         return file;
    //$$     }
    //$$     final String name = id.getPath().substring(start.length());
    //$$     return new Unbaked(name.equals("block") ? null : BuiltInRegistries.BLOCK.getValue(ResourceLocation.withDefaultNamespace(name)));
    //$$ }
    //$$
    //$$ /** The colour of leaves and the like. */
    //$$ static int color(final ItemStack stack, final int tint) {
    //$$     return ARGB.opaque(Minecraft.getInstance().getBlockColors().getColor(whole(null, stack).defaultBlockState(), null, null, tint));
    //$$ }
    //#endif

    private record Look(BakedModel model, RenderType layer, int[] tints) {
    }

    private final @Nullable Block of;
    private final ItemTransforms transforms;
    private final Map<Block, Look> looks = new ConcurrentHashMap<>();

    private QuarterModel(final @Nullable Block of, final ItemTransforms transforms) {
        this.of = of;
        this.transforms = transforms;
    }

    private static Block whole(final @Nullable Block of, final ItemStack stack) {
        final Block found = of != null ? of : Block.byItem(SlantedBlocks.whole(stack));
        return found == Blocks.AIR ? Blocks.STONE : found;
    }

    private Look look(final ItemStack stack) {
        return this.looks.computeIfAbsent(whole(this.of, stack), block -> {
            final BlockState source = block.defaultBlockState();
            final BlockState shape = Chopping.block(source).defaultBlockState().setValue(NotchedLogBlock.CUTS, 3);
            final List<BakedQuad> quads = SlantedModel.build(shape, source).stream().map(SlantedModel.Piece::quad).toList();
            final Map<Direction, List<BakedQuad>> sides = new EnumMap<>(Direction.class);
            for (final Direction side : Direction.values()) {
                sides.put(side, List.of());
            }
            final int[] tints = new int[quads.stream().mapToInt(BakedQuad::getTintIndex).max().orElse(-1) + 1];
            for (int i = 0; i < tints.length; i++) {
                tints[i] = ARGB.opaque(Minecraft.getInstance().getBlockColors().getColor(source, null, null, i));
            }
            return new Look(new SimpleBakedModel(quads, sides, true, true, true, SlantedModel.modelOf(source).getParticleIcon(), this.transforms), ItemBlockRenderTypes.getRenderType(source), tints);
        });
    }

    //#if >=1.21.4
    @Override
    public void update(final net.minecraft.client.renderer.item.ItemStackRenderState output, final ItemStack stack, final net.minecraft.client.renderer.item.ItemModelResolver resolver,
                       final net.minecraft.world.item.ItemDisplayContext context, final @Nullable ClientLevel level, final @Nullable LivingEntity owner, final int seed) {
        final Look look = this.look(stack);
        final var layer = output.newLayer();
        layer.setupBlockModel(look.model, look.layer);
        System.arraycopy(look.tints, 0, layer.prepareTintLayers(look.tints.length), 0, look.tints.length);
    }
    //#else
    //$$ /** The model depends on the stack, which only becomes known here. */
    //$$ private final net.minecraft.client.renderer.block.model.BakedOverrides overrides = new net.minecraft.client.renderer.block.model.BakedOverrides(null, List.of()) {
    //$$     @Override
    //$$     public BakedModel findOverride(final ItemStack stack, final @Nullable ClientLevel level, final @Nullable LivingEntity owner, final int seed) {
    //$$         return QuarterModel.this.look(stack).model;
    //$$     }
    //$$ };
    //$$
    //$$ @Override
    //$$ public net.minecraft.client.renderer.block.model.BakedOverrides overrides() {
    //$$     return this.overrides;
    //$$ }
    //$$
    //$$ @Override
    //$$ public List<BakedQuad> getQuads(final @Nullable BlockState state, final @Nullable Direction side, final net.minecraft.util.RandomSource random) {
    //$$     return List.of();
    //$$ }
    //$$
    //$$ @Override
    //$$ public boolean useAmbientOcclusion() {
    //$$     return true;
    //$$ }
    //$$
    //$$ @Override
    //$$ public boolean isGui3d() {
    //$$     return true;
    //$$ }
    //$$
    //$$ @Override
    //$$ public boolean usesBlockLight() {
    //$$     return true;
    //$$ }
    //$$
    //$$ @Override
    //$$ public boolean isCustomRenderer() {
    //$$     return false;
    //$$ }
    //$$
    //$$ @Override
    //$$ public net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon() {
    //$$     return SlantedModel.modelOf((this.of == null ? Blocks.STONE : this.of).defaultBlockState()).getParticleIcon();
    //$$ }
    //$$
    //$$ @Override
    //$$ public ItemTransforms getTransforms() {
    //$$     return this.transforms;
    //$$ }
    //#endif
}
