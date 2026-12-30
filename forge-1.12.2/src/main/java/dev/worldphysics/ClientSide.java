package dev.worldphysics;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.RenderingRegistry;

/** Everything a player sees. */
public final class ClientSide extends BothSides {
    @Override
    void prepare() {
        Net.clientWorld = () -> Minecraft.getMinecraft().world;
        RenderingRegistry.registerEntityRenderingHandler(StructureRenderer.Stage.class, StructureRenderer::new);
        for (final Object listener : new Object[]{new SlantedModel.Loading(), new HittingClient(), new SettingsFactory.Button()}) {
            MinecraftForge.EVENT_BUS.register(listener);
        }
    }
}
