package dev.worldphysics.mixin;

import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The flame and the arrow in the window of a furnace. */
@Mixin(AbstractFurnaceBlockEntity.class)
public interface FurnaceData {
    @Accessor("dataAccess")
    ContainerData worldphysics$data();
}