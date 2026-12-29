//#only >=26.1 && <26.2
package dev.worldphysics;

import net.fabricmc.fabric.api.client.renderer.v1.Renderer;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Cracks in cut blocks of the world, for the versions that forget which block it was before they draw them. */
public final class Cracks {
    private Cracks() {
    }

    /** A cut block as it looks right now, to be drawn without knowing where it is. */
    public static BlockStateModel known(final BlockStateModel model, final BlockPos pos, final BlockState state) {
        if (!(model instanceof SlantedModel)) {
            return model;
        }
        final var mesh = Renderer.get().mutableMesh();
        model.emitQuads(mesh.emitter(), BlockAndTintGetter.EMPTY, pos, state, RandomSource.create(state.getSeed(pos)), side -> false);
        return new FallingStructureRenderer.Ready(mesh.immutableCopy());
    }
}
