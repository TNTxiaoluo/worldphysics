package dev.worldphysics;

import com.google.common.primitives.Bytes;
import com.google.common.primitives.Floats;
import com.google.common.primitives.Ints;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
//#if >=26.1
import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableMesh;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.client.renderer.v1.render.AltModelBlockRenderer;
//#endif
import net.minecraft.client.Minecraft;
//#if >=26.4
import net.minecraft.client.model.geom.builders.UVPair;
//#endif
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
//#if >=26.1
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
//#endif
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
//#if >=26.1
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
//#endif
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * All surfaces of a structure, worked out once and drawn many times. Neighbouring blocks hide and shade each other as they
 * do in the world. Only what depends on the way the structure lies is added while drawing: the light and the brightness of each side.
 */
final class StructureMesh {
    /** Position, texture and direction of each corner. */
    private static final int STRIDE = 8;
    //#if >=26.1
    private static final CardinalLighting EVEN = new CardinalLighting(1, 1, 1, 1, 1, 1);
    //#endif

    /** How bright the sides of blocks are. */
    record Sides(float down, float up, float north, float south, float west, float east) {
        static final Sides EVEN = new Sides(1, 1, 1, 1, 1, 1);

        static Sides in(final ClientLevel level) {
            //#if >=26.1
            final CardinalLighting sides = level.cardinalLighting();
            return new Sides(sides.down(), sides.up(), sides.north(), sides.south(), sides.west(), sides.east());
            //#else
            //$$ return new Sides(level.getShade(Direction.DOWN, true), level.getShade(Direction.UP, true), level.getShade(Direction.NORTH, true),
            //$$         level.getShade(Direction.SOUTH, true), level.getShade(Direction.WEST, true), level.getShade(Direction.EAST, true));
            //#endif
        }

        float of(final Direction side) {
            return switch (side) {
                case DOWN -> this.down;
                case UP -> this.up;
                case NORTH -> this.north;
                case SOUTH -> this.south;
                case WEST -> this.west;
                case EAST -> this.east;
            };
        }

        /** The same as in the world for straight sides, and in between for everything else. */
        float of(final Vector3f n) {
            final float x = n.x * n.x, y = n.y * n.y, z = n.z * n.z;
            return Math.min(1, x * (n.x > 0 ? this.east : this.west) + y * (n.y > 0 ? this.up : this.down) + z * (n.z > 0 ? this.south : this.north));
        }
    }

    /** What the mesh was made with; with other settings or textures it has to be made again. */
    //#if >=26.1
    private record Settings(BlockStateModelSet models, boolean occlusion, boolean cutoutLeaves) {
    //#else
    //$$ private record Settings(Object models, boolean occlusion, boolean cutoutLeaves) {
    //#endif
        static Settings now() {
            final Minecraft minecraft = Minecraft.getInstance();
            //#if >=26.1
            return new Settings(minecraft.getModelManager().getBlockStateModelSet(), minecraft.options.ambientOcclusion().get(), minecraft.options.cutoutLeaves().get());
            //#elseif >=1.21.11
            //$$ return new Settings(minecraft.getModelManager().getMissingBlockStateModel(), minecraft.options.ambientOcclusion().get(), minecraft.options.cutoutLeaves().get());
            //#elseif >=1.21.5
            //$$ return new Settings(minecraft.getModelManager().getMissingBlockStateModel(), minecraft.options.ambientOcclusion().get(), Minecraft.useFancyGraphics());
            //#else
            //$$ return new Settings(minecraft.getModelManager().getMissingModel(), minecraft.options.ambientOcclusion().get(), Minecraft.useFancyGraphics());
            //#endif
        }
    }

    /**
     * @param colors one for each corner
     * @param blocks the number of the block each surface belongs to, and its fixed direction for shading or -1
     */
    private record Layer(float[] corners, int[] colors, int[] blocks, byte[] shades) {
        Layer and(final Layer more) {
            return new Layer(Floats.concat(this.corners, more.corners), Ints.concat(this.colors, more.colors), Ints.concat(this.blocks, more.blocks), Bytes.concat(this.shades, more.shades));
        }
    }

    /** Writes down what would be drawn. */
    private static final class Recorder implements VertexConsumer {
        private final FloatArrayList corners = new FloatArrayList();
        private final IntArrayList colors = new IntArrayList(), blocks = new IntArrayList();
        private final ByteArrayList shades = new ByteArrayList();
        private int block;
        private float dx, dy, dz;

        Recorder of(final int block) {
            this.block = block;
            return this;
        }

        /** Everything that follows is moved by this. */
        void move(final float x, final float y, final float z) {
            this.dx = x;
            this.dy = y;
            this.dz = z;
        }

        private Recorder set(final int offset, final float value) {
            this.corners.set(this.corners.size() - STRIDE + offset, value);
            return this;
        }

        @Override
        public VertexConsumer addVertex(final float x, final float y, final float z) {
            if (this.colors.size() % 4 == 0) {
                this.blocks.add(this.block);
                //#if >=26.1
                this.shades.add((byte) -1);
                //#else
                //$$ this.shades.add((byte) (View.unshaded ? Direction.UP.ordinal() : -1));
                //$$ View.unshaded = false;
                //#endif
            }
            for (final float value : new float[]{x + this.dx, y + this.dy, z + this.dz, 0, 0, 0, 1, 0}) {
                this.corners.add(value);
            }
            this.colors.add(-1);
            return this;
        }

        @Override
        public VertexConsumer setColor(final int red, final int green, final int blue, final int alpha) {
            this.colors.set(this.colors.size() - 1, ARGB.color(alpha, red, green, blue));
            return this;
        }

        @Override
        public VertexConsumer setColor(final int color) {
            this.colors.set(this.colors.size() - 1, color);
            return this;
        }

        @Override
        public VertexConsumer setUv(final float u, final float v) {
            return this.set(3, u).set(4, v);
        }

        @Override
        public VertexConsumer setUv1(final int u, final int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(final int u, final int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(final float x, final float y, final float z) {
            return this.set(5, x).set(6, y).set(7, z);
        }

        //#if >=26.3
        @Override
        public VertexConsumer setUv3(final float u, final float v) {
            return this;
        }

        //#endif
        //#if >=1.21.11
        @Override
        public VertexConsumer setLineWidth(final float width) {
            return this;
        }

        //#endif
        /** The game says of all water that it points upwards. */
        Recorder turned() {
            final Vector3f a = new Vector3f(), b = new Vector3f();
            for (int quad = 0; quad < this.blocks.size(); quad++) {
                final int o = quad * 4 * STRIDE;
                final float x = this.corners.getFloat(o), y = this.corners.getFloat(o + 1), z = this.corners.getFloat(o + 2);
                a.set(this.corners.getFloat(o + STRIDE) - x, this.corners.getFloat(o + STRIDE + 1) - y, this.corners.getFloat(o + STRIDE + 2) - z);
                b.set(this.corners.getFloat(o + 2 * STRIDE) - x, this.corners.getFloat(o + 2 * STRIDE + 1) - y, this.corners.getFloat(o + 2 * STRIDE + 2) - z);
                a.cross(b);
                if (a.lengthSquared() < 1.0E-6F) {
                    continue;
                }
                a.normalize();
                if (a.y < 0 && y - Math.floor(y) > 0.01) {
                    a.negate(); // the surface seen from below
                }
                for (int i = 0; i < 4; i++) {
                    this.corners.set(o + i * STRIDE + 5, a.x);
                    this.corners.set(o + i * STRIDE + 6, a.y);
                    this.corners.set(o + i * STRIDE + 7, a.z);
                }
            }
            return this;
        }

        Layer layer() {
            return new Layer(this.corners.toFloatArray(), this.colors.toIntArray(), this.blocks.toIntArray(), this.shades.toByteArray());
        }
    }
    /**
     * The structure as a little world of its own.
     *
     * @param instead what is somewhere else at the moment, see Sliding
     * @param only    whether there is nothing but that
     */
    record View(FallingStructure structure, Map<BlockPos, BlockState> instead, boolean only) implements BlockAndTintGetter {
        View(final FallingStructure structure) {
            this(structure, Map.of(), false);
        }

        //#if <26.1
        //$$ /** Whether the surface that is being worked out right now looks the same from all sides, like a torch. */
        //$$ private static boolean unshaded;
        //$$
        //#endif
        private BlockPos world(final BlockPos pos) {
            return BlockPos.containing(this.structure.toWorld(Vec3.atCenterOf(pos)));
        }

        //#if >=26.1
        @Override
        public CardinalLighting cardinalLighting() {
            return EVEN;
        }
        //#else
        //$$ @Override
        //$$ public float getShade(final Direction side, final boolean shade) {
        //$$     unshaded = !shade;
        //$$     return 1; // the turned surfaces are shaded while drawing
        //$$ }
        //#endif

        @Override
        public LevelLightEngine getLightEngine() {
            return this.structure.level().getLightEngine();
        }

        @Override
        public int getBrightness(final LightLayer layer, final BlockPos pos) {
            return 15;
        }

        @Override
        public int getBlockTint(final BlockPos pos, final ColorResolver color) {
            return ((ClientLevel) this.structure.level()).getBlockTint(this.world(pos), color);
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(final BlockPos pos) {
            return null;
        }

        @Override
        public @Nullable Object getBlockEntityRenderData(final BlockPos pos) {
            final int cell = this.structure.cell(pos.getX(), pos.getY(), pos.getZ());
            return cell < 0 ? null : this.structure.sources[cell];
        }

        @Override
        public BlockState getBlockState(final BlockPos pos) {
            final BlockState other = this.instead.isEmpty() ? null : this.instead.get(pos);
            if (other != null || this.only) {
                return other != null ? other : Blocks.AIR.defaultBlockState();
            }
            final int cell = this.structure.cell(pos.getX(), pos.getY(), pos.getZ());
            return cell < 0 ? Blocks.AIR.defaultBlockState() : this.structure.states[cell];
        }

        @Override
        public FluidState getFluidState(final BlockPos pos) {
            return this.getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return this.structure.level().getHeight();
        }

        @Override
        public int getMinY() {
            return this.structure.level().getMinY();
        }
    }

    private final Settings settings;
    private final Map<ChunkSectionLayer, Layer> layers = new LinkedHashMap<>();
    /** The light at each block, looked up once per tick. */
    private int[] light = new int[0];
    private int lightTime = -1;

    private StructureMesh(final Settings settings) {
        this.settings = settings;
    }

    static StructureMesh of(final FallingStructure structure) {
        final Settings settings = Settings.now();
        if (!(structure.drawn instanceof final StructureMesh known) || !known.settings.equals(settings)) {
            final StructureMesh made = new StructureMesh(settings);
            //#if >=26.1
            made.build(structure, new View(structure, Sliding.rest(structure), false));
            //#else
            //$$ made.build(structure, new View(structure, Sliding.rest(structure), false), -1);
            //#endif
            structure.drawn = made;
            return made;
        }
        return known;
    }

    /** Only what this piston moves. */
    static StructureMesh of(final FallingStructure structure, final Sliding slide, final float left) {
        final boolean brief = slide.brief;
        final Map<BlockPos, BlockState> looks = slide.looks(left);
        if (!(slide.drawn instanceof final StructureMesh known) || brief != slide.brief) {
            final StructureMesh made = new StructureMesh(Settings.now());
            //#if >=26.1
            made.build(structure, new View(structure, looks, true));
            //#else
            //$$ made.build(structure, new View(structure, looks, true), -1);
            //#endif
            slide.drawn = made;
            return made;
        }
        return known;
    }

    /** Water, drawn by the game for the ground and moved to its place. */
    private void water(final FallingStructure structure, final View view) {
        final BlockPos origin = origin(structure);
        final Recorder out = new Recorder();
        //#if >=26.1
        final FluidRenderer renderer = new FluidRenderer(Minecraft.getInstance().getModelManager().getFluidStateModelSet());
        //#endif
        for (int i = 0; i < structure.states.length; i++) {
            final BlockPos pos = structure.block(i);
            final BlockState state = view.getBlockState(pos);
            if (!Flowing.wet(state)) {
                continue;
            }
            out.of(i).move((pos.getX() & ~15) - origin.getX(), (pos.getY() & ~15) - origin.getY(), (pos.getZ() & ~15) - origin.getZ());
            //#if >=26.4
            renderer.tesselate(view, pos, (layer, x, y, z, quad, color, brightness, light) -> {
                for (int k = 0; k < 4; k++) {
                    out.addVertex(x + quad.position(k).x(), y + quad.position(k).y(), z + quad.position(k).z()).setColor(ARGB.opaque(color)).setUv(UVPair.unpackU(quad.packedUV(k)), UVPair.unpackV(quad.packedUV(k)));
                }
            }, state, state.getFluidState());
            //#elseif >=26.1
            //$$ renderer.tesselate(view, pos, layer -> out, state, state.getFluidState());
            //#else
            //$$ Minecraft.getInstance().getBlockRenderer().renderLiquid(pos, view, out, state, state.getFluidState());
            //#endif
        }
        if (!out.blocks.isEmpty()) {
            //#if >=1.21.6
            this.layers.merge(ChunkSectionLayer.TRANSLUCENT, out.turned().layer(), Layer::and);
            //#else
            //$$ this.layers.merge(ChunkSectionLayer.translucent(), out.turned().layer(), Layer::and);
            //#endif
        }
    }

    /** The mesh is relative to the first block, since the numbers would lose their precision far out in the world. */
    static BlockPos origin(final FallingStructure structure) {
        return structure.states.length == 0 ? BlockPos.ZERO : new BlockPos(structure.cells[0], structure.cells[1], structure.cells[2]);
    }

    //#if >=26.1
    private void build(final FallingStructure structure, final View view) {
        final Renderer renderer = Renderer.get();
        final AltModelBlockRenderer blocks = renderer.altModelBlockRenderer(this.settings.occlusion, true, Minecraft.getInstance().getBlockColors());
        final MutableMesh mesh = renderer.mutableMesh();
        final BlockPos origin = origin(structure);
        final int[] ends = new int[structure.states.length];
        for (int i = 0; i < ends.length; i++) {
            final BlockPos pos = structure.block(i);
            final BlockState state = view.getBlockState(pos);
            if (state.getRenderShape() == RenderShape.MODEL) {
                blocks.tesselateBlock(mesh.emitter(), pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ(),
                        view, pos, state, this.settings.models.get(state), state.getSeed(pos));
            }
            ends[i] = mesh.size();
        }

        final int[] counts = new int[ChunkSectionLayer.values().length];
        mesh.forEach(quad -> counts[quad.chunkLayer().ordinal()]++);
        for (final ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            final int count = counts[layer.ordinal()];
            if (count > 0) {
                this.layers.put(layer, new Layer(new float[count * 4 * STRIDE], new int[count * 4], new int[count], new byte[count]));
            }
        }
        final int[] next = new int[counts.length];
        final int[] at = {0, 0};
        mesh.forEach(quad -> {
            while (at[0] >= ends[at[1]]) {
                at[1]++;
            }
            at[0]++;
            put(this.layers.get(quad.chunkLayer()), next[quad.chunkLayer().ordinal()]++, quad, at[1]);
        });
        this.water(structure, view);
    }

    private static void put(final Layer layer, final int index, final QuadView quad, final int block) {
        layer.blocks[index] = block;
        //#if >=26.3
        final Direction fixed = quad.shadeDirectionOverride();
        //#else
        //$$ final Direction fixed = quad.diffuseShade() ? null : Direction.UP;
        //#endif
        layer.shades[index] = (byte) (fixed == null ? -1 : fixed.ordinal());
        for (int i = 0; i < 4; i++) {
            final int o = (index * 4 + i) * STRIDE;
            layer.corners[o] = quad.x(i);
            layer.corners[o + 1] = quad.y(i);
            layer.corners[o + 2] = quad.z(i);
            layer.corners[o + 3] = quad.u(i);
            layer.corners[o + 4] = quad.v(i);
            layer.corners[o + 5] = quad.hasNormal(i) ? quad.normalX(i) : quad.faceNormal().x();
            layer.corners[o + 6] = quad.hasNormal(i) ? quad.normalY(i) : quad.faceNormal().y();
            layer.corners[o + 7] = quad.hasNormal(i) ? quad.normalZ(i) : quad.faceNormal().z();
            layer.colors[index * 4 + i] = quad.color(i);
        }
    }
    //#else
    //$$ /** @param only the only block to draw, with all its sides, or -1 for all of them */
    //$$ private void build(final FallingStructure structure, final View view, final int only) {
    //$$     final var blocks = Minecraft.getInstance().getBlockRenderer();
    //$$     final Map<ChunkSectionLayer, Recorder> recorders = new LinkedHashMap<>();
    //$$     final BlockPos origin = origin(structure);
    //$$     final PoseStack pose = new PoseStack();
    //$$     for (int i = 0; i < structure.states.length; i++) {
    //$$         final BlockPos pos = structure.block(i);
    //$$         final BlockState state = view.getBlockState(pos);
    //$$         if (state.getRenderShape() != RenderShape.MODEL || (only >= 0 && only != i)) {
    //$$             continue;
    //$$         }
    //$$         final int block = i;
    //$$         pose.pushPose();
    //$$         pose.translate(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ());
    //$$         View.unshaded = false;
            //#if >=1.21.5
            //$$ Renderer.get().render(blocks.getModelRenderer(), view, blocks.getBlockModel(state), state, pos, pose, layer -> recorders.computeIfAbsent(layer, l -> new Recorder()).of(block),
            //$$         only < 0, state.getSeed(pos), OverlayTexture.NO_OVERLAY);
            //#else
            //$$ final BlockState shown = structure.sources[i] != null ? structure.sources[i] : state;
            //$$ blocks.getModelRenderer().tesselateBlock(view, blocks.getBlockModel(state), state, pos, pose, recorders.computeIfAbsent(net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(shown), l -> new Recorder()).of(block),
            //$$         only < 0, net.minecraft.util.RandomSource.create(), state.getSeed(pos), OverlayTexture.NO_OVERLAY);
            //#endif
            //$$ pose.popPose();
        //$$ }
        //$$ recorders.forEach((layer, recorder) -> this.layers.put(layer, recorder.layer()));
        //$$ if (only < 0) {
        //$$     this.water(structure, view);
        //$$ }
    //$$ }
    //#endif

    Iterable<ChunkSectionLayer> layers() {
        return this.layers.keySet();
    }

    int[] light(final FallingStructure structure) {
        if (this.lightTime != structure.tickCount || this.light.length != structure.states.length) {
            this.lightTime = structure.tickCount;
            final int[] now = new int[structure.states.length];
            for (int i = 0; i < now.length; i++) {
                now[i] = light(structure, i);
            }
            this.light = now;
        }
        return this.light;
    }

    private static int light(final FallingStructure structure, final int cell) {
        final BlockPos at = BlockPos.containing(structure.middle(cell));
        final int glow = structure.states[cell].getLightEmission();
        return LightCoordsUtil.pack(Math.max(glow, brightness(structure, LightLayer.BLOCK, at)), brightness(structure, LightLayer.SKY, at));
    }

    private static int brightness(final FallingStructure structure, final LightLayer layer, final BlockPos at) {
        final int light = structure.level().getBrightness(layer, at);
        return light > 0 ? light : structure.level().getBrightness(layer, at.above()); // sunk into the ground a little
    }

    /** @param turn how the structure lies, for the brightness of its sides */
    void draw(final ChunkSectionLayer which, final PoseStack.Pose pose, final VertexConsumer buffer, final int[] light, final Quaternionfc turn, final Sides sides) {
        final Layer layer = this.layers.get(which);
        final Vector3f place = new Vector3f(), normal = new Vector3f();
        for (int quad = 0; quad < layer.blocks.length; quad++) {
            final int bright = layer.blocks[quad] < light.length ? light[layer.blocks[quad]] : LightCoordsUtil.FULL_SKY;
            final int fixed = layer.shades[quad];
            for (int i = 0; i < 4; i++) {
                final int corner = quad * 4 + i, o = corner * STRIDE;
                final float[] c = layer.corners;
                pose.pose().transformPosition(c[o], c[o + 1], c[o + 2], place);
                turn.transform(c[o + 5], c[o + 6], c[o + 7], normal);
                final float shade = fixed >= 0 ? sides.of(Direction.values()[fixed]) : sides.of(normal);
                pose.transformNormal(c[o + 5], c[o + 6], c[o + 7], normal);
                buffer.addVertex(place.x, place.y, place.z, ARGB.scaleRGB(layer.colors[corner], shade), c[o + 3], c[o + 4], OverlayTexture.NO_OVERLAY, bright, normal.x, normal.y, normal.z);
            }
        }
    }

    //#if >=26.1
    /** One block on its own, for the cracks. */
    static net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh single(final FallingStructure structure, final BlockPos pos, final BlockState state) {
        final MutableMesh mesh = Renderer.get().mutableMesh();
        Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state).emitQuads(mesh.emitter(), new View(structure), pos, state,
                RandomSource.create(state.getSeed(pos)), side -> false);
        return mesh.immutableCopy();
    }
    //#else
    //$$ /** One block on its own, for the cracks. */
    //$$ static StructureMesh single(final FallingStructure structure, final int cell) {
    //$$     final StructureMesh made = new StructureMesh(Settings.now());
    //$$     made.build(structure, new View(structure), cell);
    //$$     return made;
    //$$ }
    //#endif
}