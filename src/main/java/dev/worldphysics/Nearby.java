package dev.worldphysics;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** What the blocks of a structure see of all entities: only items that lie on it, for hoppers. The boxes are in the coordinates of the structure. */
public record Nearby(Within within, LevelEntityGetter<Entity> all) implements LevelEntityGetter<Entity> {
    @Override
    public @Nullable Entity get(final int id) {
        return this.all.get(id);
    }

    @Override
    public @Nullable Entity get(final UUID id) {
        return this.all.get(id);
    }

    @Override
    public Iterable<Entity> getAll() {
        return List.of();
    }

    @Override
    public <U extends Entity> void get(final EntityTypeTest<Entity, U> type, final AbortableIterationConsumer<U> consumer) {
    }

    @Override
    public void get(final AABB box, final Consumer<Entity> output) {
        this.within.items(this.all, box, output);
    }

    @Override
    public <U extends Entity> void get(final EntityTypeTest<Entity, U> type, final AABB box, final AbortableIterationConsumer<U> consumer) {
        final boolean[] done = new boolean[1];
        this.within.items(this.all, box, entity -> {
            final U wanted = done[0] ? null : type.tryCast(entity);
            if (wanted != null) {
                done[0] = consumer.accept(wanted).shouldAbort();
            }
        });
    }
}