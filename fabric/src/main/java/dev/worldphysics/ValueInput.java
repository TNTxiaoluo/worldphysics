//#only <1.21.6
package dev.worldphysics;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Stands for the class of the same name that newer versions of the game bring along. */
record ValueInput(CompoundTag tag) {
    <T> Optional<T> read(final String name, final Codec<T> codec) {
        final Tag saved = this.tag.get(name);
        return saved == null ? Optional.empty()
                : codec.parse(NbtOps.INSTANCE, saved).resultOrPartial(problem -> WorldPhysics.LOGGER.warn("Could not read {}: {}", name, problem));
    }

    int getIntOr(final String name, final int otherwise) {
        return this.read(name, Codec.INT).orElse(otherwise);
    }

    boolean getBooleanOr(final String name, final boolean otherwise) {
        return this.read(name, Codec.BOOL).orElse(otherwise);
    }

    Optional<int[]> getIntArray(final String name) {
        return this.tag.get(name) instanceof final IntArrayTag numbers ? Optional.of(numbers.getAsIntArray()) : Optional.empty();
    }

    List<ValueInput> childrenListOrEmpty(final String name) {
        final List<ValueInput> children = new ArrayList<>();
        if (this.tag.get(name) instanceof final ListTag list) {
            for (final Tag child : list) {
                if (child instanceof final CompoundTag one) {
                    children.add(new ValueInput(one));
                }
            }
        }
        return children;
    }
}
