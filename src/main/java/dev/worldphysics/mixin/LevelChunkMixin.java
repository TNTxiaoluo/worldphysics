package dev.worldphysics.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.worldphysics.NaturalChanges;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
    @WrapMethod(method = "postProcessGeneration")
    private void worldphysics$markNatural(final Operation<Void> original) {
        NaturalChanges.begin();
        try {
            original.call();
        } finally {
            NaturalChanges.end();
        }
    }
}