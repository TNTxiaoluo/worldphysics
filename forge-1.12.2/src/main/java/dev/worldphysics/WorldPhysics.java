package dev.worldphysics;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Collections;
import java.util.List;

@Mod(modid = WorldPhysics.MOD_ID, name = "World Physics", version = WorldPhysics.VERSION, acceptedMinecraftVersions = "[1.12.2]", guiFactory = "dev.worldphysics.SettingsFactory")
public final class WorldPhysics {
    public static final String MOD_ID = "worldphysics", VERSION = "2.0.0-beta7";
    static final Logger LOGGER = LogManager.getLogger(MOD_ID);
    /** Blocks from which on a structure is not shown any more. */
    private static final int RANGE = 160;

    @SidedProxy(clientSide = "dev.worldphysics.ClientSide", serverSide = "dev.worldphysics.BothSides")
    public static BothSides side;

    @Mod.EventHandler
    public void prepare(final FMLPreInitializationEvent event) {
        Config.open(event.getSuggestedConfigurationFile());
        Net.init();
        EntityRegistry.registerModEntity(new ResourceLocation(MOD_ID, "structure"), FallingStructure.class, MOD_ID + ".structure", 0, this, RANGE, 20, false);
        for (final Object listener : new Object[]{new Quarters(), CollapseManager.INSTANCE, new Structures(), new Blasting(), new Chopping()}) {
            MinecraftForge.EVENT_BUS.register(listener);
        }
        side.prepare();
    }

    @Mod.EventHandler
    public void start(final FMLInitializationEvent event) {
        side.start();
    }

    @Mod.EventHandler
    public void start(final FMLServerStartingEvent event) {
        event.registerServerCommand(new Command());
    }

    private static final class Command extends CommandBase {
        @Override
        public String getName() {
            return MOD_ID;
        }

        @Override
        public String getUsage(final ICommandSender sender) {
            return "/worldphysics [on|off|clear]";
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 2;
        }

        @Override
        public void execute(final MinecraftServer server, final ICommandSender sender, final String[] args) throws CommandException {
            if (args.length == 0) {
                sender.sendMessage(new TextComponentTranslation("worldphysics.command.status", Config.enabled ? "ON" : "OFF", Structures.in(sender.getEntityWorld()).size(), Config.maxStructures));
            } else if (args.length == 1 && (args[0].equals("on") || args[0].equals("off"))) {
                Config.enable(args[0].equals("on"));
                notifyCommandListener(sender, this, "worldphysics.command." + args[0]);
            } else if (args.length == 1 && args[0].equals("clear")) {
                notifyCommandListener(sender, this, "worldphysics.command.clear", CollapseManager.clear(sender.getEntityWorld()));
            } else {
                throw new WrongUsageException(this.getUsage(sender));
            }
        }

        @Override
        public List<String> getTabCompletions(final MinecraftServer server, final ICommandSender sender, final String[] args, final BlockPos target) {
            return args.length == 1 ? getListOfStringsMatchingLastWord(args, "on", "off", "clear") : Collections.emptyList();
        }
    }
}
