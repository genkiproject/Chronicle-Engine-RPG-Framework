package com.chronicle.engine;

import com.chronicle.engine.data.JsonUtil;
import com.chronicle.engine.data.QuestSpec;
import com.google.gson.JsonObject;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Optional;

public final class ChronicleEngineItems {
    private ChronicleEngineItems() {
    }

    public static boolean hasItem(ServerPlayer player, String itemId, int count) {
        int remaining = count;
        if (remaining <= 0) {
            return true;
        }
        for (ItemStack stack : carriedItems(player)) {
            if (matches(stack, itemId)) {
                remaining -= stack.getCount();
                if (remaining <= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean removeItem(ServerPlayer player, String itemId, int count) {
        return removeItems(player, Map.of(itemId, count));
    }

    /** Preflight all slots/costs; apply together and restore earlier slots on adapter failure. */
    public static boolean removeItems(ServerPlayer player, Map<String, Integer> costs) {
        List<InventoryMutation> mutations = removalPlan(player, costs);
        return mutations != null && applyMutations(player, mutations);
    }

    /** Uses the same complete delivery plan as removeItems, without changing any slot. */
    public static boolean hasItems(ServerPlayer player, Map<String, Integer> costs) {
        return removalPlan(player, costs) != null;
    }

    private static List<InventoryMutation> removalPlan(ServerPlayer player, Map<String, Integer> costs) {
        Map<String, Integer> remaining = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> cost : costs.entrySet()) {
            if (cost.getValue() == null || cost.getValue() < 0) {
                return null;
            }
            remaining.put(cost.getKey(), cost.getValue());
        }
        List<InventoryMutation> mutations = new ArrayList<>();
        try {
            for (ChronicleEngineInventoryAccess.Access access : ChronicleEngineInventoryAccess.accesses(player)) {
                ItemStack before = access.slot().stack().copy();
                for (Map.Entry<String, Integer> cost : remaining.entrySet()) {
                    if (cost.getValue() > 0 && matches(before, cost.getKey())) {
                        int removed = Math.min(cost.getValue(), before.getCount());
                        ItemStack after = before.copy();
                        after.shrink(removed);
                        mutations.add(new InventoryMutation(access, before, after));
                        cost.setValue(cost.getValue() - removed);
                        break;
                    }
                }
            }
        } catch (RuntimeException exception) {
            ChronicleEngine.LOGGER.error("Cannot inspect an inventory adapter for {}", player.getGameProfile().getName(), exception);
            return null;
        }
        if (remaining.values().stream().anyMatch(count -> count > 0)) {
            return null;
        }
        return mutations;
    }

    private static boolean applyMutations(ServerPlayer player, List<InventoryMutation> mutations) {
        int applied = 0;
        Set<ChronicleEngineInventoryAccess.Provider> changed = new LinkedHashSet<>();
        try {
            for (InventoryMutation mutation : mutations) {
                applied++;
                changed.add(mutation.access().provider());
                mutation.access().slot().setStack(mutation.after().copy());
            }
        } catch (RuntimeException exception) {
            for (int i = applied - 1; i >= 0; i--) {
                InventoryMutation mutation = mutations.get(i);
                try {
                    mutation.access().slot().setStack(mutation.before().copy());
                } catch (RuntimeException rollbackFailure) {
                    exception.addSuppressed(rollbackFailure);
                }
            }
            notifyInventoryChanged(player, changed);
            ChronicleEngine.LOGGER.error("Inventory adapter delivery failed; attempted rollback for {}", player.getGameProfile().getName(), exception);
            return false;
        }
        notifyInventoryChanged(player, changed);
        return true;
    }

    public static int countItem(ServerPlayer player, String itemId) {
        int total = 0;
        for (ItemStack stack : carriedItems(player)) {
            if (matches(stack, itemId)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static List<ItemStack> carriedItems(ServerPlayer player) {
        List<ItemStack> stacks = new ArrayList<>();
        try {
            for (ChronicleEngineInventoryAccess.Access access : ChronicleEngineInventoryAccess.accesses(player)) {
                stacks.add(access.slot().stack());
            }
        } catch (RuntimeException exception) {
            ChronicleEngine.LOGGER.error("Cannot inspect an inventory adapter for {}", player.getGameProfile().getName(), exception);
            return List.of();
        }
        return stacks;
    }

    private static void notifyInventoryChanged(ServerPlayer player, Set<ChronicleEngineInventoryAccess.Provider> providers) {
        for (ChronicleEngineInventoryAccess.Provider provider : providers) {
            try {
                provider.onChanged(player);
            } catch (RuntimeException exception) {
                ChronicleEngine.LOGGER.error("Inventory adapter change notification failed for {}", player.getGameProfile().getName(), exception);
            }
        }
    }

    private record InventoryMutation(ChronicleEngineInventoryAccess.Access access, ItemStack before, ItemStack after) {
    }

    public static boolean matches(ItemStack stack, String itemId) {
        if (stack.isEmpty() || itemId == null || itemId.isBlank()) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key.toString().equals(itemId);
    }

    public static void giveItem(ServerPlayer player, String itemId, int count) {
        Optional<Item> optional = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(itemId));
        if (optional.isEmpty()) {
            ChronicleEngine.LOGGER.warn("Unknown item reward: {}", itemId);
            return;
        }
        giveItem(player, itemId, count, "");
    }

    public static void giveItem(ServerPlayer player, String itemId, int count, String nbt) {
        Optional<Item> optional = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(itemId));
        if (optional.isEmpty()) {
            ChronicleEngine.LOGGER.warn("Unknown item reward: {}", itemId);
            return;
        }
        ItemStack stack = new ItemStack(optional.get(), Math.max(1, count));
        if (nbt != null && !nbt.isBlank()) {
            try {
                CompoundTag tag = TagParser.parseTag(nbt);
                stack.setTag(tag);
            } catch (Exception exception) {
                ChronicleEngine.LOGGER.warn("Invalid item reward NBT for {}: {}", itemId, nbt, exception);
            }
        }
        giveStack(player, stack);
    }

    public static void giveEnchantedBook(ServerPlayer player, String enchantmentId, int level) {
        ResourceLocation id = ResourceLocation.tryParse(enchantmentId);
        Optional<Enchantment> enchantment = id == null
                ? Optional.empty()
                : BuiltInRegistries.ENCHANTMENT.getOptional(id);
        if (enchantment.isEmpty()) {
            ChronicleEngine.LOGGER.warn("Unknown enchantment reward: {}", enchantmentId);
            return;
        }
        ItemStack stack = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantedBookItem.addEnchantment(stack, new EnchantmentInstance(enchantment.get(), Math.max(1, level)));
        giveStack(player, stack);
    }

    public static void givePotion(ServerPlayer player, String itemId, String potionId, int count) {
        Optional<Item> optionalItem = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(itemId));
        if (optionalItem.isEmpty()) {
            ChronicleEngine.LOGGER.warn("Unknown potion item reward: {}", itemId);
            return;
        }
        ResourceLocation id = ResourceLocation.tryParse(potionId);
        Optional<Potion> potion = id == null ? Optional.empty() : BuiltInRegistries.POTION.getOptional(id);
        if (potion.isEmpty()) {
            ChronicleEngine.LOGGER.warn("Unknown potion reward: {}", potionId);
            return;
        }
        ItemStack stack = new ItemStack(optionalItem.get(), Math.max(1, count));
        PotionUtils.setPotion(stack, potion.get());
        giveStack(player, stack);
    }

    public static void giveStack(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        // Never use Inventory.add: creative players can report success while
        // deleting a full-inventory reward. Pending stacks survive logout/death.
        CompoundTag root = ChronicleEnginePlayerData.root(player);
        ListTag pending = root.getList("pendingItemRewards", Tag.TAG_COMPOUND);
        // ItemStack Count is a signed byte in vanilla NBT. Serialize a legal
        // one-item template before splitting, otherwise e.g. 200 becomes -56
        // and is discarded as empty on the very first delivery attempt.
        ChronicleEngineRewardQueue.append(pending, stack.copyWithCount(1).save(new CompoundTag()),
                stack.getCount(), stack.getMaxStackSize());
        root.put("pendingItemRewards", pending);
        deliverPendingRewards(player);
    }

    /** Retry safe delivery into vanilla plus registered extra slots; never discard a remainder. */
    public static void deliverPendingRewards(ServerPlayer player) {
        if (!player.isAlive()) return;
        CompoundTag root = ChronicleEnginePlayerData.root(player);
        ListTag pending = root.getList("pendingItemRewards", Tag.TAG_COMPOUND);
        if (pending.isEmpty()) return;
        ListTag remaining = new ListTag();
        for (int i = 0; i < pending.size(); i++) {
            ItemStack reward = ItemStack.of(pending.getCompound(i));
            if (reward.isEmpty()) continue;
            try {
                List<InventoryMutation> mutations = new ArrayList<>();
                List<ChronicleEngineInventoryAccess.Access> accesses = ChronicleEngineInventoryAccess.accesses(player);
                // Merge compatible stacks before occupying empty slots.
                for (int pass = 0; pass < 2 && !reward.isEmpty(); pass++) {
                    for (ChronicleEngineInventoryAccess.Access access : accesses) {
                        ItemStack before = access.slot().stack().copy();
                        if ((pass == 0 && (before.isEmpty() || !ItemStack.isSameItemSameTags(before, reward)))
                                || (pass == 1 && !before.isEmpty())) continue;
                        int room = Math.min(reward.getMaxStackSize(), 64) - before.getCount();
                        int inserted = Math.min(room, reward.getCount());
                        if (inserted <= 0) continue;
                        ItemStack after = before.isEmpty() ? reward.copy() : before.copy();
                        after.setCount(before.getCount() + inserted);
                        mutations.add(new InventoryMutation(access, before, after));
                        reward.shrink(inserted);
                        if (reward.isEmpty()) break;
                    }
                }
                if (!applyMutations(player, mutations)) reward = ItemStack.of(pending.getCompound(i));
            } catch (RuntimeException failure) {
                ChronicleEngine.LOGGER.error("Pending reward delivery failed for {}", player.getGameProfile().getName(), failure);
                reward = ItemStack.of(pending.getCompound(i));
            }
            if (!reward.isEmpty()) remaining.add(reward.save(new CompoundTag()));
        }
        root.put("pendingItemRewards", remaining);
    }

    public static void executeReward(ServerPlayer player, QuestSpec.Reward reward) {
        executeReward(player, reward.type(), reward.raw());
    }

    public static void executeReward(ServerPlayer player, String type, JsonObject raw) {
        if ("item".equals(type) || "give_item".equals(type)) {
            giveItem(
                    player,
                    JsonUtil.string(raw, "itemId", ""),
                    JsonUtil.integer(raw, "count", 1),
                    JsonUtil.string(raw, "nbt", "")
            );
        } else if ("enchanted_book".equals(type)) {
            giveEnchantedBook(
                    player,
                    JsonUtil.string(raw, "enchantmentId", ""),
                    JsonUtil.integer(raw, "level", 1)
            );
        } else if ("random_enchanted_book".equals(type)) {
            giveRandomEnchantedBook(player, raw);
        } else if ("random_item".equals(type)) {
            giveRandomItem(player, raw);
        } else if ("potion".equals(type)) {
            givePotion(
                    player,
                    JsonUtil.string(raw, "itemId", "minecraft:potion"),
                    JsonUtil.string(raw, "potionId", "minecraft:water"),
                    JsonUtil.integer(raw, "count", 1)
            );
        } else if ("random_potion".equals(type)) {
            giveRandomPotion(player, raw);
        } else if ("command".equals(type) || "run_command".equals(type)) {
            runCommand(player, JsonUtil.string(raw, "command", ""));
        } else if (!type.isBlank()) {
            ChronicleEngine.LOGGER.warn("Unknown reward/action type: {}", type);
        }
    }

    public static boolean canPay(ServerPlayer player, QuestSpec.Reward cost) {
        if (!"item".equals(cost.type())) {
            return false;
        }
        return ChronicleEngineWalletService.canPay(
                player,
                JsonUtil.string(cost.raw(), "itemId", ""),
                JsonUtil.integer(cost.raw(), "count", 1)
        );
    }

    public static boolean pay(ServerPlayer player, QuestSpec.Reward cost) {
        if (!"item".equals(cost.type())) {
            return false;
        }
        return ChronicleEngineWalletService.pay(
                player,
                JsonUtil.string(cost.raw(), "itemId", ""),
                JsonUtil.integer(cost.raw(), "count", 1)
        );
    }

    public static String describe(QuestSpec.Reward reward) {
        if ("item".equals(reward.type()) || "give_item".equals(reward.type())) {
            String itemId = JsonUtil.string(reward.raw(), "itemId", "");
            String nbt = JsonUtil.string(reward.raw(), "nbt", "");
            return itemId + (nbt.isBlank() ? "" : nbt) + " x" + JsonUtil.integer(reward.raw(), "count", 1);
        }
        if ("enchanted_book".equals(reward.type())) {
            return JsonUtil.string(reward.raw(), "enchantmentId", "") + " "
                    + JsonUtil.integer(reward.raw(), "level", 1);
        }
        if ("random_enchanted_book".equals(reward.type())) {
            return "\u968f\u673a\u9644\u9b54\u4e66";
        }
        if ("random_item".equals(reward.type())) {
            return "\u968f\u673a\u7269\u54c1";
        }
        if ("potion".equals(reward.type())) {
            return JsonUtil.string(reward.raw(), "potionId", "minecraft:water") + " x"
                    + JsonUtil.integer(reward.raw(), "count", 1);
        }
        if ("random_potion".equals(reward.type())) {
            return "\u968f\u673a\u836f\u6c34";
        }
        if ("command".equals(reward.type()) || "run_command".equals(reward.type())) {
            return "/" + JsonUtil.string(reward.raw(), "command", "");
        }
        return reward.type();
    }

    private static void giveRandomEnchantedBook(ServerPlayer player, JsonObject raw) {
        if (!passesChance(player, raw)) {
            return;
        }
        List<JsonObject> valid = new ArrayList<>();
        for (JsonObject entry : JsonUtil.objects(raw, "entries")) {
            ResourceLocation id = ResourceLocation.tryParse(JsonUtil.string(entry, "enchantmentId", ""));
            if (id != null && BuiltInRegistries.ENCHANTMENT.containsKey(id)) {
                valid.add(entry);
            }
        }
        JsonObject selected = selectWeighted(player, valid);
        if (selected != null) {
            giveEnchantedBook(
                    player,
                    JsonUtil.string(selected, "enchantmentId", ""),
                    JsonUtil.integer(selected, "level", 1)
            );
        }
    }

    private static void giveRandomItem(ServerPlayer player, JsonObject raw) {
        if (!passesChance(player, raw)) {
            return;
        }
        List<JsonObject> valid = new ArrayList<>();
        for (JsonObject entry : JsonUtil.objects(raw, "entries")) {
            ResourceLocation id = ResourceLocation.tryParse(JsonUtil.string(entry, "itemId", ""));
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                valid.add(entry);
            }
        }
        JsonObject selected = selectWeighted(player, valid);
        if (selected != null) {
            giveItem(
                    player,
                    JsonUtil.string(selected, "itemId", ""),
                    JsonUtil.integer(selected, "count", 1)
            );
        }
    }

    private static void giveRandomPotion(ServerPlayer player, JsonObject raw) {
        if (!passesChance(player, raw)) {
            return;
        }
        List<JsonObject> valid = new ArrayList<>();
        for (JsonObject entry : JsonUtil.objects(raw, "entries")) {
            ResourceLocation itemId = ResourceLocation.tryParse(JsonUtil.string(entry, "itemId", "minecraft:potion"));
            ResourceLocation potionId = ResourceLocation.tryParse(JsonUtil.string(entry, "potionId", "minecraft:water"));
            if (itemId != null && potionId != null
                    && BuiltInRegistries.ITEM.containsKey(itemId)
                    && BuiltInRegistries.POTION.containsKey(potionId)) {
                valid.add(entry);
            }
        }
        JsonObject selected = selectWeighted(player, valid);
        if (selected != null) {
            givePotion(
                    player,
                    JsonUtil.string(selected, "itemId", "minecraft:potion"),
                    JsonUtil.string(selected, "potionId", "minecraft:water"),
                    JsonUtil.integer(selected, "count", 1)
            );
        }
    }

    private static boolean passesChance(ServerPlayer player, JsonObject raw) {
        double chance = raw.has("chance") ? raw.get("chance").getAsDouble() : 1.0D;
        return chance >= 1.0D || player.getRandom().nextDouble() < Math.max(0.0D, chance);
    }

    private static JsonObject selectWeighted(ServerPlayer player, List<JsonObject> entries) {
        int totalWeight = 0;
        for (JsonObject entry : entries) {
            totalWeight += Math.max(1, JsonUtil.integer(entry, "weight", 1));
        }
        if (totalWeight <= 0) {
            return null;
        }
        int roll = player.getRandom().nextInt(totalWeight);
        for (JsonObject entry : entries) {
            roll -= Math.max(1, JsonUtil.integer(entry, "weight", 1));
            if (roll < 0) {
                return entry;
            }
        }
        return entries.isEmpty() ? null : entries.get(entries.size() - 1);
    }

    public static void runCommand(ServerPlayer player, String command) {
        if (command == null || command.isBlank()) {
            return;
        }
        String resolved = command.replace("{player}", player.getGameProfile().getName());
        if (resolved.startsWith("/")) {
            resolved = resolved.substring(1);
        }
        CommandSourceStack source = player.createCommandSourceStack()
                .withPermission(4)
                .withSuppressedOutput();
        player.getServer().getCommands().performPrefixedCommand(source, resolved);
    }
}

