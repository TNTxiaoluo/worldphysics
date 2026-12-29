//#only >=1.21.5
package dev.worldphysics;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.Minecraft;
//#if >=26.1
import net.minecraft.client.color.block.BlockTintSource;
//#endif
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
//#if >=26.1
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
//#else
//$$ import net.minecraft.client.renderer.item.BlockModelWrapper;
//$$ import net.minecraft.client.renderer.rendertype.RenderType;
//#endif
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.resources.model.cuboid.ItemTransforms;
import net.minecraft.client.resources.model.geometry.BakedQuad;
//#if >=26.3
import net.minecraft.client.resources.model.geometry.ItemQuads;
//#endif
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
//#if >=26.1
import org.joml.Matrix4fc;
//#endif
import org.joml.Vector3fc;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Quarters in the inventory and in the hand, cut out of the model of the whole block. */
final class QuarterItemModel implements ItemModel {
    /** @param of the whole block, or nothing if the stack itself knows it */
    record Unbaked(Optional<Block> of) implements ItemModel.Unbaked {
        static final MapCodec<Unbaked> CODEC = BuiltInRegistries.BLOCK.byNameCodec().optionalFieldOf("of").xmap(Unbaked::new, Unbaked::of);
        private static final Identifier LIKE = Identifier.withDefaultNamespace("block/block");

        @Override
        public MapCodec<Unbaked> type() {
            return CODEC;
        }

        @Override
        public void resolveDependencies(final Resolver resolver) {
            resolver.markDependency(LIKE);
        }

        //#if >=26.1
        @Override
        public ItemModel bake(final BakingContext context, final Matrix4fc transformation) {
            return new QuarterItemModel(this.of.orElse(null), context.blockModelBaker().getModel(LIKE).getTopTransforms(), transformation);
        }
        //#else
        //$$ @Override
        //$$ public ItemModel bake(final BakingContext context) {
        //$$     return new QuarterItemModel(this.of.orElse(null), context.blockModelBaker().getModel(LIKE).getTopTransforms());
        //$$ }
        //#endif
    }

    //#if >=26.3
    private record Look(ModelRenderProperties properties, ItemQuads quads, Vector3fc[] extents, boolean animated, int[] tints) {
    //#elseif >=26.1
    //$$ private record Look(ModelRenderProperties properties, List<BakedQuad> quads, Vector3fc[] extents, boolean animated, int[] tints) {
    //#else
    //$$ private record Look(ModelRenderProperties properties, List<BakedQuad> quads, Vector3fc[] extents, boolean animated, int[] tints, RenderType layer) {
    //#endif
    }

    private final @Nullable Block of;
    private final ItemTransforms transforms;
    private final Map<Block, Look> looks = new ConcurrentHashMap<>();
    //#if >=26.1
    private final Matrix4fc transformation;

    private QuarterItemModel(final @Nullable Block of, final ItemTransforms transforms, final Matrix4fc transformation) {
        this.of = of;
        this.transforms = transforms;
        this.transformation = transformation;
    }
    //#else
    //$$
    //$$ private QuarterItemModel(final @Nullable Block of, final ItemTransforms transforms) {
    //$$     this.of = of;
    //$$     this.transforms = transforms;
    //$$ }
    //#endif

    private Look look(final Block block) {
        final BlockState source = block.defaultBlockState();
        final BlockState shape = Chopping.block(source).defaultBlockState().setValue(NotchedLogBlock.CUTS, 3);
        final BlockStateModel model = SlantedModel.modelOf(source);
        final List<BakedQuad> quads = SlantedModel.build(shape, source).stream().map(SlantedModel.Piece::quad).toList();
        //#if >=26.1
        //#if >=26.3
        final ItemQuads kept = ItemQuads.split(quads);
        //#else
        //$$ final List<BakedQuad> kept = quads;
        //#endif
        return new Look(new ModelRenderProperties(true, model.particleMaterial(), this.transforms), kept, CuboidItemModelWrapper.computeExtents(quads),
                model.hasMaterialFlag(BakedQuad.FLAG_ANIMATED), Minecraft.getInstance().getBlockColors().getTintSources(source).stream().mapToInt(tint -> color(tint, source)).toArray());
        //#else
        //$$ final int[] tints = new int[quads.stream().mapToInt(BakedQuad::tintIndex).max().orElse(-1) + 1];
        //$$ for (int i = 0; i < tints.length; i++) {
        //$$     tints[i] = ARGB.opaque(Minecraft.getInstance().getBlockColors().getColor(source, null, null, i));
        //$$ }
        //$$ return new Look(new ModelRenderProperties(true, model.particleIcon(), this.transforms), quads, BlockModelWrapper.computeExtents(quads),
        //$$         quads.stream().anyMatch(quad -> moves(quad.sprite().contents())), tints, net.minecraft.client.renderer.ItemBlockRenderTypes.getRenderType(source));
        //#endif
    }

    //#if <26.1
    //$$ private static boolean moves(final net.minecraft.client.renderer.texture.SpriteContents sprite) {
        //#if >=1.21.9
        //$$ return sprite.isAnimated();
        //#else
        //$$ return sprite.getUniqueFrames().limit(2).count() > 1;
        //#endif
    //$$ }
    //#endif

    //#if >=26.1
    private static int color(final BlockTintSource tint, final BlockState source) {
        return ARGB.opaque(tint.color(source));
    }
    //#endif

    @Override
    public void update(final ItemStackRenderState output, final ItemStack stack, final ItemModelResolver resolver, final ItemDisplayContext context,
                       final @Nullable ClientLevel level, final @Nullable ItemOwner owner, final int seed) {
        final Item whole = SlantedBlocks.whole(stack);
        final Block found = this.of != null ? this.of : Block.byItem(whole);
        final Block block = found == Blocks.AIR ? Blocks.STONE : found;
        final Look look = this.looks.computeIfAbsent(block, this::look);
        //#if >=1.21.6
        output.appendModelIdentityElement(this);
        output.appendModelIdentityElement(block);
        //#endif
        final ItemStackRenderState.LayerRenderState layer = output.newLayer();
        //#if >=26.1
        for (final int tint : look.tints) {
            layer.tintLayers().add(tint);
        }
        layer.setLocalTransform(this.transformation);
        //#else
        //$$ System.arraycopy(look.tints, 0, layer.prepareTintLayers(look.tints.length), 0, look.tints.length);
        //$$ layer.setRenderType(look.layer);
        //#endif
        layer.setExtents(() -> look.extents);
        look.properties.applyToLayer(layer, context);
        //#if >=26.3
        layer.setQuads(look.quads);
        //#else
        //$$ layer.prepareQuadList().addAll(look.quads);
        //#endif
        //#if >=1.21.6
        if (look.animated) {
            output.setAnimated();
        }
        //#endif
    }
}