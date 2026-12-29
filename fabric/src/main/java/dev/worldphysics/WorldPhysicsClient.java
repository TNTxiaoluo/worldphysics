package dev.worldphysics;

import net.fabricmc.api.ClientModInitializer;
//#if >=1.21.3
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
//#endif
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

public final class WorldPhysicsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        SlantedModel.init();
        FallingStructureRenderer.init();
        HittingClient.init();
        ClientTickEvents.END_CLIENT_TICK.register(BumpingClient::onClientTick);
        //#if >=1.21.3
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((minecraft, level) -> Structures.forgetClients(level));
        //#else
        //$$ ClientTickEvents.START_CLIENT_TICK.register(minecraft -> {
        //$$     if (minecraft.level != null && minecraft.level != this.last) {
        //$$         this.last = minecraft.level;
        //$$         Structures.forgetClients(minecraft.level);
        //$$     }
        //$$ });
        //#endif
    }
    //#if <1.21.3
    //$$
    //$$ private net.minecraft.client.multiplayer.ClientLevel last;
    //#endif
}