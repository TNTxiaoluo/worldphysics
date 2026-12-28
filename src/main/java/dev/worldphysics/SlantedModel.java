package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.model.IDynamicBakedModel;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleFunction;

/** Takes the model of the original block, clips it along the slanted cuts and closes the holes. */
final class SlantedModel implements IDynamicBakedModel {
    private static final int STRIDE = 8;
    /** Depth of the cut per unit of height for none, one, two and three quarters. */
    private static final double[] SLOPES = {0, 0.5, 1, 2};

    private record Key(BlockState shape, BlockState source, @Nullable RenderType layer) {
    }

    private record Vertex(double x, double y, double z, float u, float v, int color, int light, int normal) {
        Vertex toward(final Vertex other, final double t) {
            return new Vertex(this.x + (other.x - this.x) * t, this.y + (other.y - this.y) * t, this.z + (other.z - this.z) * t,
                    (float) (this.u + (other.u - this.u) * t), (float) (this.v + (other.v - this.v) * t), this.color, this.light, this.normal);
        }
    }

    private final Map<Key, List<BakedQuad>> cache = new ConcurrentHashMap<>();
    private final ItemTransforms transforms;
    /** Set for items, which have no block state. */
    private final @Nullable BlockState fixedSource;
    private final ItemOverrides overrides;

    private SlantedModel(final ItemTransforms transforms, final @Nullable BlockState fixedSource) {
        this.transforms = transforms;
        this.fixedSource = fixedSource;
        this.overrides = fixedSource != null ? ItemOverrides.EMPTY : new ItemOverrides() {
            private final Map<BlockState, BakedModel> items = new ConcurrentHashMap<>();

            @Override
            public BakedModel resolve(final BakedModel model, final ItemStack stack, final @Nullable ClientLevel level, final @Nullable LivingEntity entity, final int seed) {
                final Block block = Block.byItem(SlantedBlocks.whole(stack));
                return this.items.computeIfAbsent((block == Blocks.AIR ? Blocks.STONE : block).defaultBlockState(), s -> new SlantedModel(transforms, s));
            }
        };
    }

    static void init(final IEventBus modBus) {
        final class Geometry implements IUnbakedGeometry<Geometry> {
            @Override
            public BakedModel bake(final IGeometryBakingContext context, final net.minecraft.client.resources.model.ModelBaker baker,
                                   final java.util.function.Function<net.minecraft.client.resources.model.Material, TextureAtlasSprite> sprites,
                                   final net.minecraft.client.resources.model.ModelState modelState, final ItemOverrides itemOverrides) {
                return new SlantedModel(context.getTransforms(), null);
            }
        }
        modBus.addListener((final ModelEvent.RegisterGeometryLoaders event) -> event.register(
                ResourceLocation.fromNamespaceAndPath(WorldPhysics.MOD_ID, "slanted"), (IGeometryLoader<Geometry>) (json, context) -> new Geometry()));
        modBus.addListener((final RegisterColorHandlersEvent.Block event) -> event.register((state, level, pos, tint) ->
                level == null || pos == null ? -1 : event.getBlockColors().getColor(SlantedBlock.source(level, pos), level, pos, tint), SlantedBlocks.BLOCK.get()));
        modBus.addListener((final RegisterColorHandlersEvent.Item event) -> event.register((stack, tint) ->
                event.getItemColors().getColor(new ItemStack(SlantedBlocks.whole(stack)), tint), SlantedBlocks.PIECE.get()));
    }

    private static BakedModel modelOf(final BlockState source) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(source);
    }

    private BlockState source(final ModelData data) {
        final BlockState source = this.fixedSource != null ? this.fixedSource : data.get(SlantedBlockEntity.SOURCE);
        return source == null ? Blocks.STONE.defaultBlockState() : source;
    }

    @Override
    public List<BakedQuad> getQuads(final @Nullable BlockState state, final @Nullable Direction side, final RandomSource random, final ModelData data, final @Nullable RenderType layer) {
        if (side != null) {
            return List.of();
        }
        final BlockState shape = state != null && state.getBlock() instanceof SlantedBlock ? state
                : SlantedBlocks.BLOCK.get().defaultBlockState().setValue(NotchedLogBlock.CUTS, 3);
        return this.cache.computeIfAbsent(new Key(shape, this.source(data), layer), SlantedModel::build);
    }

    private static List<BakedQuad> build(final Key key) {
        final BakedModel model = modelOf(key.source);
        final RandomSource random = RandomSource.create(42);
        final List<BakedQuad> original = new ArrayList<>(model.getQuads(key.source, null, random, ModelData.EMPTY, key.layer));
        for (final Direction direction : Direction.values()) {
            random.setSeed(42);
            original.addAll(model.getQuads(key.source, direction, random, ModelData.EMPTY, key.layer));
        }
        final List<BakedQuad> result = new ArrayList<>();
        for (final BakedQuad quad : original) {
            final List<Vertex> polygon = new ArrayList<>();
            final int[] raw = quad.getVertices();
            for (int i = 0; i < 4; i++) {
                final int o = i * STRIDE;
                polygon.add(new Vertex(Float.intBitsToFloat(raw[o]), Float.intBitsToFloat(raw[o + 1]), Float.intBitsToFloat(raw[o + 2]),
                        Float.intBitsToFloat(raw[o + 4]), Float.intBitsToFloat(raw[o + 5]), raw[o + 3], raw[o + 6], raw[o + 7]));
            }
            emit(result, cut(polygon, key.shape, -1), quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion());
        }

        random.setSeed(42);
        final ChunkRenderTypeSet layers = model.getRenderTypes(key.source, random, ModelData.EMPTY);
        if (key.layer == null || layers.isEmpty() || layers.iterator().next() == key.layer) {
            slopes(result, key.shape, model.getParticleIcon(ModelData.EMPTY));
        }
        return List.copyOf(result);
    }

    /** The fresh surfaces, showing what the block breaks into. */
    private static void slopes(final List<BakedQuad> result, final BlockState shape, final TextureAtlasSprite sprite) {
        final Vec3 up = Vec3.atLowerCornerOf(NotchedLogBlock.up(shape).getNormal());
        for (int i = 0; i < 4; i++) {
            final double slope = SLOPES[NotchedLogBlock.level(shape, i)];
            if (slope == 0) {
                continue;
            }
            final Vec3 side = Vec3.atLowerCornerOf(NotchedLogBlock.side(shape, i).getNormal());
            final Vec3 along = up.cross(side);
            final Vec3 normal = side.add(up.scale(slope)).normalize();
            final int packed = ((int) (normal.x * 127) & 0xFF) | (((int) (normal.y * 127) & 0xFF) << 8) | (((int) (normal.z * 127) & 0xFF) << 16);
            final double top = Math.min(1, 1 / slope);
            final List<Vertex> polygon = new ArrayList<>();
            for (final double[] c : new double[][]{{0, 0}, {1, 0}, {1, top}, {0, top}}) {
                final Vec3 p = new Vec3(0.5, 0.5, 0.5).add(along.scale(c[0] - 0.5)).add(up.scale(c[1] - 0.5)).add(side.scale(0.5 - c[1] * slope));
                polygon.add(new Vertex(p.x, p.y, p.z, sprite.getU((float) c[0]), sprite.getV((float) (1 - c[1] / top)), -1, 0, packed));
            }
            emit(result, cut(polygon, shape, i), -1, Direction.getNearest(normal.x, normal.y, normal.z), sprite, true, true);
        }
    }

    /** @param own the slope the polygon lies on, which therefore must not clip it */
    private static List<Vertex> cut(final List<Vertex> polygon, final BlockState shape, final int own) {
        final Direction up = NotchedLogBlock.up(shape);
        List<Vertex> rest = polygon;
        for (int i = 0; i < 4; i++) {
            final double slope = SLOPES[NotchedLogBlock.level(shape, i)];
            if (slope > 0 && i != own) {
                final Direction side = NotchedLogBlock.side(shape, i);
                rest = clip(rest, p -> 0.5 - along(p, side) - slope * (0.5 + along(p, up)));
            }
        }
        return rest;
    }

    private static double along(final Vertex p, final Direction direction) {
        return (p.x - 0.5) * direction.getStepX() + (p.y - 0.5) * direction.getStepY() + (p.z - 0.5) * direction.getStepZ();
    }

    private static List<Vertex> clip(final List<Vertex> polygon, final ToDoubleFunction<Vertex> inside) {
        final List<Vertex> result = new ArrayList<>();
        for (int i = 0; i < polygon.size(); i++) {
            final Vertex a = polygon.get(i);
            final Vertex b = polygon.get((i + 1) % polygon.size());
            final double da = inside.applyAsDouble(a);
            final double db = inside.applyAsDouble(b);
            if (da >= -1.0E-6) {
                result.add(a);
            }
            if ((da > 1.0E-6 && db < -1.0E-6) || (da < -1.0E-6 && db > 1.0E-6)) {
                result.add(a.toward(b, da / (da - db)));
            }
        }
        return result;
    }

    private static void emit(final List<BakedQuad> result, final List<Vertex> polygon, final int tint, final Direction direction,
                             final TextureAtlasSprite sprite, final boolean shade, final boolean occlusion) {
        for (int i = 1; i + 1 < polygon.size(); i += 2) {
            final Vertex[] corners = {polygon.getFirst(), polygon.get(i), polygon.get(i + 1), polygon.get(Math.min(i + 2, polygon.size() - 1))};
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
                raw[o + 6] = p.light;
                raw[o + 7] = p.normal;
            }
            result.add(new BakedQuad(raw, tint, direction, sprite, shade, occlusion));
        }
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(final BlockState state, final RandomSource random, final ModelData data) {
        final BlockState source = this.source(data);
        return modelOf(source).getRenderTypes(source, random, ModelData.EMPTY);
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return this.getParticleIcon(ModelData.EMPTY);
    }

    @Override
    public TextureAtlasSprite getParticleIcon(final ModelData data) {
        return modelOf(this.source(data)).getParticleIcon(ModelData.EMPTY);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return true;
    }

    @Override
    public boolean isGui3d() {
        return true;
    }

    @Override
    public boolean usesBlockLight() {
        return true;
    }

    @Override
    public boolean isCustomRenderer() {
        return false;
    }

    @Override
    public ItemTransforms getTransforms() {
        return this.transforms;
    }

    @Override
    public ItemOverrides getOverrides() {
        return this.overrides;
    }
}
