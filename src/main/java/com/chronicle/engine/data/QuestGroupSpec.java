package com.chronicle.engine.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.Consumer;

/** A separate journal layout. Moving a quest never changes its progression or team identity. */
public record QuestGroupSpec(String id, TextValue displayName, int color, int sortOrder, List<Chapter> chapters) {
    public record Chapter(String id, TextValue displayName, List<String> quests) {}

    public static QuestGroupSpec parse(JsonObject json) {
        String id = required(json, "id");
        String color = JsonUtil.string(json, "color", "#E3B880");
        if (!color.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Expected color #RRGGBB");
        List<Chapter> chapters = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> assigned = new HashSet<>();
        if (!json.has("chapters") || !json.get("chapters").isJsonArray())
            throw new IllegalArgumentException("Expected chapters array");
        for (JsonElement value : json.getAsJsonArray("chapters")) {
            JsonObject chapter = value.getAsJsonObject();
            String key = required(chapter, "id");
            if (!ids.add(key)) throw new IllegalArgumentException("Duplicate chapter: " + key);
            List<String> quests = new ArrayList<>();
            if (!chapter.has("quests") || !chapter.get("quests").isJsonArray())
                throw new IllegalArgumentException("Expected quests array in " + key);
            for (JsonElement ref : chapter.getAsJsonArray("quests")) {
                if (!ref.isJsonPrimitive() || !ref.getAsJsonPrimitive().isString() || ref.getAsString().isBlank())
                    throw new IllegalArgumentException("Expected quest ID in " + key);
                if (!assigned.add(ref.getAsString())) throw new IllegalArgumentException("Duplicate quest: " + ref);
                quests.add(ref.getAsString());
            }
            chapters.add(new Chapter(key, name(chapter), List.copyOf(quests)));
        }
        return new QuestGroupSpec(id, name(json), Integer.parseInt(color.substring(1), 16),
                JsonUtil.integer(json, "sortOrder", 0), List.copyOf(chapters));
    }

    private static String required(JsonObject json, String field) {
        String value = JsonUtil.string(json, field, "");
        if (value.isBlank()) throw new IllegalArgumentException("Missing " + field);
        return value;
    }

    private static TextValue name(JsonObject json) {
        TextValue value = TextValue.parse(json.get("displayName"));
        if (value.plain().isBlank()) throw new IllegalArgumentException("Missing displayName");
        return value;
    }

    public static Map<String, Placement> index(Collection<QuestGroupSpec> groups, Map<String, QuestSpec> quests,
                                                Consumer<String> warn) {
        Map<String, Placement> result = new HashMap<>();
        for (QuestGroupSpec group : groups.stream().sorted(Comparator.comparingInt(QuestGroupSpec::sortOrder)
                .thenComparing(QuestGroupSpec::id)).toList()) {
            Component title = group.displayName.component();
            for (Chapter chapter : group.chapters) {
                Component heading = chapter.displayName.component();
                for (String id : chapter.quests) {
                    if (!quests.containsKey(id)) {
                        warn.accept("Unknown quest " + id + " in group " + group.id);
                    } else if (result.putIfAbsent(id, new Placement("group/" + group.id, title, group.color,
                            chapter.id, heading, result.size())) != null) {
                        warn.accept("Quest " + id + " already assigned, skipping in " + group.id);
                    }
                }
            }
        }
        quests.values().stream().sorted(Comparator.comparingInt(QuestSpec::sortOrder).thenComparing(QuestSpec::id))
                .forEach(q -> result.computeIfAbsent(q.id(), key -> fallback(q.category())));
        return Map.copyOf(result);
    }

    public static Placement fallback(String category) {
        String key = category.toLowerCase(Locale.ROOT);
        String label = switch (key) {
            case "main", "mainline", "story" -> "main";
            case "side" -> "side";
            case "" -> "other";
            default -> "";
        };
        Component title = label.isEmpty() ? Component.literal(category)
                : Component.translatable("screen.chronicle_engine.tree." + label);
        return new Placement("auto/" + (label.isEmpty() ? "custom/" + key : label), title,
                "main".equals(label) ? 0xE3B880 : 0x94C9DF, "all",
                Component.translatable("screen.chronicle_engine.tree.all"), Integer.MAX_VALUE);
    }

    // Only the path of each visible quest goes on the wire, never hidden siblings.
    public record Placement(String group, Component title, int color, String chapter, Component heading, int order) {
        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(group).writeComponent(title).writeInt(color);
            buf.writeUtf(chapter).writeComponent(heading).writeVarInt(order);
        }

        public static Placement read(FriendlyByteBuf buf) {
            return new Placement(buf.readUtf(), buf.readComponent(), buf.readInt(), buf.readUtf(),
                    buf.readComponent(), buf.readVarInt());
        }
    }
}
