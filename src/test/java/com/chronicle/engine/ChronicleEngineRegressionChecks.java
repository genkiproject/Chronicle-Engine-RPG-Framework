package com.chronicle.engine;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.chronicle.engine.data.QuestSpec;
import com.chronicle.engine.data.DialogueSpec;
import com.chronicle.engine.data.TextValue;
import com.chronicle.engine.client.ChronicleEngineJournalSnapshotScope;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Headless logic checks only: no Minecraft client, server, world, or save is created. */
public final class ChronicleEngineRegressionChecks {
    private static int checks;

    public static void main(String[] args) {
        checks += com.chronicle.engine.client.QuestGroupChecks.runChecks();
        sessionChecks();
        speakerChecks();
        persistedConditionChecks();
        offerChecks();
        presentationChecks();
        journalDeliveryChecks();
        checks += ChronicleEngineQuestStateMergeChecks.runChecks();
        checks += ChronicleEngineRewardQueueChecks.runChecks();
        checks += com.chronicle.engine.client.ChronicleEngineShopCategoryScrollChecks.runChecks();
        checks += com.chronicle.engine.client.ChronicleEngineDialogueLayoutChecks.runChecks();
        System.out.println("CERF regression checks passed: " + checks);
    }

    private static void speakerChecks() {
        TextValue npc = new TextValue("literal", "警卫");
        var player = DialogueSpec.Node.parse(condition("{\"nodeId\":\"answer\",\"speaker\":\"我\",\"text\":\"我需要帮助。\"}"));
        check(player.speakerOr(npc).plain().equals("我"), "node speaker overrides the NPC header");
        check(player.text().plain().equals("我需要帮助。"), "body is not rewritten by the engine");
        var legacy = DialogueSpec.Node.parse(condition("{\"nodeId\":\"legacy\",\"text\":\"你好。\"}"));
        check(legacy.speakerOr(npc).equals(npc), "old packs retain their NPC name");
        var oldConstructor = new DialogueSpec.Node("dynamic", TextValue.EMPTY, List.of(), List.of());
        check(oldConstructor.speakerOr(npc).equals(npc), "old Java constructor remains compatible");
        ChronicleEngineDialogueSessions<String> sessions = new ChronicleEngineDialogueSessions<>();
        UUID id = UUID.randomUUID();
        sessions.open(id, "story:guard", "answer", "警卫", Set.of("continue"));
        check(sessions.current(id).npcName().equals("警卫"), "session holds NPC context, not the current player's speaker name");
    }

    private static void sessionChecks() {
        ChronicleEngineDialogueSessions<String> sessions = new ChronicleEngineDialogueSessions<>();
        UUID player = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        var first = sessions.open(player, "dynamic:boss", "root", "Boss", Set.of("fight"));
        check(!sessions.consume(player, "dynamic:boss", "root", "fight", first.sessionId() + 1), "wrong nonce");
        check(!sessions.consume(player, "other:dialogue", "root", "fight", first.sessionId()), "wrong dialogue");
        check(!sessions.consume(player, "dynamic:boss", "later", "fight", first.sessionId()), "wrong node");
        check(!sessions.consume(player, "dynamic:boss", "root", "invented", first.sessionId()), "choice was not offered");
        check(sessions.current(player) != null, "invalid packets do not consume the valid session");
        check(sessions.consume(player, "dynamic:boss", "root", "fight", first.sessionId()), "valid one-time choice");
        check(!sessions.consume(player, "dynamic:boss", "root", "fight", first.sessionId()), "replayed choice");
        var reopened = sessions.open(player, "dynamic:boss", "root", "Boss", Set.of("fight"));
        check(reopened.sessionId() > first.sessionId(), "same-node reopening gets a fresh nonce");
        check(!sessions.end(player, first.sessionId()), "old close does not close the replacement scene");
        check(!sessions.consume(player, "dynamic:boss", "root", "fight", first.sessionId()), "stale same-node packet");
        var secondPlayer = sessions.open(other, "dynamic:echo", "root", "Echo", Set.of("play"));
        check(!sessions.consume(player, "dynamic:echo", "root", "play", secondPlayer.sessionId()), "player isolation");
        check(sessions.end(player, reopened.sessionId()), "current close");
        check(sessions.current(other) != null, "one player closing does not affect another");
        var cursor = new ChronicleEngineQuestCursor("example:first", 7, 0);
        var context = new java.util.LinkedHashMap<String, ChronicleEngineQuestCursor>();
        context.put("example:story", cursor);
        var scoped = sessions.open(player, "example:dialogue", "root", "NPC", Set.of("continue"), context);
        context.clear();
        check(scoped.questContext().get("example:story").equals(cursor), "dialogue captures immutable quest visits");
        check(!cursor.equals(new ChronicleEngineQuestCursor("example:first", 8, 0)), "same phase revisits have different cursors");
    }

    private static void persistedConditionChecks() {
        CompoundTag persisted = new CompoundTag();
        JsonObject rin = condition("{\"condition\":\"chronicle_engine:player_persisted\",\"key\":\"taoa19.character\",\"value\":\"rin\"}");
        check(!ChronicleEngineConditions.playerPersistedMatches(persisted, rin), "unselected character is ineligible");
        persisted.putString("taoa19.character", "rin");
        CompoundTag before = persisted.copy();
        check(ChronicleEngineConditions.playerPersistedMatches(persisted, rin), "literal dotted key");
        JsonObject sakura = condition("{\"condition\":\"chronicle_engine:player_persisted\",\"key\":\"taoa19.character\",\"value\":\"sakura\"}");
        check(!ChronicleEngineConditions.playerPersistedMatches(persisted, sakura), "different character does not match");
        JsonObject both = condition("{\"condition\":\"chronicle_engine:or\",\"conditions\":[" + rin + "," + sakura + "]}");
        check(ChronicleEngineConditions.matchesPlayerPersistedConditions(persisted, List.of(both)), "shared rin/sakura team gate");
        persisted.putString("taoa19.character", "kei");
        check(!ChronicleEngineConditions.matchesPlayerPersistedConditions(persisted, List.of(both)), "kei cannot receive shared snapshots");
        persisted.putString("taoa19.character", "rin");
        JsonObject once = condition("{\"condition\":\"chronicle_engine:and\",\"conditions\":[" + rin + ",{\"condition\":\"chronicle_engine:quest_not_started\",\"questId\":\"story:main\"}]}");
        check(ChronicleEngineConditions.matchesPlayerPersistedConditions(persisted, List.of(once)), "one-time unlocks do not break ongoing team eligibility");
        JsonObject notSakura = condition("{\"condition\":\"chronicle_engine:not\",\"inner\":" + sakura + "}");
        check(ChronicleEngineConditions.matchesPlayerPersistedConditions(persisted, List.of(notSakura)), "nested not selector");
        check(persisted.equals(before), "character condition reads do not mutate NBT");
        persisted.putBoolean("ready", true);
        check(ChronicleEngineConditions.playerPersistedMatches(persisted, condition("{\"key\":\"ready\",\"value\":true}")), "boolean primitive");
        check(!ChronicleEngineConditions.playerPersistedMatches(persisted, condition("{\"key\":\"missing\",\"value\":false}")), "missing boolean is not an explicit false");
        persisted.putInt("level", 3);
        check(ChronicleEngineConditions.playerPersistedMatches(persisted, condition("{\"key\":\"level\",\"value\":3}")), "numeric primitive");
        check(!ChronicleEngineConditions.playerPersistedMatches(persisted, condition("{\"key\":\"level\",\"value\":\"3\"}")), "NBT primitive types stay distinct");
    }

    private static JsonObject condition(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static void offerChecks() {
        QuestSpec.Phase phase = QuestSpec.Phase.parse(condition("{\"phaseId\":\"story:materials\",\"objectives\":["
                + "{\"type\":\"OFFER\",\"targetId\":\"test:ore\",\"requiredCount\":2},"
                + "{\"type\":\"OFFER\",\"targetId\":\"test:ore\",\"requiredCount\":3},"
                + "{\"type\":\"OFFER\",\"targetId\":\"test:letter\",\"requiredCount\":1},"
                + "{\"type\":\"INTERACT\",\"targetId\":\"story:confirm\",\"requiredCount\":1}]}"));
        CompoundTag progress = new CompoundTag();
        var initial = ChronicleEngineQuestService.pendingOfferCosts(phase, progress);
        check(initial.get("test:ore") == 5 && initial.get("test:letter") == 1, "duplicate material IDs aggregate");
        check(initial.size() == 2, "INTERACT is never a material cost");
        progress.putInt("0|OFFER|test:ore", 2);
        check(ChronicleEngineQuestService.pendingOfferCosts(phase, progress).get("test:ore") == 3, "paid objectives are not charged twice");
        progress.putInt("1|OFFER|test:ore", 3); progress.putInt("2|OFFER|test:letter", 1);
        check(ChronicleEngineQuestService.pendingOfferCosts(phase, progress).isEmpty(), "journal-paid phase can confirm without another delivery");
        check(progress.getInt("3|INTERACT|story:confirm") == 0, "delivery does not fabricate conversation progress");
    }

    private static void check(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
        checks++;
    }

    private static void presentationChecks() {
        JsonObject source = condition("""
                {"id":"taoa19:main_story","displayName":"阿卡迪亚的旅程",
                 "description":"凭直觉先找警卫。","initialPhaseId":"guard","phases":[
                  {"phaseId":"guard","displayName":"初到城门","description":"向警卫打听公会。",
                   "objectives":[{"type":"INTERACT","targetId":"guard_talk","displayText":"和警卫交谈"}]},
                  {"phaseId":"guild","displayName":"公会的委托","description":"警卫已经指明方向，去公会接取委托。",
                   "objectives":[
                    {"type":"CUSTOM","targetId":"internal","hidden":true},
                    {"type":"OFFER","targetId":"test:ore","requiredCount":5,"displayText":"交付委托材料"},
                    {"type":"OFFER","targetId":"test:wood","requiredCount":4,"displayText":"交付委托材料"}]},
                  {"phaseId":"quiet","displayName":"继续旅程","description":"",
                   "objectives":[{"type":"INTERACT","targetId":"guild_talk","displayText":"回到公会报告"}]}]}
                """);
        QuestSpec quest = QuestSpec.parse(source);
        CompoundTag state = new CompoundTag();
        state.putString("status", "active");
        state.putString("phase", "guild");
        state.putBoolean("phaseRewarded", false);
        CompoundTag progress = new CompoundTag();
        progress.putInt("0|CUSTOM|internal", 1);
        progress.putInt("1|OFFER|test:ore", 2);
        progress.putInt("2|OFFER|test:wood", 3);
        state.put("progress", progress);
        CompoundTag before = state.copy();

        var journal = ChronicleEngineQuestPresentation.journal(quest, state, true);
        var tracker = ChronicleEngineQuestPresentation.tracker(quest, state);
        check(journal.questId().equals("taoa19:main_story") && journal.phaseId().equals("guild"), "presentation preserves save identity");
        check(journal.title().getString().equals("阿卡迪亚的旅程"), "quest grouping title is retained");
        check(journal.displayTitle().getString().equals("公会的委托"), "active primary title follows the current phase");
        check(journal.description().getString().isEmpty(), "embedded journals never receive the old active overview");
        check(journal.displayDescription().getString().equals("警卫已经指明方向，去公会接取委托。"), "exact current Chinese description is preserved");
        check(tracker.description().equals(journal.phaseDescription()) && tracker.phaseTitle().equals(journal.phaseTitle()), "journal and tracker use the same phase text");
        check(journal.objectives().size() == 2 && tracker.objectives().size() == 2, "hidden objective is not rendered");
        check(journal.objectives().get(0).progress() == 2 && journal.objectives().get(1).progress() == 3, "hidden objective filtering does not reindex progress keys");
        check(journal.objectives().get(0).text().equals(journal.objectives().get(1).text()), "same-label objectives remain independent");
        check(tracker.objectives().get(0).text().getString().equals("交付委托材料"), "objective labels have no encoding substitutions");
        check(journal.tracked() && journal.active() && !journal.completed(), "presentation retains active and tracked status");
        check(journal.nodes().get(0).status().equals("completed") && journal.nodes().get(1).status().equals("current"), "history and current phase track saved progress");
        check(state.equals(before), "presentation does not mutate saved progress or reward flags");

        JsonObject replacement = source.deepCopy();
        JsonObject currentPhase = replacement.getAsJsonArray("phases").get(1).getAsJsonObject();
        currentPhase.addProperty("displayName", "准备公会所需物资");
        currentPhase.addProperty("description", "带齐物资，再向公会交付。");
        currentPhase.getAsJsonArray("objectives").get(1).getAsJsonObject().addProperty("displayText", "交付五块矿石");
        var refreshed = ChronicleEngineQuestPresentation.journal(QuestSpec.parse(replacement), state, true);
        check(refreshed.displayTitle().getString().equals("准备公会所需物资"), "text-only reload replaces the current title");
        check(refreshed.phaseDescription().getString().equals("带齐物资，再向公会交付。"), "text-only reload replaces the current prose");
        check(refreshed.objectives().get(0).text().getString().equals("交付五块矿石") && refreshed.objectives().get(0).progress() == 2, "rewritten labels retain objective progress");
        check(state.equals(before), "text-only reload projection never resets quest state");

        state.putString("phase", "quiet");
        var empty = ChronicleEngineQuestPresentation.journal(quest, state, true);
        var emptyTracker = ChronicleEngineQuestPresentation.tracker(quest, state);
        check(empty.displayTitle().getString().equals("继续旅程"), "phase transitions update the primary title");
        check(empty.displayDescription().getString().isEmpty() && emptyTracker.description().getString().isEmpty(), "empty phase text has no prologue fallback");
        check(empty.objectives().size() == 1 && empty.objectives().get(0).text().getString().equals("回到公会报告"), "new phase objectives replace the guard and material objectives");

        state.putString("phase", "guild");
        progress.putInt("1|OFFER|test:ore", -2);
        progress.putInt("2|OFFER|test:wood", 99);
        var bounded = ChronicleEngineQuestPresentation.journal(quest, state, true);
        check(bounded.objectives().get(0).progress() == 0 && bounded.objectives().get(1).progress() == 4, "display progress is bounded without changing storage");
        check(progress.getInt("1|OFFER|test:ore") == -2 && progress.getInt("2|OFFER|test:wood") == 99, "bounding is read-only");

        state.putString("phase", "missing_phase");
        var missing = ChronicleEngineQuestPresentation.journal(quest, state, true);
        check(missing.phaseId().isEmpty() && missing.objectives().isEmpty() && missing.displayDescription().getString().isEmpty(), "unknown active phase cannot masquerade as the initial phase");
        check(!ChronicleEngineQuestPresentation.tracker(quest, state).visible(), "unknown phase hides its tracker instead of showing the prologue");
        check(missing.nodes().stream().noneMatch(node -> node.status().equals("current") || node.status().equals("next")), "unknown phase does not invent a current or next history node");

        CompoundTag available = new CompoundTag();
        var overview = ChronicleEngineQuestPresentation.journal(quest, available, true);
        check(overview.displayTitle().equals(quest.displayName().component()) && overview.displayDescription().getString().equals("凭直觉先找警卫。"), "available quests retain their overview");
        check(!overview.active() && !overview.tracked() && !ChronicleEngineQuestPresentation.tracker(quest, available).visible(), "available quests cannot be tracked as active");
        state.putString("status", "completed");
        var completed = ChronicleEngineQuestPresentation.journal(quest, state, true);
        check(completed.completed() && completed.nodes().stream().allMatch(node -> node.status().equals("completed")), "completed quest history stays available");
        check(!ChronicleEngineQuestPresentation.tracker(quest, state).visible(), "completed quests have no active tracker");
    }

    private static void journalDeliveryChecks() {
        ChronicleEngineJournalSnapshotScope delivery = new ChronicleEngineJournalSnapshotScope();
        check(!delivery.isSnapshot(), "normal delivery starts outside a snapshot scope");
        check(delivery.mayOpen(false), "an intentional journal open may create a screen");
        delivery.deliverSnapshot(() -> {
            check(delivery.isSnapshot(), "read-only reply is marked through the existing consumer entry point");
            check(!delivery.mayOpen(false), "a late snapshot cannot replace a dialogue or any other screen");
            check(delivery.mayOpen(true), "an existing journal may update from a snapshot");
            delivery.deliverSnapshot(() -> check(!delivery.mayOpen(false), "nested consumers cannot lose read-only intent"));
            check(delivery.isSnapshot(), "nested delivery retains the outer snapshot scope");
        });
        check(!delivery.isSnapshot() && delivery.mayOpen(false), "after a snapshot, public intentional opens retain their behavior");
        boolean thrown = false;
        try {
            delivery.deliverSnapshot(() -> { throw new IllegalStateException("consumer failure"); });
        } catch (IllegalStateException expected) {
            thrown = true;
        }
        check(thrown, "consumer exceptions are not swallowed");
        check(!delivery.isSnapshot() && delivery.mayOpen(false), "consumer failures cannot poison later intentional opens");
        // A cancelled embedded mixin returns normally without entering the body.
        delivery.deliverSnapshot(() -> check(delivery.isSnapshot(), "embedded cancellation runs inside read-only scope"));
        check(!delivery.isSnapshot(), "embedded cancellation also restores normal delivery");
        var original = new ChronicleEngineNetwork.OpenJournalPacket(List.of());
        var snapshot = new ChronicleEngineNetwork.JournalSnapshotPacket(original);
        check(snapshot.snapshot() == original, "snapshot wraps the existing journal payload without rewriting it");
        check(new ChronicleEngineNetwork.OpenJournalRequestPacket().getClass().getRecordComponents().length == 0,
                "the original no-argument journal request ABI stays intact");
        check(new ChronicleEngineNetwork.OpenJournalFromClientRequestPacket().getClass().getRecordComponents().length == 0,
                "intentional opening uses a distinct request rather than a snapshot flag mutation");
    }
}
