package com.chronicle.engine;

import com.chronicle.engine.data.QuestSpec;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;

/** Server-independent cursor regressions using a deliberately non-linear example quest. */
public final class ChronicleEngineQuestStateMergeChecks {
    private static int checks;

    private ChronicleEngineQuestStateMergeChecks() {}

    public static void main(String[] args) {
        System.out.println("CERF quest state merge checks passed: " + runChecks());
    }

    public static int runChecks() {
        checks = 0;
        QuestSpec quest = QuestSpec.parse(JsonParser.parseString("""
                {"id":"example:branching","repeatable":true,"teamSync":true,"initialPhaseId":"begin",
                 "phases":[
                   {"phaseId":"finish","transitions":[]},
                   {"phaseId":"left","transitions":[{"targetPhaseId":"finish"}]},
                   {"phaseId":"right","transitions":[{"targetPhaseId":"finish"}]},
                   {"phaseId":"begin","transitions":[{"targetPhaseId":"left"},{"targetPhaseId":"right"}]},
                   {"phaseId":"cycle1","transitions":[{"targetPhaseId":"cycle2"}]},
                   {"phaseId":"cycle2","transitions":[{"targetPhaseId":"cycle1"}]}]}
                """).getAsJsonObject());

        CompoundTag begin = active("begin", 0), left = active("left", 0), right = active("right", 0);
        CompoundTag finish = active("finish", 0);
        check(ChronicleEngineQuestStateMerge.compare(quest, begin, finish) < 0, "legacy successor precedes its declaration");
        check(ChronicleEngineQuestStateMerge.compare(quest, finish, begin) > 0, "legacy predecessor cannot roll back a successor");
        check(ChronicleEngineQuestStateMerge.merge(quest, begin, finish).getString("phase").equals("finish"), "declaration order is ignored");
        check(ChronicleEngineQuestStateMerge.compare(quest, left, right) == 0, "sibling branches are incomparable");
        check(ChronicleEngineQuestStateMerge.merge(quest, left, right).getString("phase").equals("left"), "established left branch wins a sibling tie");
        check(ChronicleEngineQuestStateMerge.merge(quest, right, left).getString("phase").equals("right"), "first publisher can establish the right branch");
        check(ChronicleEngineQuestStateMerge.compare(quest, active("cycle1", 0), active("cycle2", 0)) == 0, "legacy cycle is not guessed forward");
        check(ChronicleEngineQuestStateMerge.merge(quest, active("cycle1", 0), active("cycle2", 0)).getString("phase").equals("cycle1"), "legacy cycle preserves shared cursor");
        check(ChronicleEngineQuestStateMerge.compare(quest, active("removed", 0), finish) == 0, "removed phases do not acquire an invented index");

        CompoundTag newBegin = sequence(begin, 1), newFinish = sequence(finish, 2);
        check(ChronicleEngineQuestStateMerge.compare(quest, newBegin, finish) < 0, "a newly migrated sequence does not beat a later legacy phase");
        check(ChronicleEngineQuestStateMerge.compare(quest, finish, newBegin) > 0, "mixed legacy comparison is symmetric");
        check(ChronicleEngineQuestStateMerge.compare(quest, newBegin, newFinish) < 0, "two sequences compare monotonically");
        check(ChronicleEngineQuestStateMerge.compare(quest, sequence(begin, 3), newFinish) > 0, "sequence represents a deliberate return to a prior phase");
        check(ChronicleEngineQuestStateMerge.merge(quest, left, sequence(left, 7)).getLong("phaseSequence") == 7, "equal legacy cursor adopts its migrated sequence");
        check(ChronicleEngineQuestStateMerge.merge(quest, sequence(left, 7), left).getLong("phaseSequence") == 7, "legacy teammate cannot erase sequence");
        check(ChronicleEngineQuestStateMerge.compare(quest, sequence(active("cycle1", 0), 4), sequence(active("cycle2", 0), 5)) < 0, "sequence orders an explicit cycle transition");

        CompoundTag completedOnce = completed(1), nextRun = active("begin", 1);
        check(ChronicleEngineQuestStateMerge.compare(quest, completedOnce, finish) > 0, "first completion beats the first active run");
        check(ChronicleEngineQuestStateMerge.compare(quest, nextRun, completedOnce) > 0, "repeat accept beats the preceding completion");
        check(ChronicleEngineQuestStateMerge.compare(quest, completed(2), nextRun) > 0, "second completion beats the second active run");
        check(ChronicleEngineQuestStateMerge.merge(quest, completedOnce, nextRun).getString("status").equals("active"), "repeat accept is not permanently overwritten by completed status");
        check(ChronicleEngineQuestStateMerge.merge(quest, nextRun, completedOnce).getInt("completedCount") == 1, "old completion cannot replace next run cursor");

        CompoundTag first = sequence(active("left", 0), 8), second = first.copy();
        first.putBoolean("phaseRewarded", false);
        second.putBoolean("phaseRewarded", true);
        first.getCompound("progress").putInt("one", 2);
        second.getCompound("progress").putInt("one", 1);
        second.getCompound("progress").putInt("two", 3);
        CompoundTag firstBefore = first.copy(), secondBefore = second.copy();
        CompoundTag merged = ChronicleEngineQuestStateMerge.merge(quest, first, second);
        check(merged.getCompound("progress").getInt("one") == 2, "same cursor progress takes the maximum");
        check(merged.getCompound("progress").getInt("two") == 3, "same cursor merges independent objectives");
        check(!merged.contains("phaseRewarded"), "shared snapshot contains no personal reward receipt");
        check(first.equals(firstBefore) && second.equals(secondBefore), "merging does not mutate either player state");
        CompoundTag laterRun = sequence(active("left", 0), 9);
        check(!ChronicleEngineQuestStateMerge.merge(quest, first, laterRun).getCompound("progress").contains("one"), "re-entered same phase cannot inherit the old objective counters");

        CompoundTag unpaid = ChronicleEngineQuestStateMerge.forRecipient(first, merged);
        CompoundTag paid = ChronicleEngineQuestStateMerge.forRecipient(second, merged);
        check(!unpaid.getBoolean("phaseRewarded"), "unpaid teammate does not inherit another player's receipt");
        check(paid.getBoolean("phaseRewarded"), "same cursor preserves a local paid receipt");
        check(!ChronicleEngineQuestStateMerge.forRecipient(second, sequence(finish, 9)).getBoolean("phaseRewarded"), "new phase resets the local receipt");
        check(!ChronicleEngineQuestStateMerge.forRecipient(second, laterRun).getBoolean("phaseRewarded"), "same phase with a newer sequence resets receipt");
        check(!ChronicleEngineQuestStateMerge.forRecipient(second, active("left", 1)).getBoolean("phaseRewarded"), "new repeat run resets receipt");
        check(ChronicleEngineQuestStateMerge.forRecipient(second, completedOnce).getBoolean("phaseRewarded"), "completed snapshot is settled for the recipient");
        check(!ChronicleEngineQuestStateMerge.forRecipient(null, merged).getBoolean("phaseRewarded"), "new teammate starts without a receipt");
        check(!merged.contains("phaseRewarded"), "recipient projection never modifies the shared snapshot");
        check(!ChronicleEngineQuestStateMerge.meaningful(null), "missing state is not meaningful");
        check(!ChronicleEngineQuestStateMerge.meaningful(new CompoundTag()), "empty reset tombstone is not an active snapshot");
        check(ChronicleEngineQuestStateMerge.meaningful(completedOnce), "completed snapshot remains meaningful");
        return checks;
    }

    private static CompoundTag active(String phase, int completed) {
        CompoundTag state = new CompoundTag();
        state.putString("status", "active");
        state.putString("phase", phase);
        state.putInt("completedCount", completed);
        state.put("progress", new CompoundTag());
        return state;
    }

    private static CompoundTag completed(int count) {
        CompoundTag state = active("", count);
        state.putString("status", "completed");
        return state;
    }

    private static CompoundTag sequence(CompoundTag state, long sequence) {
        CompoundTag result = state.copy();
        result.putLong("phaseSequence", sequence);
        return result;
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }
}
