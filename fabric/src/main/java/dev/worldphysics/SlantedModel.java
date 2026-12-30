package dev.worldphysics;

import com.mojang.serialization.MapCodec;
//#if >=1.21.5
import net.fabricmc.fabric.api.client.model.loading.v1.CustomUnbakedBlockStateModel;
//#endif
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.ShadeMode;
//#if >=26.1
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
//#endif
//#if >=26.1.2
import net.fabricmc.fabric.api.client.rendering.v1.BlockTintsFactory;
//#endif
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.Minecraft;
//#if >=26.1
import net.minecraft.client.color.block.BlockTintSource;
//#endif
//#if >=26.4
import net.minecraft.client.core.registries.BuiltInClientRegistries;
//#elseif >=1.21.4
//$$ import net.minecraft.client.renderer.item.ItemModels;
//#endif
//#if >=1.21.11
import net.minecraft.client.model.geom.builders.UVPair;
//#endif
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
//#if >=1.21.5
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
//#endif
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.geometry.BakedQuad;
//#if >=26.1
import net.minecraft.client.resources.model.sprite.Material;
//#endif
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/** Takes the model of the original block, clips it along the slanted cuts and closes the holes. */
final class SlantedModel implements BlockStateModel {
    /** Depth of the cut per unit of height for none, one, two and three quarters. */
    private static final double[] SLOPES = {0, 0.5, 1, 2};

    private record Key(BlockState shape, BlockState source) {
    }

    private record Vertex(double x, double y, double z, double u, double v) {
        Vertex toward(final Vertex other, final double t) {
            return new Vertex(this.x + (other.x - this.x) * t, this.y + (other.y - this.y) * t, this.z + (other.z - this.z) * t,
                    this.u + (other.u - this.u) * t, this.v + (other.v - this.v) * t);
        }
    }

    /**
     * @param cull the side of the block it lies on, if a neighbour can hide it
     * @param slope the direction a fresh surface points to, or null for what is left of the original
     */
    record Piece(BakedQuad quad, @Nullable Direction cull, boolean occlusion, @Nullable Vec3 slope) {
    }

    //#if >=1.21.5
    private record Unbaked() implements CustomUnbakedBlockStateModel {
        static final MapCodec<Unbaked> CODEC = MapCodec.unit(new Unbaked());

        @Override
        public MapCodec<Unbaked> codec() {
            return CODEC;
        }

        @Override
        public BlockStateModel bake(final ModelBaker baker) {
            return new SlantedModel(); // the other models may not be ready yet, so they are looked up when the first block is drawn
        }

        @Override
        public void resolveDependencies(final Resolver resolver) {
        }
    }
    //#elseif >=1.21.4
    //$$ private record Unbaked(BlockState state) implements net.minecraft.client.renderer.block.model.UnbakedBlockStateModel {
    //$$     @Override
    //$$     public BlockStateModel bake(final ModelBaker baker) {
    //$$         return new SlantedModel(this.state); // the other models may not be ready yet, so they are looked up when the first block is drawn
    //$$     }
    //$$
    //$$     @Override
    //$$     public Object visualEqualityGroup(final BlockState which) {
    //$$         return this;
    //$$     }
    //$$
    //$$     @Override
    //$$     public void resolveDependencies(final Resolver resolver) {
    //$$     }
    //$$ }
    //#else
    //$$ private record Unbaked(BlockState state) implements net.minecraft.client.resources.model.UnbakedModel {
    //$$     @Override
    //$$     public BlockStateModel bake(final ModelBaker baker, final java.util.function.Function<net.minecraft.client.resources.model.Material, TextureAtlasSprite> sprites,
    //$$                                 final net.minecraft.client.resources.model.ModelState how) {
    //$$         return new SlantedModel(this.state); // the other models may not be ready yet, so they are looked up when the first block is drawn
    //$$     }
    //$$
    //$$     @Override
    //$$     public void resolveDependencies(final Resolver resolver) {
    //$$     }
    //$$ }
    //#endif
    //#if <1.21.5
    //$$
    //$$ private final BlockState shown;
    //$$
    //$$ private SlantedModel(final BlockState shown) {
    //$$     this.shown = shown;
    //$$ }
    //#endif

    private final Map<Key, List<Piece>> cache = new ConcurrentHashMap<>();

    static void init() {
        //#if >=1.21.5
        CustomUnbakedBlockStateModel.register(WorldPhysics.id("slanted"), Unbaked.CODEC);
        //#else
        //$$ net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin.register(plugin -> {
        //$$     final List<net.minecraft.world.level.block.Block> blocks = new ArrayList<>(Chopping.NOTCHED.values());
        //$$     blocks.add(SlantedBlocks.BLOCK);
        //$$     for (final var block : blocks) {
        //$$         plugin.registerBlockStateResolver(block, one -> block.getStateDefinition().getPossibleStates().forEach(state -> one.setModel(state, new Unbaked(state))));
        //$$     }
            //#if <1.21.4
            //$$ plugin.modifyModelOnLoad().register((model, context) -> QuarterModel.unbaked(context.resourceId(), model));
            //#endif
        //$$ });
        //#endif
        //#if >=26.4
        Registry.register(BuiltInClientRegistries.ITEM_MODEL_TYPE, WorldPhysics.id("quarter"), QuarterItemModel.Unbaked.CODEC);
        //#elseif >=1.21.5
        //$$ ItemModels.ID_MAPPER.put(WorldPhysics.id("quarter"), QuarterItemModel.Unbaked.CODEC);
        //#elseif >=1.21.4
        //$$ ItemModels.ID_MAPPER.put(WorldPhysics.id("quarter"), QuarterModel.Unbaked.CODEC);
        //#else
        //$$ net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register(QuarterModel::color, SlantedBlocks.PIECE);
        //#endif
        //#if >=26.1.2
        BlockColorRegistry.register((state, level, pos, colors) -> {
            final BlockState source = source(state, level, pos);
            final BlockTintsFactory factory = BlockColorRegistry.getFactory(source);
            if (factory != null) {
                factory.collect(source, level, pos, colors);
            } else {
                for (final BlockTintSource tint : Minecraft.getInstance().getBlockColors().getTintSources(source)) {
                    colors.add(tint.colorInWorld(source, level, pos));
                }
            }
        }, SlantedBlocks.BLOCK);
        //#elseif >=26.1
        //$$ BlockColorRegistry.register(java.util.stream.IntStream.range(0, 4).<BlockTintSource>mapToObj(Tint::new).toList(), SlantedBlocks.BLOCK);
        //#else
        //$$ net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.BLOCK.register((state, level, pos, tint) -> level == null || pos == null ? -1
        //$$         : Minecraft.getInstance().getBlockColors().getColor(source(state, level, pos), level, pos, tint), SlantedBlocks.BLOCK);
        //#endif
    }

    //#if >=26.1 && <26.1.2
    //$$ /** The colour the original block has at this place. */
    //$$ private record Tint(int index) implements BlockTintSource {
    //$$     @Override
    //$$     public int color(final BlockState state) {
    //$$         return -1;
    //$$     }
    //$$
    //$$     @Override
    //$$     public int colorInWorld(final BlockState state, final BlockAndTintGetter level, final BlockPos pos) {
    //$$         final BlockState source = source(state, level, pos);
    //$$         final List<BlockTintSource> tints = Minecraft.getInstance().getBlockColors().getTintSources(source);
    //$$         return this.index < tints.size() ? tints.get(this.index).colorInWorld(source, level, pos) : -1;
    //$$     }
    //$$ }
    //$$
    //#endif

    static BlockStateModel modelOf(final BlockState source) {
        //#if >=26.1
        return Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(source);
        //#else
        //$$ return Minecraft.getInstance().getBlockRenderer().getBlockModel(source);
        //#endif
    }

    /** The block it was before anybody cut it. */
    private static BlockState source(final BlockState state, final BlockAndTintGetter level, final BlockPos pos) {
        if (!(state.getBlock() instanceof SlantedBlock)) {
            return state.getBlock() instanceof final NotchedLogBlock notched
                    ? notched.log().defaultBlockState().setValue(RotatedPillarBlock.AXIS, state.getValue(NotchedLogBlock.AXIS)) : Blocks.STONE.defaultBlockState();
        }
        if (level.getBlockEntityRenderData(pos) instanceof final BlockState source) {
            return source;
        }
        // The cracks are drawn without a world.
        final Minecraft minecraft = Minecraft.getInstance();
        //#if >=26.1
        final boolean nowhere = level == BlockAndTintGetter.EMPTY;
        //#else
        //$$ final boolean nowhere = level == net.minecraft.world.level.EmptyBlockAndTintGetter.INSTANCE;
        //#endif
        return nowhere && minecraft.level != null && minecraft.isSameThread() ? SlantedBlock.source(minecraft.level, pos) : Blocks.STONE.defaultBlockState();
    }

    //#if <26.1
    //$$ /** Always says it, never leaves it to the default: Sodium 0.6 does not know one while it draws cracks and stops the game. */
    //$$ private static TriState shaded(final Piece piece, final BlockAndTintGetter level, final BlockState state) {
    //$$     return piece.occlusion && level != net.minecraft.world.level.EmptyBlockAndTintGetter.INSTANCE && Minecraft.useAmbientOcclusion() && state.getLightEmission() == 0 ? TriState.TRUE : TriState.FALSE;
    //$$ }
    //$$
    //#endif
    //#if >=1.21.5
    @Override
    //#endif
    public void emitQuads(final QuadEmitter emitter, final BlockAndTintGetter level, final BlockPos pos, final BlockState state, final RandomSource random, final Predicate<Direction> cullTest) {
        for (final Piece piece : this.cache.computeIfAbsent(new Key(state, source(state, level, pos)), key -> build(key.shape, key.source))) {
            if (piece.cull != null && cullTest.test(piece.cull)) {
                continue;
            }
            //#if >=1.21.6
            emitter.cullFace(piece.cull);
            emitter.fromBakedQuad(piece.quad);
            //#if <26.1
            //$$ emitter.renderLayer(net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(source(state, level, pos)));
            //#endif
            //#if >=26.1
            emitter.ambientOcclusion(piece.occlusion ? TriState.DEFAULT : TriState.FALSE);
            //#else
            //$$ emitter.ambientOcclusion(shaded(piece, level, state));
            //#endif
            emitter.shadeMode(piece.slope == null ? ShadeMode.VANILLA : ShadeMode.ENHANCED);
            //#else
            //$$ emitter.fromVanilla(piece.quad, net.fabricmc.fabric.api.renderer.v1.Renderer.get().materialFinder()
            //$$         .blendMode(net.fabricmc.fabric.api.renderer.v1.material.BlendMode.fromRenderLayer(net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(source(state, level, pos))))
            //$$         .ambientOcclusion(shaded(piece, level, state)).shadeMode(piece.slope == null ? ShadeMode.VANILLA : ShadeMode.ENHANCED).find(), piece.cull);
            //#endif
            if (piece.slope != null) {
                for (int i = 0; i < 4; i++) {
                    emitter.normal(i, (float) piece.slope.x, (float) piece.slope.y, (float) piece.slope.z);
                }
            }
            emitter.emit();
        }
    }

    //#if >=1.21.5
    @Override
    public Object createGeometryKey(final BlockAndTintGetter level, final BlockPos pos, final BlockState state, final RandomSource random) {
        return new Key(state, source(state, level, pos));
    }
    //#elseif >=1.21.4
    //$$ @Override
    //$$ public void emitBlockQuads(final QuadEmitter emitter, final BlockAndTintGetter level, final BlockState state, final BlockPos pos,
    //$$                            final java.util.function.Supplier<RandomSource> random, final Predicate<Direction> cullTest) {
    //$$     this.emitQuads(emitter, level, pos, state, random.get(), cullTest);
    //$$ }
    //#else
    //$$ @Override
    //$$ public void emitBlockQuads(final BlockAndTintGetter level, final BlockState state, final BlockPos pos, final java.util.function.Supplier<RandomSource> random,
    //$$                            final net.fabricmc.fabric.api.renderer.v1.render.RenderContext context) {
    //$$     this.emitQuads(context.getEmitter(), level, pos, state, random.get(), context::isFaceCulled);
    //$$ }
    //#endif

    //#if >=26.1
    @Override
    public Material.Baked particleMaterial(final BlockAndTintGetter level, final BlockPos pos, final BlockState state) {
        return modelOf(source(state, level, pos)).particleMaterial();
    }

    @Override
    public int materialFlags(final BlockAndTintGetter level, final BlockPos pos, final BlockState state, final RandomSource random) {
        return modelOf(source(state, level, pos)).materialFlags();
    }

    //#elseif >=1.21.5
    //$$ @Override
    //$$ public TextureAtlasSprite particleSprite(final BlockAndTintGetter level, final BlockPos pos, final BlockState state) {
    //$$     return modelOf(source(state, level, pos)).particleIcon();
    //$$ }
    //$$
    //$$ @Override
    //$$ public TextureAtlasSprite particleIcon() {
    //$$     return modelOf(Blocks.STONE.defaultBlockState()).particleIcon();
    //$$ }
    //$$
    //#endif
    //#if >=1.21.5
    /** Without knowing the block there is nothing to draw. */
    @Override
    public void collectParts(final RandomSource random, final List<BlockStateModelPart> parts) {
    }
    //#else
    //$$ /** Without knowing the block there is nothing to draw. */
    //$$ @Override
    //$$ public List<BakedQuad> getQuads(final @Nullable BlockState state, final @Nullable Direction side, final RandomSource random) {
    //$$     return List.of();
    //$$ }
    //$$
    //$$ @Override
    //$$ public boolean isVanillaAdapter() {
    //$$     return false;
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
    //#if <1.21.4
    //$$ @Override
    //$$ public boolean isCustomRenderer() {
    //$$     return false;
    //$$ }
    //$$
    //#endif
    //$$ /** What a cut block other than a log was, only the world knows, see TerrainParticleMixin. */
    //$$ @Override
    //$$ public TextureAtlasSprite getParticleIcon() {
    //$$     return modelOf(this.shown.getBlock() instanceof final NotchedLogBlock log && !(log instanceof SlantedBlock) ? log.log().defaultBlockState() : Blocks.STONE.defaultBlockState()).getParticleIcon();
    //$$ }
    //$$
    //$$ @Override
    //$$ public net.minecraft.client.renderer.block.model.ItemTransforms getTransforms() {
    //$$     return net.minecraft.client.renderer.block.model.ItemTransforms.NO_TRANSFORMS;
    //$$ }
    //#endif

    //#if >=26.1
    @Override
    public Material.Baked particleMaterial() {
        return modelOf(Blocks.STONE.defaultBlockState()).particleMaterial();
    }

    @Override
    public int materialFlags() {
        return 0;
    }

    //#endif
    //#if >=26.1
    /** Everything about a surface that has nothing to do with its shape. */
    private record Look(BakedQuad.MaterialInfo info) {
        static Look of(final BakedQuad quad) {
            return new Look(quad.materialInfo());
        }

        static Look fresh(final TextureAtlasSprite sprite, final int tint) {
            return new Look(BakedQuad.MaterialInfo.of(new Material.Baked(sprite, false), sprite.contents().transparency(), tint,
                    //#if >=26.3
                    null, 0));
                    //#else
                    //$$ true, 0));
                    //#endif
        }

        TextureAtlasSprite sprite() {
            return this.info.sprite();
        }

        int tint() {
            return this.info.tintIndex();
        }

        BakedQuad quad(final Vertex[] c, final Direction direction) {
            return new BakedQuad(at(c[0]), at(c[1]), at(c[2]), at(c[3]), uv(c[0]), uv(c[1]), uv(c[2]), uv(c[3]), direction, this.info);
        }
    }
    //#elseif >=1.21.11
    //$$ /** Everything about a surface that has nothing to do with its shape. */
    //$$ record Look(TextureAtlasSprite sprite, int tint, boolean shade, int glow) {
    //$$     static Look of(final BakedQuad quad) {
    //$$         return new Look(quad.sprite(), quad.tintIndex(), quad.shade(), quad.lightEmission());
    //$$     }
    //$$
    //$$     static Look fresh(final TextureAtlasSprite sprite, final int tint) {
    //$$         return new Look(sprite, tint, true, 0);
    //$$     }
    //$$
    //$$     BakedQuad quad(final Vertex[] c, final Direction direction) {
    //$$         return new BakedQuad(at(c[0]), at(c[1]), at(c[2]), at(c[3]), uv(c[0]), uv(c[1]), uv(c[2]), uv(c[3]), this.tint, direction, this.sprite, this.shade, this.glow);
    //$$     }
    //$$ }
    //#else
    //$$ /** Everything about a surface that has nothing to do with its shape. */
    //$$ record Look(TextureAtlasSprite sprite, int tint, boolean shade, int glow) {
    //$$     static Look of(final BakedQuad quad) {
    //$$         return new Look(quad.sprite(), quad.tintIndex(), quad.shade(), quad.lightEmission());
    //$$     }
    //$$
    //$$     static Look fresh(final TextureAtlasSprite sprite, final int tint) {
    //$$         return new Look(sprite, tint, true, 0);
    //$$     }
    //$$
    //$$     BakedQuad quad(final Vertex[] c, final Direction direction) {
    //$$         final int[] raw = new int[4 * STRIDE];
    //$$         final Vector3f normal = at(c[1]).sub(at(c[0])).cross(at(c[2]).sub(at(c[0])));
    //$$         if (normal.lengthSquared() < 1.0E-12F) {
    //$$             normal.set(at(c[2]).sub(at(c[0])).cross(at(c[3]).sub(at(c[0]))));
    //$$         }
    //$$         normal.normalize();
    //$$         for (int k = 0; k < 4; k++) {
    //$$             final int o = k * STRIDE;
    //$$             raw[o] = Float.floatToRawIntBits((float) c[k].x);
    //$$             raw[o + 1] = Float.floatToRawIntBits((float) c[k].y);
    //$$             raw[o + 2] = Float.floatToRawIntBits((float) c[k].z);
    //$$             raw[o + 3] = -1;
    //$$             raw[o + 4] = Float.floatToRawIntBits((float) c[k].u);
    //$$             raw[o + 5] = Float.floatToRawIntBits((float) c[k].v);
    //$$             raw[o + 7] = ((int) (normal.x * 127) & 0xFF) | (((int) (normal.y * 127) & 0xFF) << 8) | (((int) (normal.z * 127) & 0xFF) << 16);
    //$$         }
    //$$         return new BakedQuad(raw, this.tint, direction, this.sprite, this.shade, this.glow);
    //$$     }
    //$$ }
    //$$
    //$$ /** Numbers for each corner of a surface. */
    //$$ private static final int STRIDE = 8;
    //#endif

    private static Vector3f at(final Vertex p) {
        return new Vector3f((float) p.x, (float) p.y, (float) p.z);
    }

    //#if >=1.21.11
    private static long uv(final Vertex p) {
        return UVPair.pack((float) p.u, (float) p.v);
    }

    private static Vertex corner(final BakedQuad quad, final int i) {
        return new Vertex(quad.position(i).x(), quad.position(i).y(), quad.position(i).z(), UVPair.unpackU(quad.packedUV(i)), UVPair.unpackV(quad.packedUV(i)));
    }
    //#else
    //$$ private static Vertex corner(final BakedQuad quad, final int i) {
    //$$     final int[] raw = quad.vertices();
    //$$     final int o = i * STRIDE;
    //$$     return new Vertex(Float.intBitsToFloat(raw[o]), Float.intBitsToFloat(raw[o + 1]), Float.intBitsToFloat(raw[o + 2]), Float.intBitsToFloat(raw[o + 4]), Float.intBitsToFloat(raw[o + 5]));
    //$$ }
    //#endif

    private static TextureAtlasSprite particle(final BlockStateModel model) {
        //#if >=26.1
        return model.particleMaterial().sprite();
        //#else
        //$$ return model.particleIcon();
        //#endif
    }

    static List<Piece> build(final BlockState shape, final BlockState source) {
        final BlockStateModel model = modelOf(source);
        //#if >=1.21.5
        final List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(42), parts);
        //#else
        //$$ final List<BlockStateModel> parts = List.of(model);
        //#endif
        final List<Piece> result = new ArrayList<>();
        TextureAtlasSprite inside = particle(model);
        for (final var part : parts) {
            for (int side = 0; side <= Direction.values().length; side++) {
                final Direction direction = side == Direction.values().length ? null : Direction.values()[side];
                //#if >=1.21.5
                final List<BakedQuad> quads = part.getQuads(direction);
                //#else
                //$$ final List<BakedQuad> quads = part.getQuads(source, direction, RandomSource.create(42));
                //#endif
                for (final BakedQuad quad : quads) {
                    if (direction != null && !(shape.getBlock() instanceof SlantedBlock) && direction.getAxis() == shape.getValue(NotchedLogBlock.AXIS)) {
                        inside = Look.of(quad).sprite(); // the rings of a log
                    }
                    final List<Vertex> polygon = new ArrayList<>();
                    for (int i = 0; i < 4; i++) {
                        polygon.add(corner(quad, i));
                    }
                    final List<Vertex> rest = cut(polygon, shape, -1);
                    if (rest.equals(polygon)) {
                        result.add(new Piece(quad, direction, part.useAmbientOcclusion(), null));
                    } else {
                        emit(result, rest, quad.direction(), direction, Look.of(quad), part.useAmbientOcclusion(), null);
                    }
                }
            }
        }
        // Leaves and the like are grey pictures that get their colour from the place where they grow.
        final TextureAtlasSprite shown = inside;
        final int tint = result.stream().map(piece -> Look.of(piece.quad)).filter(look -> look.sprite() == shown).mapToInt(Look::tint).max().orElse(-1);
        slopes(result, shape, inside, tint);
        return List.copyOf(result);
    }

    /** The fresh surfaces, showing what the block breaks into. */
    private static void slopes(final List<Piece> result, final BlockState shape, final TextureAtlasSprite sprite, final int tint) {
        final Look look = Look.fresh(sprite, tint);
        final Vec3 up = Vec3.atLowerCornerOf(NotchedLogBlock.up(shape).getUnitVec3i());
        for (int i = 0; i < 4; i++) {
            final double slope = SLOPES[NotchedLogBlock.level(shape, i)];
            if (slope == 0) {
                continue;
            }
            final Vec3 side = Vec3.atLowerCornerOf(NotchedLogBlock.side(shape, i).getUnitVec3i());
            final Vec3 along = up.cross(side);
            final Vec3 normal = side.add(up.scale(slope)).normalize();
            final double top = Math.min(1, 1 / slope);
            final List<Vertex> polygon = new ArrayList<>();
            for (final double[] c : new double[][]{{0, 0}, {1, 0}, {1, top}, {0, top}}) {
                final Vec3 p = new Vec3(0.5, 0.5, 0.5).add(along.scale(c[0] - 0.5)).add(up.scale(c[1] - 0.5)).add(side.scale(0.5 - c[1] * slope));
                polygon.add(new Vertex(p.x, p.y, p.z, sprite.getU((float) c[0]), sprite.getV((float) (1 - c[1] / top))));
            }
            emit(result, cut(polygon, shape, i), Direction.getApproximateNearest(normal), null, look, true, normal);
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

    private static void emit(final List<Piece> result, final List<Vertex> polygon, final Direction direction, final @Nullable Direction cull,
                             final Look look, final boolean occlusion, final @Nullable Vec3 slope) {
        for (int i = 1; i + 1 < polygon.size(); i += 2) {
            final Vertex[] corners = {polygon.getFirst(), polygon.get(i), polygon.get(i + 1), polygon.get(Math.min(i + 2, polygon.size() - 1))};
            result.add(new Piece(look.quad(corners, direction), cull, occlusion, slope));
        }
    }
}