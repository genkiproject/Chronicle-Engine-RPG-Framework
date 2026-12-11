package com.chronicle.engine;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/** Legal ItemStack NBT entries for the persistent, retryable item reward queue. */
final class ChronicleEngineRewardQueue {
    private ChronicleEngineRewardQueue() {}

    static void append(ListTag queue, CompoundTag singleItemTemplate, int count, int maximumStackSize) {
        int limit = Math.max(1, Math.min(64, maximumStackSize));
        for (int remaining = Math.max(0, count); remaining > 0;) {
            int amount = Math.min(limit, remaining);
            CompoundTag entry = singleItemTemplate.copy();
            entry.putByte("Count", (byte) amount);
            queue.add(entry);
            remaining -= amount;
        }
    }
}
