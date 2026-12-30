package dev.worldphysics;

import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

@Mod(WorldPhysics.MOD_ID)
public final class WorldPhysics {
    public static final String MOD_ID = "worldphysics";
    static final Logger LOGGER = LogUtils.getLogger();

    static final CollapseManager MANAGER = new CollapseManager();

    public WorldPhysics(final IEventBus modBus, final ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        modBus.addListener((final net.neoforged.fml.event.config.ModConfigEvent.Loading event) -> {
            if (event.getConfig().getSpec() == Config.SPEC && Config.MAX_BLOCKS.get() == 8192) {
                Config.MAX_BLOCKS.set(Config.MAX_BLOCKS.getDefault()); // the default of older versions, too little for a tower
            }
        });
        final CollapseManager manager = MANAGER;
        Chopping.init(modBus, manager);
        SlantedBlocks.init(modBus);
        FallingStructure.init(modBus);
        NeoForge.EVENT_BUS.addListener(Structures::onLevelTick);
        NeoForge.EVENT_BUS.addListener(Structures::onUnload);
        if (FMLEnvironment.dist.isClient()) {
            SlantedModel.init(modBus);
            FallingStructureRenderer.init(modBus);
            SettingsButton.register(container);
        }
        modBus.addListener((final RegisterPayloadHandlersEvent event) -> Bumping.registerPayload(event, manager));
        modBus.addListener(Hitting::registerPayloads);
        if (FMLEnvironment.dist.isClient()) {
            NeoForge.EVENT_BUS.addListener(BumpingClient::onClientTick);
            HittingClient.init();
        }
        NeoForge.EVENT_BUS.addListener(manager::onNeighborNotify);
        NeoForge.EVENT_BUS.addListener(manager::onFluidPlaceBlock);
        NeoForge.EVENT_BUS.addListener(manager::onLevelTick);
        NeoForge.EVENT_BUS.addListener(manager::onUnload);
        NeoForge.EVENT_BUS.addListener(Crushing::onLevelTick);
        NeoForge.EVENT_BUS.addListener(Blasting::onExplosion);
        NeoForge.EVENT_BUS.addListener((final net.neoforged.neoforge.event.TagsUpdatedEvent event) -> Materials.forget());
        NeoForge.EVENT_BUS.addListener(QuarterRecipes::onReload);
        NeoForge.EVENT_BUS.addListener(QuarterRecipes::onPlayerTick);
        NeoForge.EVENT_BUS.addListener(WorldPhysics::registerCommands);
    }

    private static void registerCommands(final RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(MOD_ID)
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("on").executes(ctx -> toggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> toggle(ctx.getSource(), false)))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource()))));
    }

    private static int toggle(final CommandSourceStack source, final boolean enabled) {
        Config.ENABLED.set(enabled);
        Config.SPEC.save();
        source.sendSuccess(() -> Component.translatable("worldphysics.command." + (enabled ? "on" : "off")), true);
        return 1;
    }

    private static int clear(final CommandSourceStack source) {
        final int removed = CollapseManager.clear(source.getLevel());
        source.sendSuccess(() -> Component.translatable("worldphysics.command.clear", removed), true);
        return removed;
    }

    private static int status(final CommandSourceStack source) {
        final int active = Structures.in(source.getLevel()).size();
        source.sendSuccess(() -> Component.translatable("worldphysics.command.status",
                Config.ENABLED.get() ? "ON" : "OFF", active, Config.MAX_STRUCTURES.get()), false);
        return active;
    }
}