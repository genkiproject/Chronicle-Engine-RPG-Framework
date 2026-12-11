package com.chronicle.engine.client;

import com.chronicle.engine.data.QuestGroupSpec;
import com.chronicle.engine.data.QuestSpec;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class QuestGroupChecks {
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    public static int runChecks() {
        var doc = ChronicleEngineEditorDocument.create("group", 1);
        var root = doc.root();
        root.addProperty("color", "#FFCC00");
        root.addProperty("custom", "untouched");
        ChronicleEngineEditorDocument.addChapter(root, "Another chapter");
        var chapters = root.getAsJsonArray("chapters");
        var first = chapters.get(0).getAsJsonObject();
        var second = chapters.get(1).getAsJsonObject();
        doc.toggleQuest(first, "q1");
        doc.toggleQuest(second, "q1");
        check(first.getAsJsonArray("quests").isEmpty(), "Moving quests removes the old reference");
        doc.toggleQuest(second, "q2");
        doc.move(second.getAsJsonArray("quests"), 0, 1);
        doc.move(chapters, 1, 0);
        doc.toggleQuest(first, "missing");
        var roundTrip = ChronicleEngineEditorDocument.parse(doc.path(), doc.serialize());
        check(roundTrip.kind().equals("group") && roundTrip.root().get("custom").getAsString().equals("untouched"), "Unknown fields survive");
        var group = QuestGroupSpec.parse(roundTrip.root());
        check(group.color() == 0xffcc00 && group.chapters().get(0).quests().equals(List.of("q2", "q1")), "Color and order");
        var quests = Map.of("q1", quest("q1"), "q2", quest("q2"), "legacy", quest("legacy"));
        var warnings = new ArrayList<String>();
        var duplicate = new QuestGroupSpec("other", group.displayName(), 0, 5, group.chapters());
        var paths = QuestGroupSpec.index(List.of(duplicate, group), quests, warnings::add);
        check(warnings.size() == 4 && paths.size() == 3, "Cross-group conflicts and missing references");
        check(paths.get("q2").order() < paths.get("q1").order() && paths.get("q1").color() == group.color(), "Explicit group order wins");
        check(paths.get("legacy").group().equals("auto/main"), "Legacy main quest remains visible");
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            paths.get("q2").write(buf);
            check(QuestGroupSpec.Placement.read(buf).equals(paths.get("q2")) && !buf.isReadable(), "Placement wire format");
        } finally {
            buf.release();
        }
        doc.toggleQuest(first, "missing");
        check(first.getAsJsonArray("quests").isEmpty(), "Detach stale reference");
        first.getAsJsonArray("quests").add("q1");
        reject(doc);
        first.getAsJsonArray("quests").remove(0);
        root.addProperty("color", "#GOLD");
        reject(doc);
        var shop = ChronicleEngineEditorDocument.create("shop", 1);
        String entry = shop.addNode("");
        check(shop.node(entry) != null, "First shop listing can be created");
        shop.deleteNode(entry);
        check(shop.nodes().isEmpty(), "Removing the final shop listing keeps an editable empty shop");
        return checks;
    }

    private static QuestSpec quest(String id) {
        return QuestSpec.parse(JsonParser.parseString("{\"category\":\"main\",\"id\":\"" + id + "\"}").getAsJsonObject());
    }

    private static void reject(ChronicleEngineEditorDocument doc) {
        try {
            QuestGroupSpec.parse(doc.root());
            throw new AssertionError("Invalid group accepted");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }
}
