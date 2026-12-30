package dev.worldphysics;

import dev.worldphysics.joml.Quaternionf;
import net.minecraft.block.Block;
import net.minecraft.block.BlockPistonExtension;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldVertexBufferUploader;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.vertex.VertexFormat;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Draws all structures. The game only draws entities of visible parts of the world, so one stage that is always visible draws them. */
final class StructureRenderer extends Render<StructureRenderer.Stage> {
    private static final VertexFormat FORMAT = new VertexFormat();
    /** Blocks of other mods that need the world around them to be drawn. */
    private static final Set<Block> NOT_ALONE = new HashSet<>();
    private static final Map<FallingStructure, Drawn> DRAWN = new IdentityHashMap<>();
    /** Ticks between two looks at the light. Large structures are looked at less often. */
    private static final int LIGHT = 4;

    static {
        FORMAT.addElement(DefaultVertexFormats.POSITION_3F).addElement(DefaultVertexFormats.COLOR_4UB).addElement(DefaultVertexFormats.TEX_2F).addElement(DefaultVertexFormats.TEX_2S)
                .addElement(DefaultVertexFormats.NORMAL_3B).addElement(DefaultVertexFormats.PADDING_1B);
    }

    /** Always there, never seen. */
    static final class Stage extends Entity {
        Stage(final World world) {
            super(world);
            this.ignoreFrustumCheck = true;
        }

        @Override
        protected void entityInit() {
        }

        @Override
        public void onUpdate() {
        }

        @Override
        protected void readEntityFromNBT(final NBTTagCompound tag) {
        }

        @Override
        protected void writeEntityToNBT(final NBTTagCompound tag) {
        }

        @Override
        public boolean isInRangeToRender3d(final double x, final double y, final double z) {
            return true;
        }

        @Override
        public boolean shouldRenderInPass(final int pass) {
            return true;
        }

        @Override
        public int getBrightnessForRender() {
            return 15 << 20;
        }
    }

    /** What is ready to be drawn of one structure. */
    private static final class Drawn {
        private int version = -1, solid = -1, clear = -1;
        private int[] light = new int[0];
        private long looked;
        private final List<Integer> entities = new ArrayList<>();

        private void delete() {
            for (final int list : new int[]{this.solid, this.clear}) {
                if (list >= 0) {
                    GlStateManager.glDeleteLists(list, 1);
                }
            }
            this.solid = -1;
            this.clear = -1;
            this.version = -1;
        }
    }

    StructureRenderer(final RenderManager manager) {
        super(manager);
        this.shadowSize = 0;
    }

    static void forgetAll() {
        DRAWN.values().forEach(Drawn::delete);
        DRAWN.clear();
        NOT_ALONE.clear();
    }

    /** Once per tick. */
    static void tick(final World world) {
        if (world != null) {
            boolean there = false;
            for (final Entity entity : world.weatherEffects) {
                there |= entity instanceof Stage;
            }
            if (!there) {
                world.addWeatherEffect(new Stage(world));
            }
        }
        for (final Iterator<Map.Entry<FallingStructure, Drawn>> all = DRAWN.entrySet().iterator(); all.hasNext(); ) {
            final Map.Entry<FallingStructure, Drawn> one = all.next();
            if (world == null || one.getKey().world != world || !Structures.in(world).contains(one.getKey())) {
                one.getValue().delete();
                all.remove();
            }
        }
    }

    @Override
    protected ResourceLocation getEntityTexture(final Stage stage) {
        return TextureMap.LOCATION_BLOCKS_TEXTURE;
    }

    @Override
    public void doRender(final Stage stage, final double x, final double y, final double z, final float yaw, final float partial) {
        final List<FallingStructure> all = Structures.in(stage.world);
        if (all.isEmpty()) {
            return;
        }
        final Frustum view = new Frustum();
        view.setPosition(-x, -y, -z);
        final boolean second = MinecraftForgeClient.getRenderPass() == 1;
        final float oldX = OpenGlHelper.lastBrightnessX, oldY = OpenGlHelper.lastBrightnessY;
        for (final FallingStructure structure : new ArrayList<>(all)) {
            if (!view.isBoundingBoxInFrustum(structure.getEntityBoundingBox().grow(1))) {
                continue;
            }
            GlStateManager.pushMatrix();
            RenderHelper.enableStandardItemLighting(); // the light comes from above, whichever way the structure lies
            GlStateManager.translate(x + structure.prevPosX + (structure.posX - structure.prevPosX) * partial, y + structure.prevPosY + (structure.posY - structure.prevPosY) * partial,
                    z + structure.prevPosZ + (structure.posZ - structure.prevPosZ) * partial);
            final Quaternionf turn = structure.before.slerp(structure.now, partial, new Quaternionf());
            final float s = (float) Math.sqrt(turn.x * turn.x + turn.y * turn.y + turn.z * turn.z);
            if (s > 1.0E-6F) {
                GlStateManager.rotate((float) Math.toDegrees(2 * Math.atan2(s, turn.w)), turn.x / s, turn.y / s, turn.z / s);
            }
            this.draw(structure, partial, second);
            GlStateManager.popMatrix();
        }
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldX, oldY);
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);
    }

    private void draw(final FallingStructure structure, final float partial, final boolean second) {
        final Drawn drawn = DRAWN.computeIfAbsent(structure, s -> new Drawn());
        if (!structure.slides.isEmpty() && structure.slides.removeIf(slide -> slid(structure, slide, partial) >= 1)) {
            structure.version++;
        }
        final long now = structure.world.getTotalWorldTime();
        final boolean changed = drawn.version != structure.version;
        if (changed || Math.abs(now - drawn.looked) >= LIGHT + structure.states.length / 100) {
            drawn.looked = now;
            final int[] light = light(structure);
            if (changed || !Arrays.equals(light, drawn.light)) {
                drawn.light = light;
                Within.run(structure, within -> {
                    build(structure, drawn);
                    return false;
                });
            }
        }
        this.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        GlStateManager.enableLighting();
        GlStateManager.enableCull();
        GlStateManager.shadeModel(GL11.GL_SMOOTH);
        GlStateManager.enableAlpha();
        GlStateManager.color(1, 1, 1, 1);
        if (!second) {
            GlStateManager.disableBlend();
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1F);
            if (drawn.solid >= 0) {
                GlStateManager.callList(drawn.solid);
            }
            slides(structure, drawn, partial, false);
        } else if (drawn.clear >= 0 || !structure.slides.isEmpty()) {
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
            if (drawn.clear >= 0) {
                GlStateManager.callList(drawn.clear);
            }
            slides(structure, drawn, partial, true);
        }
        GlStateManager.shadeModel(GL11.GL_FLAT);
        GlStateManager.resetColor();
        GlStateManager.color(1, 1, 1, 1);
        if (!drawn.entities.isEmpty()) {
            Within.run(structure, within -> {
                for (final int cell : drawn.entities) {
                    if (cell < structure.states.length) {
                        entity(structure, cell, partial, second ? 1 : 0, drawn.light[cell]);
                    }
                }
                return false;
            });
        }
        if (second && HittingClient.target == structure && HittingClient.aim != null) {
            this.aimed(structure, HittingClient.aim.getBlockPos());
        }
    }

    /** How far a piston has come, 1 when it is there. */
    private static float slid(final FallingStructure structure, final Net.Slide slide, final float partial) {
        return (structure.ticksExisted - slide.start + partial) / Net.Slide.TICKS;
    }

    /** What pistons are moving at the moment. That is little, and it is not there for long. */
    private static void slides(final FallingStructure structure, final Drawn drawn, final float partial, final boolean second) {
        if (structure.slides.isEmpty()) {
            return;
        }
        final BufferBuilder solid = new BufferBuilder(1 << 14), clear = new BufferBuilder(1 << 12);
        Within.run(structure, within -> {
            for (final Net.Slide slide : structure.slides) {
                final float left = 1 - Math.max(0, Math.min(1, slid(structure, slide, partial)));
                solid.begin(GL11.GL_QUADS, FORMAT);
                clear.begin(GL11.GL_QUADS, FORMAT);
                slide.blocks.forEach((pos, state) -> {
                    final int cell = structure.cell(pos);
                    if (cell >= 0 && cell < drawn.light.length && state.getRenderType() == EnumBlockRenderType.MODEL) {
                        // The arm would stick out behind the piston.
                        final boolean inside = state.getBlock() == Blocks.PISTON_HEAD && (slide.meanwhile == null ? left > 0.75F : left < 0.25F);
                        block(structure, inside ? state.withProperty(BlockPistonExtension.SHORT, true) : state, pos, drawn.light[cell], solid, clear, true);
                    }
                });
                final BufferBuilder wanted = second ? clear : solid, other = second ? solid : clear;
                other.finishDrawing();
                other.reset();
                wanted.finishDrawing();
                if (wanted.getVertexCount() > 0) {
                    GlStateManager.pushMatrix();
                    GlStateManager.translate(-left * slide.to.getXOffset(), -left * slide.to.getYOffset(), -left * slide.to.getZOffset());
                    new WorldVertexBufferUploader().draw(wanted);
                    GlStateManager.popMatrix();
                } else {
                    wanted.reset();
                }
            }
            return false;
        });
    }

    private static int[] light(final FallingStructure structure) {
        final int[] light = new int[structure.states.length];
        final World world = structure.world;
        for (int i = 0; i < light.length; i++) {
            final BlockPos at = new BlockPos(structure.middle(i));
            int sky = world.getLightFor(EnumSkyBlock.SKY, at), block = world.getLightFor(EnumSkyBlock.BLOCK, at);
            if (sky == 0 || block == 0) { // sunk into the ground a little
                sky = Math.max(sky, world.getLightFor(EnumSkyBlock.SKY, at.up()));
                block = Math.max(block, world.getLightFor(EnumSkyBlock.BLOCK, at.up()));
            }
            light[i] = sky << 20 | Math.max(block, structure.states[i].getLightValue()) << 4;
        }
        return light;
    }

    private static void build(final FallingStructure structure, final Drawn drawn) {
        drawn.delete();
        drawn.version = structure.version;
        drawn.entities.clear();
        final BufferBuilder solid = new BufferBuilder(1 << 16), clear = new BufferBuilder(1 << 12);
        solid.begin(GL11.GL_QUADS, FORMAT);
        clear.begin(GL11.GL_QUADS, FORMAT);
        final Map<BlockPos, IBlockState> meanwhile = new HashMap<>();
        final Set<BlockPos> moving = new HashSet<>(), beside = new HashSet<>();
        for (final Net.Slide slide : structure.slides) {
            moving.addAll(slide.blocks.keySet());
            if (slide.meanwhile != null) {
                moving.remove(slide.piston);
                meanwhile.put(slide.piston, slide.meanwhile);
            }
        }
        moving.forEach(pos -> {
            for (final EnumFacing side : EnumFacing.values()) {
                beside.add(pos.offset(side));
            }
        });
        for (int i = 0; i < structure.states.length; i++) {
            final BlockPos pos = structure.block(i);
            if (moving.contains(pos)) {
                continue; // see slides
            }
            final IBlockState state = meanwhile.getOrDefault(pos, structure.states[i]);
            if (state.getBlock().hasTileEntity(state) && !(state.getBlock() instanceof SlantedBlock)) {
                drawn.entities.add(i);
            }
            if (Flowing.wet(state)) {
                water(structure, state, pos, drawn.light[i], clear);
            }
            if (state.getRenderType() == EnumBlockRenderType.MODEL) {
                try {
                    block(structure, state, pos, drawn.light[i], solid, clear, beside.contains(pos) || meanwhile.containsKey(pos));
                } catch (final RuntimeException e) {
                    if (NOT_ALONE.add(state.getBlock())) {
                        WorldPhysics.LOGGER.warn("{} cannot be drawn in a structure as usual", state, e);
                    }
                }
            }
        }
        drawn.solid = compile(solid);
        drawn.clear = compile(clear);
        ForgeHooksClient.setRenderLayer(null);
    }

    /** The game draws it for the ground, so it only has to be moved into the other format. */
    private static void water(final FallingStructure structure, final IBlockState state, final BlockPos pos, final int light, final BufferBuilder out) {
        final BufferBuilder drawn = new BufferBuilder(1 << 10);
        drawn.begin(GL11.GL_QUADS, DefaultVertexFormats.BLOCK);
        drawn.setTranslation(-structure.center.x, -structure.center.y, -structure.center.z);
        ForgeHooksClient.setRenderLayer(BlockRenderLayer.TRANSLUCENT);
        Minecraft.getMinecraft().getBlockRendererDispatcher().renderBlock(state, pos, structure.world, drawn);
        ForgeHooksClient.setRenderLayer(null);
        drawn.finishDrawing();
        final ByteBuffer raw = drawn.getByteBuffer();
        final int size = drawn.getVertexFormat().getSize();
        for (int i = 0; i < drawn.getVertexCount(); i++) {
            final int at = i * size;
            // The sides are darkened already, so the light must not do it again.
            out.pos(raw.getFloat(at), raw.getFloat(at + 4), raw.getFloat(at + 8)).color(raw.get(at + 12) & 0xFF, raw.get(at + 13) & 0xFF, raw.get(at + 14) & 0xFF, raw.get(at + 15) & 0xFF)
                    .tex(raw.getFloat(at + 16), raw.getFloat(at + 20)).lightmap(light >> 16 & 0xFFFF, light & 0xFFFF).normal(0, 1, 0).endVertex();
        }
    }

    private static int compile(final BufferBuilder buffer) {
        final boolean empty = buffer.getVertexCount() == 0;
        buffer.finishDrawing();
        if (empty) {
            return -1;
        }
        final int list = GlStateManager.glGenLists(1);
        GlStateManager.glNewList(list, GL11.GL_COMPILE);
        new WorldVertexBufferUploader().draw(buffer);
        GlStateManager.glEndList();
        return list;
    }

    private static void block(final FallingStructure structure, final IBlockState state, final BlockPos pos, final int light, final BufferBuilder solid, final BufferBuilder clear, final boolean all) {
        final World world = structure.world;
        final IBlockState actual = state.getActualState(world, pos);
        final IBakedModel model = Minecraft.getMinecraft().getBlockRendererDispatcher().getModelForState(actual);
        final IBlockState extended = state.getBlock().getExtendedState(actual, world, pos);
        final long random = MathHelper.getPositionRandom(pos);
        final Vec3d shift = state.getOffset(world, pos);
        final double x = pos.getX() - structure.center.x + shift.x, y = pos.getY() - structure.center.y + shift.y, z = pos.getZ() - structure.center.z + shift.z;
        for (final BlockRenderLayer layer : BlockRenderLayer.values()) {
            if (!state.getBlock().canRenderInLayer(state, layer)) {
                continue;
            }
            ForgeHooksClient.setRenderLayer(layer);
            final BufferBuilder out = layer == BlockRenderLayer.TRANSLUCENT ? clear : solid;
            for (final EnumFacing side : EnumFacing.values()) {
                if (all || state.shouldSideBeRendered(world, pos, side)) {
                    quads(model.getQuads(extended, side, random), actual, world, pos, x, y, z, light, out);
                }
            }
            quads(model.getQuads(extended, null, random), actual, world, pos, x, y, z, light, out);
        }
        ForgeHooksClient.setRenderLayer(null);
    }

    private static void quads(final List<BakedQuad> quads, final IBlockState state, final World world, final BlockPos pos, final double x, final double y, final double z, final int light, final BufferBuilder out) {
        for (final BakedQuad quad : quads) {
            final int[] raw = quad.getVertexData();
            final VertexFormat format = quad.getFormat();
            final int stride = raw.length / 4;
            if (stride < 6 || !format.hasColor()) {
                continue;
            }
            final int color = format.getColorOffset() / 4, uv = format.getUvOffsetById(0) / 4;
            int tint = -1;
            if (quad.hasTintIndex()) {
                tint = Minecraft.getMinecraft().getBlockColors().colorMultiplier(state, world, pos, quad.getTintIndex());
            }
            // From one diagonal and the other, which also works for triangles.
            final float ax = at(raw, 2 * stride) - at(raw, 0), ay = at(raw, 2 * stride + 1) - at(raw, 1), az = at(raw, 2 * stride + 2) - at(raw, 2);
            final float bx = at(raw, 3 * stride) - at(raw, stride), by = at(raw, 3 * stride + 1) - at(raw, stride + 1), bz = at(raw, 3 * stride + 2) - at(raw, stride + 2);
            float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
            final float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length < 1.0E-9F) {
                continue;
            }
            nx /= length;
            ny /= length;
            nz /= length;
            if (!quad.shouldApplyDiffuseLighting()) {
                nx = 0;
                ny = 1;
                nz = 0;
            }
            for (int i = 0; i < 4; i++) {
                final int o = i * stride, own = raw[o + color];
                out.pos(x + at(raw, o), y + at(raw, o + 1), z + at(raw, o + 2))
                        .color((own & 0xFF) * (tint >> 16 & 0xFF) / 255, (own >> 8 & 0xFF) * (tint >> 8 & 0xFF) / 255, (own >> 16 & 0xFF) * (tint & 0xFF) / 255, 255)
                        .tex(at(raw, o + uv), at(raw, o + uv + 1)).lightmap(light >> 16 & 0xFFFF, light & 0xFFFF).normal(nx, ny, nz).endVertex();
            }
        }
    }

    private static float at(final int[] raw, final int index) {
        return Float.intBitsToFloat(raw[index]);
    }

    /** Chests, beds and the like know best how they look, and which way they face. */
    private static void entity(final FallingStructure structure, final int cell, final float partial, final int pass, final int light) {
        final IBlockState state = structure.states[cell];
        final Block block = state.getBlock();
        if (NOT_ALONE.contains(block)) {
            return;
        }
        try {
            final BlockPos pos = structure.block(cell);
            TileEntity shown = structure.shown.get(pos);
            if (shown == null) {
                shown = structure.contents[cell] != null ? structure.tileEntity(cell, pos) : block.createTileEntity(structure.world, state);
                if (shown == null) {
                    return;
                }
                shown.setWorld(structure.world);
                shown.setPos(pos);
                structure.shown.put(pos, shown);
            }
            final TileEntitySpecialRenderer<TileEntity> renderer = TileEntityRendererDispatcher.instance.getRenderer(shown);
            if (renderer == null || !shown.shouldRenderInPass(pass)) {
                return;
            }
            GlStateManager.pushMatrix();
            RenderHelper.enableStandardItemLighting();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, light & 0xFFFF, light >> 16 & 0xFFFF);
            GlStateManager.color(1, 1, 1, 1);
            try {
                renderer.render(shown, pos.getX() - structure.center.x, pos.getY() - structure.center.y, pos.getZ() - structure.center.z, partial, -1, 1);
            } finally {
                GlStateManager.popMatrix();
                GlStateManager.color(1, 1, 1, 1);
            }
        } catch (final RuntimeException e) {
            WorldPhysics.LOGGER.warn("{} cannot be drawn in a structure as usual", state, e);
            NOT_ALONE.add(block);
        }
    }

    /** The outline of the block the player looks at, and the cracks in it. */
    private void aimed(final FallingStructure structure, final BlockPos pos) {
        final int cell = structure.cell(pos);
        if (cell < 0) {
            return;
        }
        final IBlockState state = structure.states[cell];
        final Minecraft mc = Minecraft.getMinecraft();
        Within.run(structure, within -> {
            if (HittingClient.progress > 0 && state.getRenderType() == EnumBlockRenderType.MODEL) {
                final TextureAtlasSprite cracks = mc.getTextureMapBlocks().getAtlasSprite("minecraft:blocks/destroy_stage_" + Math.min(9, (int) (HittingClient.progress * 10)));
                final IBlockState actual = state.getActualState(structure.world, pos);
                final IBakedModel model = ForgeHooksClient.getDamageModel(mc.getBlockRendererDispatcher().getModelForState(actual), cracks, actual, structure.world, pos);
                final BufferBuilder buffer = Tessellator.getInstance().getBuffer();
                buffer.begin(GL11.GL_QUADS, FORMAT);
                final double x = pos.getX() - structure.center.x, y = pos.getY() - structure.center.y, z = pos.getZ() - structure.center.z;
                final IBlockState extended = state.getBlock().getExtendedState(actual, structure.world, pos);
                for (int i = 0; i <= 6; i++) {
                    quads(model.getQuads(extended, i == 6 ? null : EnumFacing.byIndex(i), 0), Blocks.STONE.getDefaultState(), structure.world, pos, x, y, z, 15 << 20 | 15 << 4, buffer);
                }
                this.bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                GlStateManager.disableLighting();
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.DST_COLOR, GlStateManager.DestFactor.SRC_COLOR, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                GlStateManager.doPolygonOffset(-3, -3);
                GlStateManager.enablePolygonOffset();
                Tessellator.getInstance().draw();
                GlStateManager.doPolygonOffset(0, 0);
                GlStateManager.disablePolygonOffset();
                GlStateManager.resetColor();
                GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                GlStateManager.enableLighting();
            }
            if (!mc.gameSettings.hideGUI) {
                GlStateManager.disableLighting();
                GlStateManager.disableTexture2D();
                GlStateManager.enableBlend();
                GlStateManager.tryBlendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
                GlStateManager.glLineWidth(2);
                RenderGlobal.drawSelectionBoundingBox(state.getSelectedBoundingBox(structure.world, pos).grow(0.002).offset(-structure.center.x, -structure.center.y, -structure.center.z), 0, 0, 0, 0.4F);
                GlStateManager.enableTexture2D();
                GlStateManager.enableLighting();
            }
            return false;
        });
        GlStateManager.color(1, 1, 1, 1);
    }
}
