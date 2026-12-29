//#only <1.21.4
package dev.worldphysics;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Test only: stands for the part of the client tests of the Fabric API that the scenes use and that these versions do not have yet. */
public final class Stage implements ClientModInitializer {
    private static final Object TICK = new Object();
    private static long ticks;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("fabric.client.gametest")) {
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (ticks == 0) { // real keys, mouse and focus have no say in this, and the cursor stays free
                final long window = mc.getWindow().getWindow();
                GLFW.glfwSetCursorPosCallback(window, null);
                GLFW.glfwSetMouseButtonCallback(window, null);
                GLFW.glfwSetKeyCallback(window, null);
                GLFW.glfwSetWindowFocusCallback(window, null);
            }
            mc.setWindowActive(false);
            mouse().worldphysics$grabbed(mc.screen == null);
            synchronized (TICK) {
                ticks++;
                TICK.notifyAll();
            }
        });
        final Thread thread = new Thread(Stage::play, "Scenes");
        thread.setDaemon(true);
        thread.start();
    }

    private static void play() {
        final ClientGameTestContext context = new ClientGameTestContext();
        try {
            context.waitFor(mc -> mc.screen instanceof TitleScreen && mc.getOverlay() == null, 2400);
            for (final FabricClientGameTest scene : FabricLoader.getInstance().getEntrypoints("fabric-client-gametest", FabricClientGameTest.class)) {
                scene.runTest(context);
            }
            context.runOnClient(Minecraft::stop);
        } catch (final Throwable e) {
            WorldPhysics.LOGGER.error("The scene failed", e);
            Runtime.getRuntime().halt(1);
        }
    }

    private static dev.worldphysics.testmixin.MouseHandlerAccessor mouse() {
        return (dev.worldphysics.testmixin.MouseHandlerAccessor) Minecraft.getInstance().mouseHandler;
    }

    private static void press(final Minecraft mc, final String key) {
        mc.screen.children().stream().filter(c -> c instanceof final AbstractButton button && button.getMessage().equals(Component.translatable(key)))
                .map(AbstractButton.class::cast).findFirst().orElseThrow(() -> new AssertionError("no button " + key)).onPress();
    }

    public interface FabricClientGameTest {
        void runTest(ClientGameTestContext context);
    }

    public static final class ClientGameTestContext {
        public TestInput getInput() {
            return new TestInput(this);
        }

        public WorldBuilder worldBuilder() {
            return new WorldBuilder(this);
        }

        public void runOnClient(final Consumer<Minecraft> what) {
            this.computeOnClient(mc -> {
                what.accept(mc);
                return null;
            });
        }

        public <T> T computeOnClient(final Function<Minecraft, T> what) {
            final Minecraft mc = Minecraft.getInstance();
            return mc.submit(() -> what.apply(mc)).join();
        }

        public void waitTick() {
            this.waitTicks(1);
        }

        public void waitTicks(final int count) {
            synchronized (TICK) {
                final long until = ticks + count;
                while (ticks < until) {
                    try {
                        TICK.wait();
                    } catch (final InterruptedException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
        }

        public int waitFor(final Predicate<Minecraft> what, final int most) {
            for (int i = 0; i <= most; i++) {
                if (Minecraft.getInstance() != null && this.computeOnClient(what::test)) {
                    return i;
                }
                this.waitTick();
            }
            throw new AssertionError("waited in vain for " + most + " ticks, on the screen: " + Minecraft.getInstance().screen);
        }

        public void setScreen(final Supplier<Screen> screen) {
            this.runOnClient(mc -> mc.setScreen(screen.get()));
        }

        public void clickScreenButton(final String key) {
            this.runOnClient(mc -> press(mc, key));
        }

        public void takeScreenshot(final TestScreenshotOptions options) {
            this.waitTick();
            this.runOnClient(mc -> {
                try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    Files.createDirectories(options.folder);
                    image.writeToFile(options.folder.resolve(options.name + ".png"));
                } catch (final java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
        }
    }

    public record TestScreenshotOptions(String name, Path folder) {
        public static TestScreenshotOptions of(final String name) {
            return new TestScreenshotOptions(name, Path.of("screenshots"));
        }

        public TestScreenshotOptions disableCounterPrefix() {
            return this;
        }

        public TestScreenshotOptions withDestinationDir(final Path where) {
            return new TestScreenshotOptions(this.name, where);
        }
    }

    public record TestInput(ClientGameTestContext context) {
        private void set(final Function<Options, KeyMapping> which, final boolean down) {
            this.context.runOnClient(mc -> {
                final InputConstants.Key key = InputConstants.getKey(which.apply(mc.options).saveString());
                KeyMapping.set(key, down);
                if (down) {
                    KeyMapping.click(key);
                }
            });
        }

        public void holdKey(final Function<Options, KeyMapping> which) {
            this.set(which, true);
        }

        public void releaseKey(final Function<Options, KeyMapping> which) {
            this.set(which, false);
        }

        public void holdKeyFor(final Function<Options, KeyMapping> which, final int count) {
            this.holdKey(which);
            this.context.waitTicks(count);
            this.releaseKey(which);
        }

        public void pressKey(final Function<Options, KeyMapping> which) {
            this.holdKeyFor(which, 1);
        }

        public void setCursorPos(final double x, final double y) {
            this.context.runOnClient(mc -> {
                mouse().worldphysics$x(x);
                mouse().worldphysics$y(y);
            });
        }
    }

    public record WorldBuilder(ClientGameTestContext context) {
        public TestSingleplayerContext create() {
            final String name = "scene" + System.nanoTime();
            this.context.runOnClient(mc -> {
                final GameRules rules = new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures());
                rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
                rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
                rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                rules.getRule(GameRules.RULE_SENDCOMMANDFEEDBACK).set(false, null);
                mc.createWorldOpenFlows().createFreshLevel(name, new LevelSettings(name, GameType.CREATIVE, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT),
                        new WorldOptions(1, false, false), WorldPresets::createFlatWorldDimensions, mc.screen);
            });
            return new TestSingleplayerContext(this.context, name).entered();
        }
    }

    public record TestSingleplayerContext(ClientGameTestContext context, String name) {
        private TestSingleplayerContext entered() {
            this.context.waitFor(mc -> {
                if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen) { // flat worlds count as experimental
                    press(mc, "selectWorld.backupJoinSkipButton");
                }
                return mc.level != null && mc.player != null && mc.screen == null;
            }, 1200);
            return this;
        }

        public TestSingleplayerContext getServer() {
            return this;
        }

        public TestSingleplayerContext getClientWorld() {
            return this;
        }

        public TestSingleplayerContext getWorldSave() {
            return this;
        }

        public TestSingleplayerContext open() {
            this.context.runOnClient(mc -> mc.createWorldOpenFlows().openWorld(this.name, () -> {
            }));
            return this.entered();
        }

        public void waitForChunksRender() {
            this.context.waitTicks(20);
            this.context.waitFor(mc -> mc.levelRenderer.hasRenderedAllSections(), 1200);
        }

        public void runOnServer(final Consumer<MinecraftServer> what) {
            this.computeOnServer(server -> {
                what.accept(server);
                return null;
            });
        }

        public <T> T computeOnServer(final Function<MinecraftServer, T> what) {
            final MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
            return server.submit(() -> what.apply(server)).join();
        }

        public void close() {
            this.context.runOnClient(mc -> {
                mc.level.disconnect();
                mc.disconnect();
                mc.setScreen(new TitleScreen());
            });
            this.context.waitTicks(5);
        }
    }
}
