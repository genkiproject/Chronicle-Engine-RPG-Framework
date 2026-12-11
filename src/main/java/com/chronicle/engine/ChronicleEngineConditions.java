package com.chronicle.engine;

import com.chronicle.engine.data.JsonUtil;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;

import java.util.List;

public final class ChronicleEngineConditions {
    private ChronicleEngineConditions() {
    }

    public static boolean all(Player player, List<JsonObject> conditions) {
        for (JsonObject condition : conditions) {
            if (!test(player, null, condition)) {
                return false;
            }
        }
        return true;
    }

    public static boolean test(Player player, JsonObject condition) {
        return test(player, null, condition);
    }

    /**
     * Team snapshots must honor character selectors even after the one-time
     * quest unlock conditions cease to be true. Progress/flag conditions are
     * intentionally excluded here; acceptance still tests the complete list.
     */
    public static boolean matchesPlayerPersistedConditions(Player player, List<JsonObject> conditions) {
        return matchesPlayerPersistedConditions(player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG), conditions);
    }

    static boolean matchesPlayerPersistedConditions(CompoundTag persisted, List<JsonObject> conditions) {
        for (JsonObject condition : conditions) {
            if (!matchesPlayerPersistedCondition(persisted, condition)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesPlayerPersistedCondition(CompoundTag persisted, JsonObject condition) {
        if (!containsPlayerPersistedCondition(condition)) {
            return true;
        }
        String type = JsonUtil.string(condition, "condition", "chronicle_engine:always");
        return switch (type) {
            case "chronicle_engine:player_persisted" -> playerPersistedMatches(persisted, condition);
            case "chronicle_engine:and" -> matchesPlayerPersistedConditions(persisted, JsonUtil.objects(condition, "conditions"));
            case "chronicle_engine:or" -> JsonUtil.objects(condition, "conditions").stream()
                    .filter(ChronicleEngineConditions::containsPlayerPersistedCondition)
                    .anyMatch(child -> matchesPlayerPersistedCondition(persisted, child));
            case "chronicle_engine:not" -> !matchesPlayerPersistedCondition(persisted, JsonUtil.object(condition, "inner"));
            default -> true;
        };
    }

    private static boolean containsPlayerPersistedCondition(JsonObject condition) {
        String type = JsonUtil.string(condition, "condition", "chronicle_engine:always");
        if ("chronicle_engine:player_persisted".equals(type)) {
            return true;
        }
        if ("chronicle_engine:not".equals(type)) {
            return containsPlayerPersistedCondition(JsonUtil.object(condition, "inner"));
        }
        if ("chronicle_engine:and".equals(type) || "chronicle_engine:or".equals(type)) {
            return JsonUtil.objects(condition, "conditions").stream().anyMatch(ChronicleEngineConditions::containsPlayerPersistedCondition);
        }
        return false;
    }

    public static boolean test(Player player, Entity entity, JsonObject condition) {
        if (condition == null || condition.entrySet().isEmpty()) {
            return true;
        }
        String type = JsonUtil.string(condition, "condition", "chronicle_engine:always");
        return switch (type) {
            case "chronicle_engine:always" -> true;
            case "chronicle_engine:has_flag" ->
                    ChronicleEnginePlayerData.hasFlag(player, JsonUtil.string(condition, "flag", ""));
            case "chronicle_engine:player_persisted" -> playerPersistedMatches(player, condition);
            case "chronicle_engine:offer_ready" -> player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
                    && ChronicleEngineQuestService.offerReady(serverPlayer, JsonUtil.string(condition, "questId", ""),
                    JsonUtil.string(condition, "phaseId", ""));
            case "chronicle_engine:quest_accepted" ->
                    ChronicleEnginePlayerData.isQuestActive(player, JsonUtil.string(condition, "questId", ""));
            case "chronicle_engine:quest_not_started" -> {
                String questId = JsonUtil.string(condition, "questId", "");
                yield !ChronicleEnginePlayerData.isQuestActive(player, questId) && !ChronicleEnginePlayerData.isQuestCompleted(player, questId);
            }
            case "chronicle_engine:quest_phase" -> {
                String questId = JsonUtil.string(condition, "questId", "");
                String phaseId = JsonUtil.string(condition, "phaseId", "");
                yield ChronicleEnginePlayerData.isQuestActive(player, questId) && phaseId.equals(ChronicleEnginePlayerData.phase(player, questId));
            }
            case "chronicle_engine:and" -> {
                for (JsonObject child : JsonUtil.objects(condition, "conditions")) {
                    if (!test(player, entity, child)) {
                        yield false;
                    }
                }
                yield true;
            }
            case "chronicle_engine:or" -> {
                for (JsonObject child : JsonUtil.objects(condition, "conditions")) {
                    if (test(player, entity, child)) {
                        yield true;
                    }
                }
                yield false;
            }
            case "chronicle_engine:not" -> !test(player, entity, JsonUtil.object(condition, "inner"));
            case "chronicle_engine:entity_name" -> entityNameMatches(entity, JsonUtil.string(condition, "namePattern", ""));
            case "chronicle_engine:villager_profession" -> villagerProfessionMatches(entity, JsonUtil.string(condition, "profession", ""));
            default -> {
                ChronicleEngine.LOGGER.warn("Unknown ChronicleEngine condition type: {}", type);
                yield false;
            }
        };
    }

    /** Reads Forge's death-persistent player compound without creating or changing it. */
    private static boolean playerPersistedMatches(Player player, JsonObject condition) {
        return playerPersistedMatches(player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG), condition);
    }

    static boolean playerPersistedMatches(CompoundTag persisted, JsonObject condition) {
        String key = JsonUtil.string(condition, "key", "");
        JsonElement expected = condition.get("value");
        if (key.isBlank() || expected == null || !expected.isJsonPrimitive()) {
            return false;
        }
        // Dots are literal key characters: taoa19.character is not a nested NBT path.
        Tag actual = persisted.get(key);
        JsonPrimitive value = expected.getAsJsonPrimitive();
        if (value.isBoolean()) {
            return actual instanceof NumericTag number && (number.getAsByte() != 0) == value.getAsBoolean();
        }
        if (value.isNumber()) {
            return actual instanceof NumericTag number && Double.compare(number.getAsDouble(), value.getAsDouble()) == 0;
        }
        return actual instanceof StringTag string && string.getAsString().equals(value.getAsString());
    }

    private static boolean entityNameMatches(Entity entity, String pattern) {
        if (entity == null || pattern.isBlank()) {
            return false;
        }
        String name = entity.getName().getString();
        return name.equals(pattern) || name.contains(pattern) || name.matches(pattern);
    }

    private static boolean villagerProfessionMatches(Entity entity, String profession) {
        if (!(entity instanceof Villager villager) || profession.isBlank()) {
            return false;
        }
        String id = villager.getVillagerData().getProfession().toString();
        return id.equals(profession) || id.endsWith(":" + profession);
    }
}


