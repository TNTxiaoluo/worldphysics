package dev.worldphysics;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
//#if >=1.21.11
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
//#endif
import org.slf4j.Logger;

public final class WorldPhysics implements ModInitializer {
    public static final String MOD_ID = "worldphysics";
    static final Logger LOGGER = LogUtils.getLogger();
    /** Mixins report to it, also before the mod is initialized. */
    static final CollapseManager MANAGER = new CollapseManager();

    static Identifier id(final String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        Config.load();
        Chopping.init();
        SlantedBlocks.init();
        QuarterRecipes.init();
        FallingStructure.init();
        Bumping.init();
        Hitting.init();
        // First the structures move, then new ones are made.
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            Structures.onLevelTick(level);
            MANAGER.onLevelTick(level);
            Crushing.onLevelTick(level);
            QuarterRecipes.onLevelTick(level);
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            Structures.onUnload(level);
            MANAGER.onUnload(level);
        });
        CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> Materials.forget());
        CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> registerCommands(dispatcher));
    }

    private static void registerCommands(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(MOD_ID)
                //#if >=1.21.11
                .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                //#else
                //$$ .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                //#endif
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("on").executes(ctx -> toggle(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> toggle(ctx.getSource(), false)))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource()))));
    }

    private static int toggle(final CommandSourceStack source, final boolean enabled) {
        Config.ENABLED.set(enabled);
        Config.save();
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