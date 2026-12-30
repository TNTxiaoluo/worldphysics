package dev.worldphysics;

import com.mojang.blaze3d.vertex.PoseStack;
//#if <26.1
//$$ import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
//#endif
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
//#if >=26.1
import net.fabricmc.fabric.api.client.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.client.renderer.v1.render.ChunkSectionLayerHelper;
//#elseif >=1.21.5
//$$ import net.fabricmc.fabric.api.renderer.v1.render.RenderLayerHelper;
//#endif
import net.minecraft.client.Minecraft;
//#if >=26.4
import net.minecraft.client.core.registries.BuiltInClientRegistries;
//#endif
import net.minecraft.client.multiplayer.ClientLevel;
//#if <26.2
//$$ import net.minecraft.client.renderer.ShapeRenderer;
//#endif
//#if >=1.21.9
import net.minecraft.client.renderer.SubmitNodeCollector;
//#endif
//#if <26.1
//$$ import net.minecraft.client.renderer.MultiBufferSource;
//#endif
//#if <26.1
//$$ import net.minecraft.client.renderer.Sheets;
//#endif
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
//#if >=1.21.9
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
//#endif
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
//#if >=1.21.9
import net.minecraft.client.renderer.state.level.CameraRenderState;
//#else
//$$ import net.minecraft.client.renderer.texture.OverlayTexture;
//#endif
//#if <26.1
//$$ import net.minecraft.client.resources.model.ModelBakery;
//#endif
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class FallingStructureRenderer extends EntityRenderer<FallingStructure, FallingStructureRenderer.State> {
    /** Blocks of other mods that need the world around them to be drawn. */
    private static final Set<Block> NOT_ALONE = new HashSet<>();
    private static final int OUTLINE = ARGB.black(102);

    private record Part(StructureMesh mesh, Vec3 at) {
    }

    static final class State extends EntityRenderState {
        final Quaternionf turn = new Quaternionf();
        /** The first block, seen from the centre of mass. */
        Vec3 start = Vec3.ZERO;
        /** The structure itself, and what pistons move in it. */
        final List<Part> parts = new ArrayList<>();
        int[] light = new int[0];
        StructureMesh.Sides sides = StructureMesh.Sides.EVEN;
        final List<Extra> extras = new ArrayList<>();
        /** The block somebody aims at, seen from the first one. */
        Vec3 aimed = Vec3.ZERO;
        @Nullable VoxelShape outline;
        int stage;
        //#if >=26.1
        @Nullable Mesh cracks;
        boolean translucent;
        //#else
        //$$ @Nullable StructureMesh cracks;
        //#endif
    }

    //#if >=26.1 && <26.2
    //$$ /** Surfaces that are already known, as a model. */
    //$$ record Ready(Mesh mesh) implements net.minecraft.client.renderer.block.dispatch.BlockStateModel {
    //$$     @Override
    //$$     public void emitQuads(final net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter emitter, final net.minecraft.client.renderer.block.BlockAndTintGetter level, final BlockPos pos,
    //$$                           final BlockState state, final net.minecraft.util.RandomSource random, final java.util.function.Predicate<net.minecraft.core.Direction> cullTest) {
    //$$         this.mesh.outputTo(emitter);
    //$$     }
    //$$
    //$$     @Override
    //$$     public void collectParts(final net.minecraft.util.RandomSource random, final List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts) {
    //$$     }
    //$$
    //$$     @Override
    //$$     public net.minecraft.client.resources.model.sprite.Material.Baked particleMaterial() {
    //$$         return Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()).particleMaterial();
    //$$     }
    //$$
    //$$     @Override
    //$$     public int materialFlags() {
    //$$         return 0;
    //$$     }
    //$$ }
    //$$
    //#endif
    /** Chests, beds and the like know best how they look. */
    //#if >=1.21.9
    private record Extra(Vec3 at, BlockEntityRenderState state) {
    }
    //#else
    //$$ private record Extra(Vec3 at, BlockEntity shown, BlockEntityRenderer<BlockEntity> renderer, float partial, int light) {
    //$$ }
    //#endif

    //#if <1.21.9
    //$$ /** The glass of this frame, see below. */
    //$$ private static final List<java.util.function.Consumer<MultiBufferSource>> LATER = new ArrayList<>();
    //$$
    //#endif
    //#if <26.2
    //$$ /** Glass hides whatever is drawn behind it afterwards, so everything solid has to come first. Later versions see to it themselves. */
    //$$ private static boolean seeThrough(final ChunkSectionLayer layer) {
        //#if >=26.1
        //$$ return layer == ChunkSectionLayer.TRANSLUCENT;
        //#elseif >=1.21.6
        //$$ return layer == ChunkSectionLayer.TRANSLUCENT || layer == ChunkSectionLayer.TRIPWIRE;
        //#else
        //$$ return layer == ChunkSectionLayer.translucent() || layer == ChunkSectionLayer.tripwire();
        //#endif
    //$$ }
    //$$
    //#endif
    //#if >=1.21.9 && <26.1
    //$$ /** Chests, beds and signs are kept until the end, which is too late for glass in front of them. */
    //$$ private static void drawWaiting() {
    //$$     final MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
    //$$     buffers.endBatch(Sheets.solidBlockSheet());
    //$$     buffers.endBatch(Sheets.cutoutBlockSheet());
    //$$     buffers.endBatch(Sheets.bedSheet());
    //$$     buffers.endBatch(Sheets.shulkerBoxSheet());
    //$$     buffers.endBatch(Sheets.signSheet());
    //$$     buffers.endBatch(Sheets.hangingSignSheet());
    //$$     buffers.endBatch(Sheets.chestSheet());
    //$$     buffers.endBatch(Sheets.bannerSheet());
    //$$ }
    //$$
    //#endif
    private FallingStructureRenderer(final EntityRendererProvider.Context context) {
        super(context);
    }

    static void init() {
        //#if >=26.4
        EntityRenderers.register(BuiltInClientRegistries.ENTITY_RENDERER, FallingStructure.TYPE, FallingStructureRenderer::new);
        //#elseif <1.21.9
        //$$ net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(FallingStructure.TYPE, FallingStructureRenderer::new);
        //#else
        //$$ EntityRenderers.register(FallingStructure.TYPE, FallingStructureRenderer::new);
        //#endif
        //#if <1.21.9
        //$$ net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> { // everything solid is there by now, and the water of the world is not
        //$$     final MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        //$$     if (!LATER.isEmpty()) {
        //$$         buffers.endBatch(Sheets.bannerSheet());
        //$$     }
        //$$     LATER.forEach(glass -> glass.accept(buffers));
        //$$     LATER.clear();
        //$$ });
        //#endif
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof final FallingStructure structure) {
                Structures.join(structure);
            }
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof final FallingStructure structure) {
                Structures.leave(structure);
            }
        });
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(final FallingStructure entity, final State state, final float partial) {
        super.extractRenderState(entity, state, partial);
        final Minecraft minecraft = Minecraft.getInstance();
        final BlockPos origin = StructureMesh.origin(entity);
        entity.before.slerp(entity.now, partial, state.turn);
        state.start = new Vec3(origin.getX() - entity.center.x, origin.getY() - entity.center.y, origin.getZ() - entity.center.z);
        if (entity.slides.removeIf(slide -> slide.left(entity, partial) <= 0)) {
            entity.drawn = null;
        }
        final StructureMesh mesh = StructureMesh.of(entity);
        state.parts.clear();
        state.parts.add(new Part(mesh, Vec3.ZERO));
        for (final Sliding slide : entity.slides) {
            final float left = slide.left(entity, partial);
            state.parts.add(new Part(StructureMesh.of(entity, slide, left), new Vec3(slide.to.getStepX(), slide.to.getStepY(), slide.to.getStepZ()).scale(-left)));
        }
        state.light = mesh.light(entity);
        state.sides = StructureMesh.Sides.in((ClientLevel) entity.level());
        state.extras.clear();
        for (int i = 0; i < entity.states.length; i++) {
            if (entity.states[i].getBlock() instanceof final EntityBlock block && !(block instanceof SlantedBlock) && !NOT_ALONE.contains(entity.states[i].getBlock())) {
                final BlockPos pos = new BlockPos(entity.cells[3 * i], entity.cells[3 * i + 1], entity.cells[3 * i + 2]);
                //#if >=1.21.9
                final BlockEntityRenderState extra = extra(entity, block, entity.states[i], pos, partial);
                if (extra != null) {
                    extra.lightCoords = state.light[i];
                    state.extras.add(new Extra(Vec3.atLowerCornerOf(pos.subtract(origin)), extra));
                }
                //#else
                //$$ final BlockEntity shown = shown(entity, block, entity.states[i], pos);
                //$$ final BlockEntityRenderer<BlockEntity> renderer = shown == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(shown);
                //$$ if (renderer != null) {
                //$$     state.extras.add(new Extra(Vec3.atLowerCornerOf(pos.subtract(origin)), shown, renderer, partial, state.light[i]));
                //$$ }
                //#endif
            }
        }

        state.outline = null;
        state.cracks = null;
        final BlockPos aimed = HittingClient.target == entity && HittingClient.aim != null ? HittingClient.aim.getBlockPos() : null;
        final int cell = aimed == null ? -1 : entity.cell(aimed.getX(), aimed.getY(), aimed.getZ());
        if (cell >= 0) {
            final BlockState block = entity.states[cell];
            state.aimed = Vec3.atLowerCornerOf(aimed.subtract(origin));
            state.outline = minecraft.gui.hud.isHidden() ? null : block.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (HittingClient.progress > 0) {
                state.stage = Math.min(9, (int) (HittingClient.progress * 10));
                //#if >=26.1
                state.cracks = StructureMesh.single(entity, aimed, block);
                state.translucent = false;
                state.cracks.forEach(quad -> state.translucent |= quad.chunkLayer() == ChunkSectionLayer.TRANSLUCENT);
                //#else
                //$$ state.cracks = StructureMesh.single(entity, cell);
                //#endif
            }
        }
    }

    private static @Nullable BlockEntity shown(final FallingStructure structure, final EntityBlock block, final BlockState state, final BlockPos pos) {
        return structure.shown.computeIfAbsent(pos, p -> {
            final BlockEntity made = block.newBlockEntity(pos, state);
            if (made != null) {
                made.setLevel(structure.level());
            }
            return made;
        });
    }

    //#if >=1.21.9
    private static @Nullable BlockEntityRenderState extra(final FallingStructure structure, final EntityBlock block, final BlockState state, final BlockPos pos, final float partial) {
        try {
            final BlockEntity shown = shown(structure, block, state, pos);
            final BlockEntityRenderer<BlockEntity, BlockEntityRenderState> renderer = shown == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(shown);
            if (renderer == null) {
                return null;
            }
            final BlockEntityRenderState result = renderer.createRenderState();
            renderer.extractRenderState(shown, result, partial, Vec3.atCenterOf(pos), null);
            return result;
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.warn("{} cannot be drawn in a structure as usual", state, e);
            NOT_ALONE.add(state.getBlock());
            return null;
        }
    }

    @Override
    public void submit(final State state, final PoseStack pose, final SubmitNodeCollector collector, final CameraRenderState camera) {
        super.submit(state, pose, collector, camera);
        if (state.parts.isEmpty()) {
            return;
        }
        pose.pushPose();
        pose.rotate(state.turn);
        pose.translate(state.start.x, state.start.y, state.start.z);
        final int[] light = state.light;
        final Quaternionf turn = new Quaternionf(state.turn);
        final StructureMesh.Sides sides = state.sides;
        for (final Part part : state.parts) {
            final StructureMesh mesh = part.mesh;
            pose.pushPose();
            pose.translate(part.at.x, part.at.y, part.at.z);
            for (final ChunkSectionLayer layer : mesh.layers()) {
                //#if >=26.2
                collector.submitCustomGeometry(pose, ChunkSectionLayerHelper.getMovingBlockRenderType(layer), (at, buffer) -> mesh.draw(layer, at, buffer, light, turn, sides));
                //#elseif >=26.1
                //$$ collector.order(seeThrough(layer) ? 1 : 0).submitCustomGeometry(pose, ChunkSectionLayerHelper.getMovingBlockRenderType(layer), (at, buffer) -> mesh.draw(layer, at, buffer, light, turn, sides));
                //#else
                //$$ final boolean last = seeThrough(layer);
                //$$ collector.order(last ? 1 : 0).submitCustomGeometry(pose, ChunkSectionLayerHelper.getMovingBlockRenderType(layer), (at, buffer) -> {
                //$$     if (last) {
                //$$         drawWaiting();
                //$$     }
                //$$     mesh.draw(layer, at, buffer, light, turn, sides);
                //$$ });
                //#endif
            }
            pose.popPose();
        }
        for (final Extra extra : state.extras) {
            pose.pushPose();
            pose.translate(extra.at.x, extra.at.y, extra.at.z);
            Minecraft.getInstance().getBlockEntityRenderDispatcher().submit(extra.state, pose, collector, camera);
            pose.popPose();
        }
        //#if <26.1
        //$$ final StructureMesh cracks = state.cracks;
        //$$ if (cracks != null) {
        //$$     for (final ChunkSectionLayer layer : cracks.layers()) {
        //$$         // One step later than the blocks, which would be drawn over them otherwise.
        //$$         collector.order(2).submitCustomGeometry(pose, ModelBakery.DESTROY_TYPES.get(state.stage), (at, buffer) -> cracks.draw(layer, at, new SheetedDecalTextureGenerator(buffer, at, 1), light, turn, sides));
        //$$     }
        //$$ }
        //#endif
        pose.translate(state.aimed.x, state.aimed.y, state.aimed.z);
        //#if >=26.1
        if (state.cracks != null) {
            // One step later than the blocks, which would be drawn over them otherwise.
            //#if >=26.3
            collector.order(1).submitBreakingBlockModel(pose, List.of(), state.cracks, state.stage, state.translucent);
            //#elseif >=26.2
            //$$ collector.order(1).submitBreakingBlockModel(pose, List.of(), state.cracks, state.stage);
            //#elseif >=26.1
            //$$ collector.order(2).submitBreakingBlockModel(pose, new Ready(state.cracks), 0, state.stage);
            //#endif
        }
        //#endif
        if (state.outline != null && !state.outline.isEmpty()) {
            //#if >=1.21.11
            final float width = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth;
            //#endif
            //#if >=26.2
            collector.submitShapeOutline(pose, state.outline, RenderTypes.linesTranslucent(), OUTLINE, width, false);
            //#elseif >=1.21.11
            //$$ final VoxelShape outline = state.outline;
            //$$ collector.order(2).submitCustomGeometry(pose, RenderTypes.linesTranslucent(), (at, buffer) -> {
            //$$     final PoseStack own = new PoseStack();
            //$$     own.last().set(at);
            //$$     ShapeRenderer.renderShape(own, buffer, outline, 0, 0, 0, OUTLINE, width);
            //$$ });
            //#else
            //$$ final VoxelShape outline = state.outline;
            //$$ collector.order(2).submitCustomGeometry(pose, RenderTypes.linesTranslucent(), (at, buffer) -> {
            //$$     final PoseStack own = new PoseStack();
            //$$     own.last().set(at);
            //$$     ShapeRenderer.renderShape(own, buffer, outline, 0, 0, 0, OUTLINE);
            //$$ });
            //#endif
        }
        pose.popPose();
    }
    //#else
    //$$ @Override
    //$$ public void render(final State state, final PoseStack pose, final MultiBufferSource buffers, final int lightOfAll) {
    //$$     super.render(state, pose, buffers, lightOfAll);
    //$$     if (state.parts.isEmpty()) {
    //$$         return;
    //$$     }
    //$$     pose.pushPose();
    //$$     pose.rotate(state.turn);
    //$$     pose.translate(state.start.x, state.start.y, state.start.z);
    //$$     final boolean usual = buffers == Minecraft.getInstance().renderBuffers().bufferSource(); // not for the shadows of shaders
    //$$     for (final Part part : state.parts) {
    //$$         pose.pushPose();
    //$$         pose.translate(part.at.x, part.at.y, part.at.z);
    //$$         final StructureMesh mesh = part.mesh;
    //$$         for (final ChunkSectionLayer layer : mesh.layers()) {
    //$$             if (usual && seeThrough(layer)) { // the state is used again for the next structure
    //$$                 final PoseStack.Pose at = pose.last().copy();
    //$$                 final int[] light = state.light;
    //$$                 final Quaternionf turn = new Quaternionf(state.turn);
    //$$                 final StructureMesh.Sides sides = state.sides;
    //$$                 LATER.add(later -> mesh.draw(layer, at, later.getBuffer(RenderLayerHelper.getMovingBlockLayer(layer)), light, turn, sides));
    //$$             } else {
    //$$                 mesh.draw(layer, pose.last(), buffers.getBuffer(RenderLayerHelper.getMovingBlockLayer(layer)), state.light, state.turn, state.sides);
    //$$             }
    //$$         }
    //$$         pose.popPose();
    //$$     }
    //$$     for (final Extra extra : state.extras) {
    //$$         pose.pushPose();
    //$$         pose.translate(extra.at.x, extra.at.y, extra.at.z);
    //$$         final PoseStack own = new PoseStack();
    //$$         own.last().pose().set(pose.last().pose());
    //$$         own.last().normal().set(pose.last().normal());
    //$$         try {
                //#if >=1.21.5
                //$$ extra.renderer.render(extra.shown, extra.partial, own, buffers, extra.light, OverlayTexture.NO_OVERLAY, Vec3.atCenterOf(extra.shown.getBlockPos()));
                //#else
                //$$ extra.renderer.render(extra.shown, extra.partial, own, buffers, extra.light, OverlayTexture.NO_OVERLAY);
                //#endif
            //$$ } catch (final RuntimeException e) {
                //$$ WorldPhysics.LOGGER.warn("{} cannot be drawn in a structure as usual", extra.shown.getBlockState(), e);
                //$$ NOT_ALONE.add(extra.shown.getBlockState().getBlock());
            //$$ }
            //$$ pose.popPose();
        //$$ }
        //$$ if (state.cracks != null) {
            //$$ final var buffer = Minecraft.getInstance().renderBuffers().crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(state.stage));
            //$$ for (final ChunkSectionLayer layer : state.cracks.layers()) {
                //$$ state.cracks.draw(layer, pose.last(), new SheetedDecalTextureGenerator(buffer, pose.last(), 1), state.light, state.turn, state.sides);
            //$$ }
        //$$ }
        //$$ if (state.outline != null && !state.outline.isEmpty()) {
            //$$ pose.translate(state.aimed.x, state.aimed.y, state.aimed.z);
            //$$ final VoxelShape outline = state.outline;
            //$$ final PoseStack own = new PoseStack();
            //$$ own.last().pose().set(pose.last().pose());
            //$$ own.last().normal().set(pose.last().normal());
            //$$ final java.util.function.Consumer<MultiBufferSource> lines = to -> ShapeRenderer.renderShape(own, to.getBuffer(RenderTypes.linesTranslucent()), outline, 0, 0, 0, OUTLINE);
            //$$ if (usual) {
            //$$     LATER.add(lines);
            //$$ } else {
            //$$     lines.accept(buffers);
            //$$ }
        //$$ }
        //$$ pose.popPose();
    //$$ }
    //#endif
}