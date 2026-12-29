//#only <1.21.4
package dev.worldphysics.testmixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For the scenes of the versions without the client tests of the Fabric API. */
@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
    @Accessor("mouseGrabbed")
    void worldphysics$grabbed(boolean grabbed);

    @Accessor("xpos")
    void worldphysics$x(double x);

    @Accessor("ypos")
    void worldphysics$y(double y);
}
