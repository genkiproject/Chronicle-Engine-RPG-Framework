package com.chronicle.engine.client;

import com.chronicle.engine.data.MarkdownText;
import net.minecraft.network.chat.Component;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class ChronicleEngineEditorDocument {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final String path;
    private final String kind;
    private final JsonObject root;
    private boolean dirty;

    private ChronicleEngineEditorDocument(String path, String kind, JsonObject root, boolean dirty) {
        this.path = path;
        this.kind = kind;
        this.root = root;
        this.dirty = dirty;
    }

    static ChronicleEngineEditorDocument parse(String path, String content) {
        JsonElement parsed = JsonParser.parseString(content);
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("Document root is not an object");
        }
        return new ChronicleEngineEditorDocument(path, kindFromPath(path), parsed.getAsJsonObject(), false);
    }

    static ChronicleEngineEditorDocument create(String kind, int index) {
        String suffix = index <= 1 ? "" : "_" + index;
        String id = "chronicle:new_" + kind + suffix;
        JsonObject root = new JsonObject();
        String path;
        switch (kind) {
            case "group" -> {
                path = "groups/new_group" + suffix + ".json";
                root.addProperty("id", id);
                putText(root, "displayName", "New Group");
                root.addProperty("color", "#E3B880");
                root.addProperty("sortOrder", 0);
                root.add("chapters", new JsonArray());
                addChapter(root, "Chapter 1");
            }
            case "dialogue" -> {
                path = "dialogues/new_dialogue" + suffix + ".json";
                root.addProperty("id", id);
                putText(root, "defaultNpc", "New NPC");
                root.addProperty("startNodeId", "root");
                root.addProperty("allowEscClose", true);
                JsonObject node = new JsonObject();
                node.addProperty("nodeId", "root");
                putText(node, "text", "Write the first line of dialogue here.");
                node.add("choices", new JsonArray());
                JsonArray nodes = new JsonArray();
                nodes.add(node);
                root.add("nodes", nodes);
            }
            case "npc" -> {
                path = "npc/new_npc" + suffix + ".json";
                root.addProperty("entityType", "minecraft:villager");
                root.addProperty("cancelVanillaInteract", true);
                root.addProperty("dialogueDistance", 8);
                root.addProperty("shouldLookAtPlayer", true);
                root.addProperty("shouldStopMoving", true);
                JsonObject binding = new JsonObject();
                binding.addProperty("bindingId", "default");
                binding.addProperty("dialogueId", "chronicle:new_dialogue");
                JsonObject condition = new JsonObject();
                condition.addProperty("condition", "chronicle_engine:always");
                binding.add("condition", condition);
                binding.addProperty("priority", 0);
                JsonArray bindings = new JsonArray();
                bindings.add(binding);
                root.add("bindings", bindings);
            }
            case "shop" -> {
                path = "shops/new_shop" + suffix + ".json";
                root.addProperty("shopId", id);
                putText(root, "displayName", "New Shop");
                putText(root, "description", "Choose what this shop sells.");
                JsonObject open = new JsonObject();
                open.addProperty("condition", "chronicle_engine:always");
                root.add("openCondition", open);
                JsonObject category = new JsonObject();
                category.addProperty("categoryId", "general");
                putText(category, "displayName", "General");
                category.addProperty("sortOrder", 0);
                category.addProperty("formatting", "WHITE");
                JsonArray categories = new JsonArray();
                categories.add(category);
                root.add("categories", categories);
                root.add("entries", new JsonObject());
            }
            case "wallet" -> {
                path = "wallet/new_currency" + suffix + ".json";
                root.addProperty("currencyId", "minecraft:emerald");
                root.addProperty("itemId", "minecraft:emerald");
                putText(root, "displayName", "Emerald");
                root.addProperty("sortOrder", 0);
                JsonArray ids = new JsonArray();
                ids.add("minecraft:emerald");
                root.add("itemIds", ids);
            }
            default -> {
                path = "quests/new_quest" + suffix + ".json";
                root.addProperty("id", id);
                root.addProperty("category", "main");
                putText(root, "displayName", "New Quest");
                putText(root, "description", "Describe why the player should do this.");
                root.addProperty("sortOrder", 0);
                root.addProperty("repeatable", false);
                root.addProperty("teamSync", false);
                root.addProperty("mode", "PROGRESSION");
                root.addProperty("initialPhaseId", "start");
                root.add("unlockConditions", new JsonArray());
                root.add("completionRewards", new JsonArray());
                JsonObject phase = new JsonObject();
                phase.addProperty("phaseId", "start");
                putText(phase, "displayName", "First Step");
                putText(phase, "description", "Tell the player what to do first.");
                phase.add("objectives", new JsonArray());
                phase.add("transitions", new JsonArray());
                JsonArray phases = new JsonArray();
                phases.add(phase);
                root.add("phases", phases);
            }
        }
        return new ChronicleEngineEditorDocument(path, kind, root, true);
    }

    String path() {
        return path;
    }

    String kind() {
        return kind;
    }

    JsonObject root() {
        return root;
    }

    boolean dirty() {
        return dirty;
    }

    void markDirty() {
        dirty = true;
    }

    void markSaved() {
        dirty = false;
    }

    String serialize() {
        return GSON.toJson(root);
    }

    String identity() {
        return switch (kind) {
            case "shop" -> string(root, "shopId", "");
            case "npc" -> string(root, "entityType", "");
            case "wallet" -> string(root, "currencyId", "");
            default -> string(root, "id", "");
        };
    }

    void setIdentity(String value) {
        switch (kind) {
            case "shop" -> root.addProperty("shopId", value);
            case "npc" -> root.addProperty("entityType", value);
            case "wallet" -> root.addProperty("currencyId", value);
            default -> root.addProperty("id", value);
        }
        dirty = true;
    }

    static void addChapter(JsonObject group, String title) {
        JsonObject chapter = new JsonObject();
        chapter.addProperty("id", uniqueChildId(group, "chapters", "id", "chapter"));
        putText(chapter, "displayName", title);
        chapter.add("quests", new JsonArray());
        array(group, "chapters").add(chapter);
    }

    void toggleQuest(JsonObject selected, String id) {
        JsonElement ref = new com.google.gson.JsonPrimitive(id);
        boolean remove = array(selected, "quests").contains(ref);
        for (JsonObject chapter : objects(root, "chapters")) array(chapter, "quests").remove(ref);
        if (!remove) array(selected, "quests").add(ref);
        markDirty();
    }

    void move(JsonArray values, int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= values.size() || to >= values.size()) return;
        JsonElement moved = values.get(from);
        values.set(from, values.get(to));
        values.set(to, moved);
        markDirty();
    }

    List<JsonObject> nodes() {
        if ("quest".equals(kind)) {
            return objects(root, "phases");
        }
        if ("dialogue".equals(kind)) {
            return objects(root, "nodes");
        }
        if ("npc".equals(kind)) {
            return objects(root, "bindings");
        }
        if ("shop".equals(kind)) {
            return objectValues(root, "entries");
        }
        return List.of();
    }

    String nodeId(JsonObject node) {
        return string(node, nodeIdKey(), "");
    }

    String nodeTitle(JsonObject node) {
        if ("dialogue".equals(kind)) {
            String text = text(node, "text");
            return text.isBlank() ? nodeId(node) : firstLine(text);
        }
        if ("npc".equals(kind)) {
            String dialogue = string(node, "dialogueId", "");
            return dialogue.isBlank() ? nodeId(node) : dialogue;
        }
        return text(node, "displayName").isBlank() ? nodeId(node) : firstLine(text(node, "displayName"));
    }

    String nodeSummary(JsonObject node) {
        if ("quest".equals(kind)) {
            return Component.translatable("screen.chronicle_engine.editor.goal_count", objects(node, "objectives").size()).getString();
        }
        if ("dialogue".equals(kind)) {
            return Component.translatable("screen.chronicle_engine.editor.choice_count", objects(node, "choices").size()).getString();
        }
        if ("shop".equals(kind)) {
            return string(node, "category", "general");
        }
        if ("npc".equals(kind)) {
            return nodeId(node);
        }
        return "";
    }

    List<String> outgoing(JsonObject node) {
        Set<String> ids = new LinkedHashSet<>();
        if ("quest".equals(kind)) {
            for (JsonObject transition : objects(node, "transitions")) {
                String id = string(transition, "targetPhaseId", "");
                if (!id.isBlank()) {
                    ids.add(id);
                }
            }
        } else if ("dialogue".equals(kind)) {
            for (JsonObject choice : objects(node, "choices")) {
                String id = string(choice, "nextNodeId", "");
                if (!id.isBlank()) {
                    ids.add(id);
                }
            }
        }
        return List.copyOf(ids);
    }

    JsonObject node(String id) {
        for (JsonObject node : nodes()) {
            if (nodeId(node).equals(id)) {
                return node;
            }
        }
        return null;
    }

    String startNodeId() {
        return switch (kind) {
            case "quest" -> string(root, "initialPhaseId", "");
            case "dialogue" -> string(root, "startNodeId", "");
            default -> nodes().isEmpty() ? "" : nodeId(nodes().get(0));
        };
    }

    String addNode(String fromId) {
        String base = switch (kind) {
            case "dialogue" -> "node";
            case "npc" -> "binding";
            case "shop" -> "item";
            default -> "phase";
        };
        String id = uniqueNodeId(base);
        JsonObject node = new JsonObject();
        node.addProperty(nodeIdKey(), id);
        switch (kind) {
            case "quest" -> {
                putText(node, "displayName", "New Step");
                putText(node, "description", "Describe this step.");
                node.add("objectives", new JsonArray());
                node.add("transitions", new JsonArray());
                node.add("phaseRewards", new JsonArray());
                array(root, "phases").add(node);
            }
            case "dialogue" -> {
                putText(node, "text", "Write this line of dialogue.");
                node.add("choices", new JsonArray());
                array(root, "nodes").add(node);
            }
            case "npc" -> {
                node.addProperty("dialogueId", "chronicle:new_dialogue");
                JsonObject condition = new JsonObject();
                condition.addProperty("condition", "chronicle_engine:always");
                node.add("condition", condition);
                node.addProperty("priority", 0);
                array(root, "bindings").add(node);
            }
            case "shop" -> {
                putText(node, "displayName", "New Item");
                node.addProperty("category", firstCategory());
                node.addProperty("sortOrder", nodes().size());
                node.add("costs", defaultItemList("minecraft:emerald", 1));
                node.add("rewards", defaultItemList("minecraft:bread", 1));
                object(root, "entries").add(id, node);
            }
            default -> {
                return "";
            }
        }
        if (!fromId.isBlank() && ("quest".equals(kind) || "dialogue".equals(kind))) {
            link(fromId, id);
        }
        dirty = true;
        return id;
    }

    void link(String fromId, String targetId) {
        JsonObject from = node(fromId);
        if (from == null || targetId.isBlank()) {
            return;
        }
        if ("quest".equals(kind)) {
            JsonObject transition = new JsonObject();
            transition.addProperty("targetPhaseId", targetId);
            transition.add("condition", new JsonObject());
            array(from, "transitions").add(transition);
        } else if ("dialogue".equals(kind)) {
            JsonObject choice = new JsonObject();
            choice.addProperty("choiceId", uniqueChildId(from, "choices", "choiceId", "choice"));
            putText(choice, "text", "Continue");
            choice.addProperty("nextNodeId", targetId);
            choice.add("conditions", new JsonArray());
            choice.add("actions", new JsonArray());
            array(from, "choices").add(choice);
        }
        dirty = true;
    }

    void deleteNode(String id) {
        if (nodes().size() <= 1 && !"shop".equals(kind)) {
            return;
        }
        if ("shop".equals(kind)) {
            JsonObject entries = object(root, "entries");
            String keyToRemove = null;
            for (String key : entries.keySet()) {
                if (entries.get(key).isJsonObject() && nodeId(entries.getAsJsonObject(key)).equals(id)) {
                    keyToRemove = key;
                    break;
                }
            }
            if (keyToRemove != null) {
                entries.remove(keyToRemove);
            }
        } else {
            JsonArray values = array(root, switch (kind) {
                case "quest" -> "phases";
                case "dialogue" -> "nodes";
                default -> "bindings";
            });
            for (int i = values.size() - 1; i >= 0; i--) {
                if (values.get(i).isJsonObject() && nodeId(values.get(i).getAsJsonObject()).equals(id)) {
                    values.remove(i);
                }
            }
        }
        for (JsonObject value : nodes()) {
            if ("quest".equals(kind)) {
                removeTargets(array(value, "transitions"), "targetPhaseId", id);
            } else if ("dialogue".equals(kind)) {
                for (JsonObject choice : objects(value, "choices")) {
                    if (string(choice, "nextNodeId", "").equals(id)) {
                        choice.addProperty("nextNodeId", "");
                    }
                }
            }
        }
        String start = startNodeId();
        if (("quest".equals(kind) || "dialogue".equals(kind)) && start.equals(id) && !nodes().isEmpty()) {
            root.addProperty("quest".equals(kind) ? "initialPhaseId" : "startNodeId", nodeId(nodes().get(0)));
        }
        dirty = true;
    }

    String uniqueNodeId(String base) {
        Set<String> used = new LinkedHashSet<>();
        for (JsonObject node : nodes()) {
            used.add(nodeId(node));
        }
        int index = 1;
        String candidate = base;
        while (used.contains(candidate)) {
            candidate = base + "_" + index++;
        }
        return candidate;
    }

    private String nodeIdKey() {
        return switch (kind) {
            case "quest" -> "phaseId";
            case "dialogue" -> "nodeId";
            case "npc" -> "bindingId";
            case "shop" -> "entryId";
            default -> "id";
        };
    }

    private String firstCategory() {
        List<JsonObject> categories = objects(root, "categories");
        return categories.isEmpty() ? "general" : string(categories.get(0), "categoryId", "general");
    }

    private static JsonArray defaultItemList(String itemId, int count) {
        JsonObject item = new JsonObject();
        item.addProperty("type", "item");
        item.addProperty("itemId", itemId);
        item.addProperty("count", count);
        JsonArray values = new JsonArray();
        values.add(item);
        return values;
    }

    private static void removeTargets(JsonArray values, String key, String target) {
        for (int i = values.size() - 1; i >= 0; i--) {
            if (values.get(i).isJsonObject() && string(values.get(i).getAsJsonObject(), key, "").equals(target)) {
                values.remove(i);
            }
        }
    }

    private static String uniqueChildId(JsonObject owner, String arrayKey, String idKey, String base) {
        Set<String> used = new LinkedHashSet<>();
        for (JsonObject child : objects(owner, arrayKey)) {
            used.add(string(child, idKey, ""));
        }
        int index = 1;
        String candidate = base;
        while (used.contains(candidate)) {
            candidate = base + "_" + index++;
        }
        return candidate;
    }

    static String text(JsonObject owner, String key) {
        JsonElement value = owner.get(key);
        if (value == null || value.isJsonNull()) {
            return "";
        }
        if (value.isJsonPrimitive()) {
            return value.getAsString();
        }
        if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            if (object.has("value")) {
                return object.get("value").getAsString();
            }
            if (object.has("key")) {
                return object.get("key").getAsString();
            }
        }
        return "";
    }

    static void putText(JsonObject owner, String key, String value) {
        JsonObject text = new JsonObject();
        text.addProperty("mode", MarkdownText.looksLikeMarkdown(value) ? "markdown" : "literal");
        text.addProperty("value", value == null ? "" : value);
        owner.add(key, text);
    }

    static String string(JsonObject owner, String key, String fallback) {
        JsonElement value = owner.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    static int integer(JsonObject owner, String key, int fallback) {
        try {
            return owner.has(key) ? owner.get(key).getAsInt() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    static boolean bool(JsonObject owner, String key, boolean fallback) {
        try {
            return owner.has(key) ? owner.get(key).getAsBoolean() : fallback;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    static JsonArray array(JsonObject owner, String key) {
        if (!owner.has(key) || !owner.get(key).isJsonArray()) {
            owner.add(key, new JsonArray());
        }
        return owner.getAsJsonArray(key);
    }

    static JsonObject object(JsonObject owner, String key) {
        if (!owner.has(key) || !owner.get(key).isJsonObject()) {
            owner.add(key, new JsonObject());
        }
        return owner.getAsJsonObject(key);
    }

    static List<JsonObject> objects(JsonObject owner, String key) {
        List<JsonObject> result = new ArrayList<>();
        JsonElement values = owner.get(key);
        if (values == null) {
            return result;
        }
        if (values.isJsonArray()) {
            for (JsonElement value : values.getAsJsonArray()) {
                if (value.isJsonObject()) {
                    result.add(value.getAsJsonObject());
                }
            }
        } else if (values.isJsonObject()) {
            for (JsonElement value : values.getAsJsonObject().asMap().values()) {
                if (value.isJsonObject()) {
                    result.add(value.getAsJsonObject());
                }
            }
        }
        return result;
    }

    private static List<JsonObject> objectValues(JsonObject owner, String key) {
        return objects(owner, key);
    }

    private static String kindFromPath(String path) {
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith("dialogues/")) {
            return "dialogue";
        }
        if (normalized.startsWith("groups/")) return "group";
        if (normalized.startsWith("quests/")) {
            return "quest";
        }
        if (normalized.startsWith("npc/")) {
            return "npc";
        }
        if (normalized.startsWith("wallet/")) {
            return "wallet";
        }
        return "shop";
    }

    private static String firstLine(String text) {
        String stripped = text.replace('\n', ' ').trim();
        return stripped.length() <= 40 ? stripped : stripped.substring(0, 37) + "...";
    }
}
