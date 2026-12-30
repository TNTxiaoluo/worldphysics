package dev.worldphysics.tests;

import dev.worldphysics.Scenes;
import dev.worldphysics.Tests;
import dev.worldphysics.Together;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Opens a new flat world by itself, tries the mod in it and closes the game. */
@Mod(modid = "worldphysicstests", name = "World Physics Tests", version = "1", clientSideOnly = true)
public final class Trial {
    private int ticks;
    private boolean open;
    private Tests tests;

    @Mod.EventHandler
    public void init(final FMLInitializationEvent event) {
        if (System.getProperty("worldphysics.test", "").startsWith("tests")) {
            MinecraftForge.EVENT_BUS.register(this);
        } else if (System.getProperty("worldphysics.test", "").equals("scenes")) {
            MinecraftForge.EVENT_BUS.register(new Scenes());
        } else if (System.getProperty("worldphysics.test", "").matches("host|guest")) {
            MinecraftForge.EVENT_BUS.register(new Together(System.getProperty("worldphysics.test").equals("host")));
        }
    }

    @SubscribeEvent
    public void tick(final TickEvent.ClientTickEvent event) {
        final Minecraft game = Minecraft.getMinecraft();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!this.open && game.currentScreen instanceof GuiMainMenu) {
            this.open = true;
            game.gameSettings.renderDistanceChunks = 16;
            final WorldSettings settings = new WorldSettings(1, GameType.CREATIVE, false, false, WorldType.FLAT);
            settings.setGeneratorOptions("3;minecraft:bedrock,2*minecraft:dirt,minecraft:grass;1;");
            settings.enableCommands();
            game.launchIntegratedServer("trial" + System.currentTimeMillis(), "trial", settings);
        } else if (this.open && game.world != null && game.player != null && ++this.ticks == 40) {
            this.tests = new Tests(game.getIntegratedServer(), System.getProperty("worldphysics.test"));
            MinecraftForge.EVENT_BUS.register(this.tests);
        } else if (this.tests != null && this.tests.over) {
            System.out.println("TRIAL done");
            game.shutdown();
        }
    }
}