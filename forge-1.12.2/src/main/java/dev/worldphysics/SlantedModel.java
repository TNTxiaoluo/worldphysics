package dev.worldphysics;

import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.block.model.ItemOverrideList;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.client.event.ColorHandlerEvent;
import net.minecraftforge.client.event.ModelBakeEvent;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleFunction;

/** Takes the model of the original block, clips it along the slanted cuts and closes the holes. */
final class SlantedModel implements IBakedModel {
    /** Numbers for each corner, the same in all formats the game uses for blocks. */
    private static final int STRIDE = 7;
    /** Depth of the cut per unit of height for none, one, two and three quarters. */
    private static final double[] SLOPES = {0, 0.5, 1, 2};
    private static final ModelResourceLocation BLOCK = new ModelResourceLocation(WorldPhysics.MOD_ID + ":slanted_block", "normal"), ITEM = new ModelResourceLocation(WorldPhysics.MOD_ID + ":quarter_block", "inventory");

    private static final class Key {
        private final IBlockState shape, source;
        private final BlockRenderLayer layer;

        private Key(final IBlockState shape, final IBlockState source, final BlockRenderLayer layer) {
            this.shape = shape;
            this.source = source;
            this.layer = layer;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof Key && ((Key) o).shape == this.shape && ((Key) o).source == this.source && ((Key) o).layer == this.layer;
        }

        @Override
        public int hashCode() {
            return 31 * (31 * System.identityHashCode(this.shape) + System.identityHashCode(this.source)) + Objects.hashCode(this.layer);
        }
    }

    private static final class Vertex {
        private final double x, y, z;
        private final float u, v;
        private final int color, last;

        private Vertex(final double x, final double y, final double z, final float u, final float v, final int color, final int last) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.u = u;
            this.v = v;
            this.color = color;
            this.last = last;
        }

        private Vertex toward(final Vertex other, final double t) {
            return new Vertex(this.x + (other.x - this.x) * t, this.y + (other.y - this.y) * t, this.z + (other.z - this.z) * t,
                    (float) (this.u + (other.u - this.u) * t), (float) (this.v + (other.v - this.v) * t), this.color, this.last);
        }
    }

    private final Map<Key, List<BakedQuad>> cache = new ConcurrentHashMap<>();
    private final ItemCameraTransforms transforms;
    /** Set for items, which have no block state. */
    private final IBlockState fixedSource;
    private final ItemOverrideList overrides;

    private SlantedModel(final ItemCameraTransforms transforms, final IBlockState fixedSource) {
        this.transforms = transforms;
        this.fixedSource = fixedSource;
        this.overrides = fixedSource != null ? ItemOverrideList.NONE : new ItemOverrideList(Collections.emptyList()) {
            private final Map<IBlockState, IBakedModel> items = new ConcurrentHashMap<>();

            @Override
            public IBakedModel handleItemState(final IBakedModel model, final ItemStack stack, final World world, final EntityLivingBase entity) {
                final IBlockState block = Quarters.block(Quarters.whole(stack));
                return this.items.computeIfAbsent(block == null ? Blocks.STONE.getDefaultState() : block, s -> new SlantedModel(transforms, s));
            }
        };
    }

    /** Listens while the game loads its models. */
    static final class Loading {
        @SubscribeEvent
        public void register(final ModelRegistryEvent event) {
            for (final SlantedBlock block : SlantedBlock.ALL) {
                ModelLoader.setCustomStateMapper(block, b -> {
                    final Map<IBlockState, ModelResourceLocation> all = new HashMap<>();
                    b.getBlockState().getValidStates().forEach(state -> all.put(state, BLOCK));
                    return all;
                });
            }
            ModelLoader.setCustomModelResourceLocation(Quarters.PIECE, 0, ITEM);
        }

        @SubscribeEvent
        @SuppressWarnings("deprecation")
        public void bake(final ModelBakeEvent event) {
            final IBakedModel item = event.getModelRegistry().getObject(ITEM);
            event.getModelRegistry().putObject(ITEM, new SlantedModel(item == null ? ItemCameraTransforms.DEFAULT : item.getItemCameraTransforms(), null));
            event.getModelRegistry().putObject(BLOCK, new SlantedModel(ItemCameraTransforms.DEFAULT, null));
            StructureRenderer.forgetAll();
        }

        @SubscribeEvent
        public void colors(final ColorHandlerEvent.Item event) {
            for (final SlantedBlock block : SlantedBlock.ALL) {
                event.getBlockColors().registerBlockColorHandler((state, world, pos, tint) ->
                        world == null || pos == null ? -1 : event.getBlockColors().colorMultiplier(SlantedBlock.source(world, pos, state), world, pos, tint), block);
            }
            event.getItemColors().registerItemColorHandler((stack, tint) -> event.getItemColors().colorMultiplier(Quarters.whole(stack), tint), Quarters.PIECE);
        }
    }

    private static IBakedModel modelOf(final IBlockState source) {
        return Minecraft.getMinecraft().getBlockRendererDispatcher().getModelForState(source);
    }

    private static IBlockState shape(final IBlockState state) {
        return state == null || !(state.getBlock() instanceof SlantedBlock) ? SlantedBlock.state(false, EnumFacing.Axis.Y, EnumFacing.NORTH, 3)
                : state.getBlock().getDefaultState().withProperty((IProperty<Integer>) SlantedBlock.CUTS, state.getValue(SlantedBlock.CUTS));
    }

    @Override
    public List<BakedQuad> getQuads(final IBlockState state, final EnumFacing side, final long random) {
        if (side != null) {
            return Collections.emptyList();
        }
        IBlockState source = this.fixedSource != null ? this.fixedSource : state instanceof IExtendedBlockState ? ((IExtendedBlockState) state).getValue(SlantedBlock.SOURCE) : null;
        if (source == null) {
            source = Blocks.STONE.getDefaultState();
        }
        return this.cache.computeIfAbsent(new Key(shape(state), source, MinecraftForgeClient.getRenderLayer()), SlantedModel::build);
    }

    private static List<BakedQuad> build(final Key key) {
        final List<BakedQuad> result = new ArrayList<>();
        final IBakedModel model = modelOf(key.source);
        if (key.layer == null || key.source.getBlock().canRenderInLayer(key.source, key.layer)) {
            final List<BakedQuad> original = new ArrayList<>(model.getQuads(key.source, null, 0));
            for (final EnumFacing direction : EnumFacing.values()) {
                original.addAll(model.getQuads(key.source, direction, 0));
            }
            for (final BakedQuad quad : original) {
                final int[] raw = quad.getVertexData();
                if (raw.length != 4 * STRIDE) {
                    continue; // a format of another mod
                }
                final List<Vertex> polygon = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    final int o = i * STRIDE;
                    polygon.add(new Vertex(Float.intBitsToFloat(raw[o]), Float.intBitsToFloat(raw[o + 1]), Float.intBitsToFloat(raw[o + 2]),
                            Float.intBitsToFloat(raw[o + 4]), Float.intBitsToFloat(raw[o + 5]), raw[o + 3], raw[o + 6]));
                }
                emit(result, cut(polygon, key.shape, -1), quad.getTintIndex(), quad.getFace(), quad.getSprite(), quad.shouldApplyDiffuseLighting());
            }
        }
        if (key.layer == null || key.layer == key.source.getBlock().getRenderLayer()) {
            slopes(result, key.shape, model.getParticleTexture());
        }
        return result;
    }

    /** The fresh surfaces, showing what the block breaks into. */
    private static void slopes(final List<BakedQuad> result, final IBlockState shape, final TextureAtlasSprite sprite) {
        final Vec3d up = new Vec3d(SlantedBlock.up(shape).getDirectionVec());
        for (int i = 0; i < 4; i++) {
            final double slope = SLOPES[SlantedBlock.level(shape, i)];
            if (slope == 0) {
                continue;
            }
            final Vec3d side = new Vec3d(SlantedBlock.side(shape, i).getDirectionVec()), along = up.crossProduct(side), normal = side.add(up.scale(slope)).normalize();
            final int packed = (int) (normal.x * 127) & 0xFF | ((int) (normal.y * 127) & 0xFF) << 8 | ((int) (normal.z * 127) & 0xFF) << 16;
            final double top = Math.min(1, 1 / slope);
            final List<Vertex> polygon = new ArrayList<>();
            for (final double[] c : new double[][]{{0, 0}, {1, 0}, {1, top}, {0, top}}) {
                final Vec3d p = new Vec3d(0.5, 0.5, 0.5).add(along.scale(c[0] - 0.5)).add(up.scale(c[1] - 0.5)).add(side.scale(0.5 - c[1] * slope));
                polygon.add(new Vertex(p.x, p.y, p.z, sprite.getInterpolatedU(16 * c[0]), sprite.getInterpolatedV(16 * (1 - c[1] / top)), -1, packed));
            }
            emit(result, cut(polygon, shape, i), -1, EnumFacing.getFacingFromVector((float) normal.x, (float) normal.y, (float) normal.z), sprite, true);
        }
    }

    /** @param own the slope the polygon lies on, which therefore must not clip it */
    private static List<Vertex> cut(final List<Vertex> polygon, final IBlockState shape, final int own) {
        final EnumFacing up = SlantedBlock.up(shape);
        List<Vertex> rest = polygon;
        for (int i = 0; i < 4; i++) {
            final double slope = SLOPES[SlantedBlock.level(shape, i)];
            if (slope > 0 && i != own) {
                final EnumFacing side = SlantedBlock.side(shape, i);
                rest = clip(rest, p -> 0.5 - along(p, side) - slope * (0.5 + along(p, up)));
            }
        }
        return rest;
    }

    private static double along(final Vertex p, final EnumFacing direction) {
        return (p.x - 0.5) * direction.getXOffset() + (p.y - 0.5) * direction.getYOffset() + (p.z - 0.5) * direction.getZOffset();
    }

    private static List<Vertex> clip(final List<Vertex> polygon, final ToDoubleFunction<Vertex> inside) {
        final List<Vertex> result = new ArrayList<>();
        for (int i = 0; i < polygon.size(); i++) {
            final Vertex a = polygon.get(i), b = polygon.get((i + 1) % polygon.size());
            final double da = inside.applyAsDouble(a), db = inside.applyAsDouble(b);
            if (da >= -1.0E-6) {
                result.add(a);
            }
            if (da > 1.0E-6 && db < -1.0E-6 || da < -1.0E-6 && db > 1.0E-6) {
                result.add(a.toward(b, da / (da - db)));
            }
        }
        return result;
    }

    private static void emit(final List<BakedQuad> result, final List<Vertex> polygon, final int tint, final EnumFacing direction, final TextureAtlasSprite sprite, final boolean shade) {
        for (int i = 1; i + 1 < polygon.size(); i += 2) {
            final Vertex[] corners = {polygon.get(0), polygon.get(i), polygon.get(i + 1), polygon.get(Math.min(i + 2, polygon.size() - 1))};
            final int[] raw = new int[4 * STRIDE];
            for (int k = 0; k < 4; k++) {
                final Vertex p = corners[k];
                final int o = k * STRIDE;
                raw[o] = Float.floatToRawIntBits((float) p.x);
                raw[o + 1] = Float.floatToRawIntBits((float) p.y);
                raw[o + 2] = Float.floatToRawIntBits((float) p.z);
                raw[o + 3] = p.color;
                raw[o + 4] = Float.floatToRawIntBits(p.u);
                raw[o + 5] = Float.floatToRawIntBits(p.v);
                raw[o + 6] = p.last;
            }
            result.add(new BakedQuad(raw, tint, direction, sprite, shade, DefaultVertexFormats.ITEM));
        }
    }

    @Override
    public boolean isAmbientOcclusion() {
        return true;
    }

    @Override
    public boolean isGui3d() {
        return true;
    }

    @Override
    public boolean isBuiltInRenderer() {
        return false;
    }

    @Override
    public TextureAtlasSprite getParticleTexture() {
        return modelOf(this.fixedSource == null ? Blocks.STONE.getDefaultState() : this.fixedSource).getParticleTexture();
    }

    @Override
    @SuppressWarnings("deprecation")
    public ItemCameraTransforms getItemCameraTransforms() {
        return this.transforms;
    }

    @Override
    public ItemOverrideList getOverrides() {
        return this.overrides;
    }
}
