package dev.worldphysics;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gamerules.GameRules;

/** Tells what went wrong in all versions of the game. */
final class Check {
    private Check() {
    }

    private static int fires;

    /** What fell out of an earlier test must not lie in the way of this one. */
    static void tidy(final GameTestHelper h) {
        final net.minecraft.world.phys.AABB box = h.getBounds().inflate(3);
        for (final FallingStructure s : java.util.List.copyOf(Structures.in(h.getLevel()))) {
            if (s.tickCount > 0 && box.contains(s.position())) { // what only reaches over belongs to the test next door, which may have started already
                WorldPhysics.LOGGER.info("TEST leftover: {} blocks with {} at {}, {} ticks old", s.states.length, s.states[0].getBlock().getDescriptionId(), s.position(), s.tickCount);
                s.discard();
            }
        }
    }

    /** Lets fire spread without a player nearby. Every test that asked for it says when it is done, the last one puts the rule back. */
    static void fireAnywhere(final ServerLevel level, final boolean start) {
        fires += start ? 1 : -1;
        final boolean anywhere = fires > 0;
        //#if >=1.21.11
        level.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, anywhere ? -1 : 128, level.getServer());
        //#elseif >=1.21.5
        //$$ level.getGameRules().getRule(GameRules.RULE_ALLOWFIRETICKAWAYFROMPLAYERS).set(anywhere, level.getServer());
        //#else
        //$$ level.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(anywhere, level.getServer()); // the test server does without
        //#endif
    }

    /** What a structure writes into the file of the world. */
    static CompoundTag saved(final FallingStructure s) {
        final boolean done;
        //#if >=1.21.6
        final var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, s.registryAccess());
        done = s.save(out);
        final CompoundTag tag = out.buildResult();
        //#else
        //$$ final CompoundTag tag = new CompoundTag();
        //$$ done = s.save(tag);
        //#endif
        if (!done) {
            throw new IllegalStateException("not saved");
        }
        return tag;
    }

    static FallingStructure loaded(final CompoundTag tag, final ServerLevel level) {
        //#if >=1.21.6
        final var in = net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), tag);
        //#else
        //$$ final CompoundTag in = tag;
        //#endif
        return (FallingStructure) net.minecraft.world.entity.EntityType.loadEntityRecursive(in, level, net.minecraft.world.entity.EntitySpawnReason.LOAD, e -> e);
    }

    static void that(final GameTestHelper h, final boolean holds, final String otherwise) {
        //#if >=1.21.5 && <1.21.11
        //$$ h.assertTrue(holds, net.minecraft.network.chat.Component.literal(otherwise));
        //#else
        h.assertTrue(holds, otherwise);
        //#endif
    }
}
