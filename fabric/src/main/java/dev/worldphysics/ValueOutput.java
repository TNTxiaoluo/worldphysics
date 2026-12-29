//#only <1.21.6
package dev.worldphysics;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;

/** Stands for the class of the same name that newer versions of the game bring along, and saves in the same form. */
record ValueOutput(CompoundTag tag) {
    record ValueOutputList(ListTag list) {
        ValueOutput addChild() {
            final CompoundTag child = new CompoundTag();
            this.list.add(child);
            return new ValueOutput(child);
        }
    }

    void putInt(final String name, final int value) {
        this.tag.putInt(name, value);
    }

    void putBoolean(final String name, final boolean value) {
        this.tag.putBoolean(name, value);
    }

    void putIntArray(final String name, final int[] value) {
        this.tag.putIntArray(name, value);
    }

    <T> void store(final String name, final Codec<T> codec, final T value) {
        codec.encodeStart(NbtOps.INSTANCE, value).resultOrPartial(problem -> WorldPhysics.LOGGER.warn("Could not save {}: {}", name, problem)).ifPresent(saved -> this.tag.put(name, saved));
    }

    ValueOutputList childrenList(final String name) {
        final ListTag list = new ListTag();
        this.tag.put(name, list);
        return new ValueOutputList(list);
    }
}
