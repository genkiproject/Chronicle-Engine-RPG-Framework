package com.chronicle.engine;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Server-side extension point for extra carried inventories, without guessing mod-private NBT. */
public final class ChronicleEngineInventoryAccess {
    private static final Map<String, Provider> PROVIDERS = new LinkedHashMap<>();
    private static final Provider VANILLA = new Provider() {
        @Override
        public List<Slot> slots(ServerPlayer player) {
            List<Slot> slots = new ArrayList<>();
            // Respect the actual list size, including mods that expand Inventory.items itself.
            for (int i = 0; i < player.getInventory().items.size(); i++) {
                int index = i;
                slots.add(slot(() -> player.getInventory().items.get(index), stack -> player.getInventory().items.set(index, stack)));
            }
            for (int i = 0; i < player.getInventory().offhand.size(); i++) {
                int index = i;
                slots.add(slot(() -> player.getInventory().offhand.get(index), stack -> player.getInventory().offhand.set(index, stack)));
            }
            return slots;
        }

        @Override
        public void onChanged(ServerPlayer player) {
            player.getInventory().setChanged();
            player.containerMenu.broadcastChanges();
        }
    };

    private ChronicleEngineInventoryAccess() {
    }

    /** Register once during server/mod initialization; the same id replaces its previous adapter. */
    public static synchronized void register(String id, Provider provider) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Inventory adapter id must not be blank");
        }
        PROVIDERS.put(id, Objects.requireNonNull(provider));
    }

    public static synchronized void unregister(String id) {
        PROVIDERS.remove(id);
    }

    public static Slot slot(Supplier<ItemStack> getter, Consumer<ItemStack> setter) {
        Objects.requireNonNull(getter);
        Objects.requireNonNull(setter);
        return new Slot() {
            @Override
            public ItemStack stack() {
                return getter.get();
            }

            @Override
            public void setStack(ItemStack stack) {
                setter.accept(stack);
            }
        };
    }

    static List<Access> accesses(ServerPlayer player) {
        List<Provider> providers;
        synchronized (ChronicleEngineInventoryAccess.class) {
            providers = new ArrayList<>(PROVIDERS.values());
        }
        providers.add(0, VANILLA);
        List<Access> accesses = new ArrayList<>();
        for (Provider provider : providers) {
            for (Slot slot : provider.slots(player)) {
                accesses.add(new Access(provider, Objects.requireNonNull(slot)));
            }
        }
        return accesses;
    }

    /**
     * Enumerate EXTRA slots only: do not expose vanilla main/offhand slots again,
     * or expose the same backing slot through multiple providers. Return an empty
     * list when unavailable. Accessors and onChanged run on the server thread.
     */
    @FunctionalInterface
    public interface Provider {
        List<Slot> slots(ServerPlayer player);

        default void onChanged(ServerPlayer player) {
        }
    }

    /** setStack must synchronously store the exact stack and allow restoration on rollback. */
    public interface Slot {
        ItemStack stack();

        void setStack(ItemStack stack);
    }

    record Access(Provider provider, Slot slot) {
    }
}
