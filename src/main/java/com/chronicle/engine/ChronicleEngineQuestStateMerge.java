package com.chronicle.engine;

import com.chronicle.engine.data.QuestSpec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Pure comparison of stable quest cursors; declaration order is not progression. */
final class ChronicleEngineQuestStateMerge {
    private ChronicleEngineQuestStateMerge() {}

    static boolean meaningful(CompoundTag state) {
        return state != null && ("active".equals(state.getString("status"))
                || "completed".equals(state.getString("status")));
    }

    /** The left state is the established branch when two cursors are incomparable. */
    static CompoundTag merge(QuestSpec quest, CompoundTag left, CompoundTag right) {
        if (!meaningful(left)) return sharedState(right);
        if (!meaningful(right)) return sharedState(left);
        int comparison = compare(quest, left, right);
        if (comparison < 0) return sharedState(right);
        if (comparison > 0) return sharedState(left);

        CompoundTag merged = sharedState(left);
        if (sameCursor(left, right) && "active".equals(left.getString("status"))) {
            CompoundTag progress = merged.getCompound("progress");
            CompoundTag otherProgress = right.getCompound("progress");
            for (String key : otherProgress.getAllKeys()) {
                progress.putInt(key, Math.max(progress.getInt(key), otherProgress.getInt(key)));
            }
            merged.put("progress", progress);
            // Adopt a migrated sequence without making it outrank a later legacy phase.
            if (!hasSequence(merged) && hasSequence(right)) {
                merged.putLong("phaseSequence", right.getLong("phaseSequence"));
            }
        }
        return merged;
    }

    /** Positive means left is ahead; zero also covers separate or cyclic branches. */
    static int compare(QuestSpec quest, CompoundTag left, CompoundTag right) {
        if (hasSequence(left) && hasSequence(right)) {
            int sequence = Long.compare(left.getLong("phaseSequence"), right.getLong("phaseSequence"));
            if (sequence != 0) return sequence;
        }

        // A repeatable quest's active count n is the run after completed count n.
        // The end of run n+1 must still outrank its active count n.
        int run = Long.compare(runPosition(left), runPosition(right));
        if (run != 0) return run;
        boolean leftActive = "active".equals(left.getString("status"));
        boolean rightActive = "active".equals(right.getString("status"));
        if (leftActive != rightActive) return leftActive ? -1 : 1;
        if (!leftActive) return 0;

        String leftPhase = left.getString("phase"), rightPhase = right.getString("phase");
        if (leftPhase.equals(rightPhase)) return 0;
        boolean rightAfterLeft = reachable(quest, leftPhase, rightPhase);
        boolean leftAfterRight = reachable(quest, rightPhase, leftPhase);
        if (rightAfterLeft != leftAfterRight) return rightAfterLeft ? -1 : 1;
        return 0;
    }

    /** Reward receipts belong to a player and are never copied from a teammate. */
    static CompoundTag forRecipient(CompoundTag local, CompoundTag shared) {
        CompoundTag state = shared.copy();
        boolean completed = "completed".equals(state.getString("status"));
        state.putBoolean("phaseRewarded", completed
                || (local != null && sameCursor(local, state) && local.getBoolean("phaseRewarded")));
        return state;
    }

    static boolean sameCursor(CompoundTag left, CompoundTag right) {
        return left.getString("status").equals(right.getString("status"))
                && left.getString("phase").equals(right.getString("phase"))
                && left.getInt("completedCount") == right.getInt("completedCount")
                && (!hasSequence(left) || !hasSequence(right)
                || left.getLong("phaseSequence") == right.getLong("phaseSequence"));
    }

    private static CompoundTag sharedState(CompoundTag state) {
        CompoundTag result = state == null ? new CompoundTag() : state.copy();
        result.remove("phaseRewarded");
        return result;
    }

    private static boolean hasSequence(CompoundTag state) {
        return state.contains("phaseSequence", Tag.TAG_ANY_NUMERIC);
    }

    private static long runPosition(CompoundTag state) {
        long completed = Math.max(0, state.getInt("completedCount"));
        return completed * 2L + ("active".equals(state.getString("status")) ? 1L : 0L);
    }

    private static boolean reachable(QuestSpec quest, String from, String target) {
        if (!quest.phases().containsKey(from) || !quest.phases().containsKey(target)) return false;
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> pending = new ArrayDeque<>();
        pending.add(from);
        while (!pending.isEmpty()) {
            String id = pending.removeFirst();
            if (!seen.add(id)) continue;
            QuestSpec.Phase phase = quest.phases().get(id);
            if (phase == null) continue;
            for (QuestSpec.Transition transition : phase.transitions()) {
                String next = transition.targetPhaseId();
                if (target.equals(next)) return true;
                if (!seen.contains(next)) pending.addLast(next);
            }
        }
        return false;
    }
}
