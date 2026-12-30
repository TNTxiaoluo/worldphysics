package dev.worldphysics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.RenderTypeHelper;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class FallingStructureRenderer extends EntityRenderer<FallingStructure> {
    /** Blocks of other mods that need the world around them to be drawn. */
    private static final Set<Block> NOT_ALONE = new HashSet<>();

    private FallingStructureRenderer(final EntityRendererProvider.Context context) {
        super(context);
    }

    static void init(final IEventBus modBus) {
        modBus.addListener((final EntityRenderersEvent.RegisterRenderers event) -> event.registerEntityRenderer(FallingStructure.TYPE.get(), FallingStructureRenderer::new));
    }

    /**
     * The structure as a little world of its own, with the light and the colours of the place where it is now.
     *
     * @param instead what is somewhere else at the moment, see Sliding
     * @param only    whether there is nothing but that
     */
    private record View(FallingStructure structure, Map<BlockPos, BlockState> instead, boolean only) implements BlockAndTintGetter {
        private BlockPos world(final BlockPos pos) {
            return BlockPos.containing(this.structure.toWorld(Vec3.atCenterOf(pos)));
        }

        @Override
        public float getShade(final Direction direction, final boolean shade) {
            return 1; // the turned surfaces are shaded while drawing
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return this.structure.level().getLightEngine();
        }

        @Override
        public int getBrightness(final LightLayer layer, final BlockPos pos) {
            final BlockPos at = this.world(pos);
            final int light = this.structure.level().getBrightness(layer, at);
            return light > 0 ? light : this.structure.level().getBrightness(layer, at.above()); // sunk into the ground a little
        }

        @Override
        public int getBlockTint(final BlockPos pos, final ColorResolver color) {
            return this.structure.level().getBlockTint(this.world(pos), color);
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(final BlockPos pos) {
            final int cell = this.structure.cell(pos.getX(), pos.getY(), pos.getZ());
            if (cell < 0 || this.structure.sources[cell] == null) {
                return null;
            }
            final SlantedBlockEntity entity = new SlantedBlockEntity(pos, this.structure.states[cell]);
            entity.set(this.structure.sources[cell], 0);
            return entity;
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
        public int getMinBuildHeight() {
            return this.structure.level().getMinBuildHeight();
        }
    }

    /** The game draws water for the ground only, so it has to be moved and turned. */
    private record Water(VertexConsumer to, PoseStack.Pose pose, BlockPos pos) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(final float x, final float y, final float z) {
            this.to.addVertex(this.pose, x - (this.pos.getX() & 15), y - (this.pos.getY() & 15), z - (this.pos.getZ() & 15));
            return this;
        }

        @Override
        public VertexConsumer setColor(final int red, final int green, final int blue, final int alpha) {
            this.to.setColor(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer setUv(final float u, final float v) {
            this.to.setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY);
            return this;
        }

        @Override
        public VertexConsumer setUv1(final int u, final int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(final int u, final int v) {
            this.to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(final float x, final float y, final float z) {
            this.to.setNormal(this.pose, x, y, z);
            return this;
        }
    }

    @Override
    public void render(final FallingStructure entity, final float yaw, final float partial, final PoseStack pose, final MultiBufferSource buffers, final int light) {
        final Quaternionf turn = entity.before.slerp(entity.now, partial, new Quaternionf());
        entity.slides.removeIf(slide -> slide.left(entity, partial) <= 0);
        pose.pushPose();
        pose.mulPose(turn);
        draw(entity, new View(entity, Sliding.rest(entity), false), partial, pose, buffers);
        for (final Sliding slide : entity.slides) {
            final float left = slide.left(entity, partial);
            pose.pushPose();
            pose.translate(-left * slide.to.getStepX(), -left * slide.to.getStepY(), -left * slide.to.getStepZ());
            draw(entity, new View(entity, slide.looks(left), true), partial, pose, buffers);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void draw(final FallingStructure entity, final View view, final float partial, final PoseStack pose, final MultiBufferSource buffers) {
        final var blocks = Minecraft.getInstance().getBlockRenderer();
        final RandomSource random = RandomSource.create();
        final BlockPos aimed = HittingClient.target == entity && HittingClient.aim != null ? HittingClient.aim.getBlockPos() : null;        for (int i = 0; i < entity.states.length; i++) {
            final BlockPos pos = entity.block(i);
            final BlockState state = view.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            pose.pushPose();
            pose.translate(pos.getX() - entity.center.x, pos.getY() - entity.center.y, pos.getZ() - entity.center.z);
            if (state.getRenderShape() == RenderShape.MODEL) {
                final var model = blocks.getBlockModel(state);
                final ModelData data = entity.sources[i] == null ? ModelData.EMPTY : ModelData.of(SlantedBlockEntity.SOURCE, entity.sources[i]);
                final long seed = state.getSeed(pos);
                random.setSeed(seed);
                for (final RenderType layer : model.getRenderTypes(state, random, data)) {
                    blocks.getModelRenderer().tesselateWithoutAO(view, model, state, pos, pose, buffers.getBuffer(RenderTypeHelper.getEntityRenderType(layer, false)),
                            true, random, seed, OverlayTexture.NO_OVERLAY, data, layer);
                }
                if (pos.equals(aimed) && HittingClient.progress > 0) {
                    final int stage = Math.min(9, (int) (HittingClient.progress * 10));
                    final var cracks = Minecraft.getInstance().renderBuffers().crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(stage));
                    blocks.getModelRenderer().tesselateWithoutAO(view, model, state, pos, pose, new SheetedDecalTextureGenerator(cracks, pose.last(), 1),
                            true, random, seed, OverlayTexture.NO_OVERLAY, data, null);
                }
            } else if (Flowing.wet(state)) {
                blocks.renderLiquid(pos, view, new Water(buffers.getBuffer(RenderTypeHelper.getEntityRenderType(RenderType.translucent(), false)), pose.last(), pos), state, state.getFluidState());
            } else if (state.getRenderShape() != RenderShape.INVISIBLE && !renderEntity(entity, i, state, pos, partial, pose, buffers, LevelRenderer.getLightColor(view, pos))) {
                blocks.renderSingleBlock(state, pose, buffers, LevelRenderer.getLightColor(view, pos), OverlayTexture.NO_OVERLAY);
            }
            if (pos.equals(aimed) && !Minecraft.getInstance().options.hideGui) {
                LevelRenderer.renderVoxelShape(pose, buffers.getBuffer(RenderType.lines()), state.getShape(view, pos), 0, 0, 0, 0, 0, 0, 0.4F, true);
            }
            pose.popPose();
        }
    }

    /** Chests, beds and the like know best how they look, and which way they face. @return whether that worked */
    private static boolean renderEntity(final FallingStructure structure, final int cell, final BlockState state, final BlockPos pos, final float partial, final PoseStack pose, final MultiBufferSource buffers, final int light) {
        if (!(state.getBlock() instanceof final EntityBlock block) || NOT_ALONE.contains(state.getBlock())) {
            return false;
        }
        final PoseStack own = new PoseStack();
        own.last().pose().set(pose.last().pose());
        own.last().normal().set(pose.last().normal());
        try {
            final BlockEntity shown = structure.shown.computeIfAbsent(pos, p -> {
                final BlockEntity made = block.newBlockEntity(pos, state);
                if (made != null) {
                    made.setLevel(structure.level());
                }
                return made;
            });
            final BlockEntityRenderer<BlockEntity> renderer = shown == null ? null : Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(shown);
            if (renderer == null) {
                return false;
            }
            renderer.render(shown, partial, own, buffers, light, OverlayTexture.NO_OVERLAY);
            return true;
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.warn("{} cannot be drawn in a structure as usual", state, e);
            NOT_ALONE.add(state.getBlock());
            return false;
        }
    }

    @Override
    public ResourceLocation getTextureLocation(final FallingStructure entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
