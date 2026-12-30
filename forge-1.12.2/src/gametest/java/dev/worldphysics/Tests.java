package dev.worldphysics;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Runs all tests at the same time next to each other, then those that want to be alone. */
public final class Tests {
    private static final int ROW = 10, SPACE = 36;
    private final WorldServer world;
    private final List<Method> together = new ArrayList<>(), alone = new ArrayList<>();
    private final List<H> running = new ArrayList<>();
    private int wait = 60, passed, failed;
    private double slowest;
    public volatile boolean over;

    /** @param mode tests, or tests: and a part of the names of classes or methods */
    public Tests(final MinecraftServer server, final String mode) {
        Structures.busy = Double.MAX_VALUE; // the results shall not depend on how fast the computer is
        this.world = server.getWorld(0);
        final boolean others = mode.contains("!");
        final List<String> wanted = mode.contains(":") ? Arrays.asList(mode.substring(mode.indexOf(':') + (others ? 2 : 1)).split(",")) : new ArrayList<>();
        for (final String name : new String[]{"Checks", "WorkingChecks", "NewChecks"}) {
            final Class<?> type;
            try {
                type = Class.forName("dev.worldphysics." + name);
            } catch (final ClassNotFoundException e) {
                continue;
            }
            for (final Method method : type.getDeclaredMethods()) {
                if (Arrays.equals(method.getParameterTypes(), new Class<?>[]{H.class}) && method.getReturnType() == void.class && !method.isSynthetic() && !java.lang.reflect.Modifier.isPrivate(method.getModifiers())
                        && (wanted.isEmpty() || wanted.stream().anyMatch(w -> (name + "." + method.getName()).contains(w)) != others)) {
                    (method.getName().startsWith("alone_") ? this.alone : this.together).add(method);
                }
            }
        }
        this.together.sort(Comparator.comparing(Method::getName));
        server.addScheduledTask(() -> {
            this.world.getGameRules().setOrCreateGameRule("doMobSpawning", "false");
            this.world.getGameRules().setOrCreateGameRule("doDaylightCycle", "false");
            this.world.getGameRules().setOrCreateGameRule("doWeatherCycle", "false");
            Config.maxStructures = 1000;
            for (final EntityPlayerMP player : server.getPlayerList().getPlayers()) {
                player.capabilities.isFlying = true;
                player.sendPlayerAbilities();
                player.connection.setPlayerLocation(0, 85, 0, 0, 40);
            }
        });
    }

    private void start(final Method method, final int place) {
        final int rows = 1 + (Math.max(1, this.together.size()) - 1) / ROW;
        final H h = new H(this.world, method.getName(), new BlockPos((place % ROW - ROW / 2) * SPACE, 60, (place / ROW - rows / 2) * SPACE));
        this.running.add(h);
        try {
            method.setAccessible(true);
            method.invoke(null, h);
        } catch (final Throwable e) {
            final Throwable cause = e.getCause() == null ? e : e.getCause();
            h.result = "at once: " + cause + " at " + Arrays.stream(cause.getStackTrace()).filter(s -> s.getClassName().startsWith("dev.worldphysics")).limit(4).map(StackTraceElement::toString).reduce("", (a, b) -> a + " | " + b);
        }
    }

    @SubscribeEvent
    public void tick(final TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || this.over || --this.wait > 0) {
            return;
        }
        if (this.wait == 0) {
            for (int i = 0; i < this.together.size(); i++) {
                this.start(this.together.get(i), i);
            }
        }
        this.slowest = Math.max(this.slowest, Structures.lastMillis);
        for (final H h : new ArrayList<>(this.running)) {
            if (h.result != null || h.tick()) {
                this.running.remove(h);
                System.out.println("TRIAL " + (h.result.isEmpty() ? "ok     " : "FAILED ") + h.name + " " + h.result);
                this.passed += h.result.isEmpty() ? 1 : 0;
                this.failed += h.result.isEmpty() ? 0 : 1;
            }
        }
        if (this.running.isEmpty()) {
            if (!this.alone.isEmpty()) {
                this.start(this.alone.remove(0), this.together.size() + this.alone.size());
            } else {
                System.out.println("TRIAL result: " + this.passed + " passed, " + this.failed + " failed, slowest tick of the physics " + this.slowest + " ms");
                this.over = true;
            }
        }
    }
}
