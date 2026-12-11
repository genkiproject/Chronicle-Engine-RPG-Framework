package com.chronicle.engine;

import com.chronicle.engine.data.QuestSpec;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Read-only projection of saved progress onto the currently loaded quest text. */
final class ChronicleEngineQuestPresentation {
    private ChronicleEngineQuestPresentation() {}

    static ChronicleEngineQuestService.JournalQuest journal(QuestSpec quest, CompoundTag state, boolean tracked) {
        boolean active = "active".equals(state.getString("status"));
        boolean completed = "completed".equals(state.getString("status"));
        String phaseId = state.getString("phase");
        QuestSpec.Phase phase = active ? quest.phases().get(phaseId) : null;
        CompoundTag progress = state.getCompound("progress");
        // Existing embedded journals render overview + phaseDescription. Sending
        // the prologue overview for an active phase makes it look like old work.
        // Keep the packet/record ABI and supply exactly one current description.
        return new ChronicleEngineQuestService.JournalQuest(quest.id(), quest.displayName().component(),
                active ? Component.empty() : quest.description().component(), active, completed, active && tracked,
                phase == null ? "" : phase.phaseId(), phase == null ? Component.empty() : phase.displayName().component(),
                phase == null ? Component.empty() : phase.description().component(),
                phase == null ? List.of() : objectives(phase, progress, false),
                nodes(quest, active, completed, phaseId, progress));
    }

    static ChronicleEngineNetwork.TrackerQuest tracker(QuestSpec quest, CompoundTag state) {
        QuestSpec.Phase phase = "active".equals(state.getString("status")) ? quest.phases().get(state.getString("phase")) : null;
        if (phase == null) return ChronicleEngineNetwork.TrackerQuest.hidden();
        List<ChronicleEngineNetwork.TrackerLine> lines = new ArrayList<>();
        for (ChronicleEngineQuestService.JournalObjective objective : objectives(phase, state.getCompound("progress"), false))
            lines.add(new ChronicleEngineNetwork.TrackerLine(objective.text(), objective.progress(), objective.required(), objective.type()));
        // Empty phase text stays empty. The initial quest description is never a
        // fallback for a later phase, and objective labels are not prose either.
        return new ChronicleEngineNetwork.TrackerQuest(true, quest.displayName().component(), phase.displayName().component(),
                phase.description().component(), lines);
    }

    static List<ChronicleEngineQuestService.JournalObjective> objectives(QuestSpec.Phase phase, CompoundTag progress, boolean completed) {
        List<ChronicleEngineQuestService.JournalObjective> result = new ArrayList<>();
        for (int index = 0; index < phase.objectives().size(); index++) {
            QuestSpec.Objective objective = phase.objectives().get(index);
            if (objective.hidden()) continue;
            String key = index + "|" + objective.type() + "|" + objective.targetId();
            int value = completed ? objective.requiredCount() : Math.max(0, Math.min(objective.requiredCount(), progress.getInt(key)));
            // Do not deduplicate by displayText: identical labels may represent
            // distinct materials or conditions with independent persisted keys.
            result.add(new ChronicleEngineQuestService.JournalObjective(objective.displayText().component(), value,
                    objective.requiredCount(), objective.type()));
        }
        return result;
    }

    private static List<ChronicleEngineQuestService.JournalNode> nodes(QuestSpec quest, boolean active, boolean completed,
            String currentPhaseId, CompoundTag currentProgress) {
        List<ChronicleEngineQuestService.JournalNode> result = new ArrayList<>();
        List<QuestSpec.Phase> phases = new ArrayList<>(quest.phases().values());
        int currentIndex = -1;
        for (int i = 0; i < phases.size(); i++) if (phases.get(i).phaseId().equals(currentPhaseId)) { currentIndex = i; break; }
        for (int i = 0; i < phases.size(); i++) {
            QuestSpec.Phase phase = phases.get(i);
            String status = completed ? "completed" : active && i == currentIndex ? "current"
                    : active && currentIndex >= 0 && i < currentIndex ? "completed"
                    : active && currentIndex >= 0 && i == currentIndex + 1 ? "next"
                    : !active && i == 0 ? "next" : "locked";
            result.add(new ChronicleEngineQuestService.JournalNode(phase.phaseId(), phase.displayName().component(),
                    phase.description().component(), status, objectives(phase,
                    active && phase.phaseId().equals(currentPhaseId) ? currentProgress : new CompoundTag(), "completed".equals(status))));
        }
        return result;
    }
}
