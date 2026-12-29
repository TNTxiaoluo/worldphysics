package dev.worldphysics.mixin;

import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The bubbles and the fuel in the window of a brewing stand. */
@Mixin(BrewingStandBlockEntity.class)
public interface BrewingData {
    @Accessor("dataAccess")
    ContainerData worldphysics$data();
}