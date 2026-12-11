package com.chronicle.engine;

import com.chronicle.engine.data.JsonUtil;
import com.chronicle.engine.data.QuestSpec;
import com.chronicle.engine.data.ChronicleEngineData;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.Advancement;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

public final class ChronicleEngineQuestService {
    private record TransitionKey(UUID player, String quest) { }
    private static final Set<TransitionKey> TRANSITIONS = new HashSet<>();
    private static final Set<UUID> PENDING_MARKERS = new HashSet<>();
    private static final Set<UUID> PENDING_TRACKERS = new HashSet<>();
    private ChronicleEngineQuestService() {
    }

    /** Server-thread transition gate; snapshots must not expose partial rewards. */
    public static boolean isTransitioning(ServerPlayer player, String questId) {
        return TRANSITIONS.contains(new TransitionKey(player.getUUID(), questId));
    }

    private static boolean isTransitioning(ServerPlayer player) {
        return TRANSITIONS.stream().anyMatch(key -> key.player().equals(player.getUUID()));
    }

    public static void flushPendingUi(MinecraftServer server) {
        Set<UUID> markers = Set.copyOf(PENDING_MARKERS), trackers = Set.copyOf(PENDING_TRACKERS);
        PENDING_MARKERS.clear();
        PENDING_TRACKERS.clear();
        for (UUID id : markers) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) syncMarkers(player);
        }
        for (UUID id : trackers) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) syncTracker(player);
        }
    }

    public static Map<String, ChronicleEngineQuestCursor> dialogueContext(ServerPlayer player) {
        Map<String, ChronicleEngineQuestCursor> context = new LinkedHashMap<>();
        for (String questId : ChronicleEnginePlayerData.quests(player).getAllKeys()) {
            CompoundTag state = ChronicleEnginePlayerData.quest(player, questId);
            if ("active".equals(state.getString("status"))) context.put(questId, cursor(state));
        }
        return Map.copyOf(context);
    }

    private static ChronicleEngineQuestCursor cursor(CompoundTag state) {
        return new ChronicleEngineQuestCursor(state.getString("phase"), state.getLong("phaseSequence"), state.getInt("completedCount"));
    }

    public static boolean matchesCursor(ServerPlayer player, String questId, ChronicleEngineQuestCursor expected) {
        CompoundTag state = ChronicleEnginePlayerData.quest(player, questId);
        return expected != null && "active".equals(state.getString("status")) && expected.equals(cursor(state));
    }

    /** Resume a stable, already-satisfied phase left behind by an interrupted older save. */
    public static void resumeCompletedPhases(ServerPlayer player) {
        Map<ServerPlayer, Set<String>> resumed = new LinkedHashMap<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            Set<ServerPlayer> candidates = new LinkedHashSet<>();
            candidates.add(player);
            if (quest.teamSync()) candidates.addAll(ChronicleEngineTeamService.onlineTeamMembersForQuestSync(player));
            for (ServerPlayer candidate : candidates) {
                if (!ChronicleEnginePlayerData.isQuestActive(candidate, quest.id()) || isTransitioning(candidate, quest.id())) continue;
                if (quest.teamSync() && !ChronicleEngineTeamService.canParticipateInQuest(candidate, quest)) continue;
                CompoundTag state = ChronicleEnginePlayerData.quest(candidate, quest.id());
                QuestSpec.Phase phase = quest.phases().get(state.getString("phase"));
                if (phase == null || !isPhaseComplete(candidate, quest, phase)) continue;
                ChronicleEngineQuestCursor before = cursor(state);
                checkPhase(candidate, quest, false);
                if (!matchesCursor(candidate, quest.id(), before))
                    resumed.computeIfAbsent(candidate, ignored -> new LinkedHashSet<>()).add(quest.id());
            }
        }
        // Pay every online recipient before a newer snapshot can skip their
        // satisfied phase. Receipts still prevent replaying rewards already paid.
        for (Map.Entry<ServerPlayer, Set<String>> entry : resumed.entrySet()) {
            publishChangedQuestStates(entry.getKey(), entry.getValue());
            syncMarkers(entry.getKey());
            syncTracker(entry.getKey());
        }
    }

    /** A dialogue can notify only the quest visits that existed when it opened. */
    public static void notifyDialogueObjective(ServerPlayer player, Map<String, ChronicleEngineQuestCursor> context,
            String type, String targetId, int amount) {
        for (Map.Entry<String, ChronicleEngineQuestCursor> entry : context.entrySet()) {
            if (matchesCursor(player, entry.getKey(), entry.getValue()))
                notifyObjectiveForQuest(player, entry.getKey(), entry.getValue().phaseId(), type, targetId, amount);
        }
    }

    public static boolean canAccept(ServerPlayer player, QuestSpec quest) {
        if (quest == null) {
            return false;
        }
        if (ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
            return false;
        }
        if (!quest.repeatable() && ChronicleEnginePlayerData.isQuestCompleted(player, quest.id())) {
            return false;
        }
        return ChronicleEngineConditions.all(player, quest.unlockConditions());
    }

    public static boolean accept(ServerPlayer player, String questId) {
        return accept(player, questId, true);
    }

    public static boolean acceptFromTeam(ServerPlayer player, String questId) {
        return accept(player, questId, false);
    }

    private static boolean accept(ServerPlayer player, String questId, boolean propagateTeam) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (!canAccept(player, quest)) {
            return false;
        }
        CompoundTag state = ChronicleEnginePlayerData.quest(player, questId);
        state.putString("status", "active");
        state.putString("phase", quest.initialPhaseId());
        state.put("progress", new CompoundTag());
        state.putBoolean("phaseRewarded", false);
        List<String> tracked = new ArrayList<>(ChronicleEnginePlayerData.trackedQuestIds(player));
        if (!tracked.contains(questId) && tracked.size() < 2) {
            tracked.add(questId);
            ChronicleEnginePlayerData.setTrackedQuestIds(player, tracked);
        }
        for (String flag : quest.flagsToSetOnAccept()) {
            ChronicleEnginePlayerData.setFlag(player, flag);
        }
        enterPhase(player, quest, quest.initialPhaseId(), false);
        player.displayClientMessage(Component.translatable("message.chronicle_engine.quest.accepted", quest.displayName().component()).withStyle(ChatFormatting.GREEN), false);
        syncMarkers(player);
        syncTracker(player);
        if (propagateTeam && quest.teamSync()) {
            ChronicleEngineTeamService.propagateQuestAccept(player, questId);
            ChronicleEngineTeamService.publishQuestState(player, questId);
        }
        return true;
    }

    public static void complete(ServerPlayer player, String questId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest != null) {
            completeQuest(player, quest, true);
        }
    }

    public static boolean completeCurrentNode(ServerPlayer player, String questId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !ChronicleEnginePlayerData.isQuestActive(player, questId)) {
            return false;
        }
        QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, questId));
        if (phase == null) {
            return false;
        }
        CompoundTag progress = ChronicleEnginePlayerData.progress(player, questId);
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (!objective.optional()) {
                progress.putInt(progressKey(i, objective), objective.requiredCount());
            }
        }
        player.displayClientMessage(Component.translatable(
                "message.chronicle_engine.quest.node_completed",
                phase.displayName().component()
        ).withStyle(ChatFormatting.YELLOW), false);
        checkPhase(player, quest);
        syncMarkers(player);
        syncTracker(player);
        if (quest.teamSync()) {
            ChronicleEngineTeamService.publishQuestState(player, questId);
        }
        return true;
    }

    public static void reset(ServerPlayer player, String questId) {
        ChronicleEnginePlayerData.quests(player).remove(questId);
        ChronicleEnginePlayerData.untrackQuest(player, questId);
        syncMarkers(player);
        syncTracker(player);
    }

    public static void resetAll(ServerPlayer player) {
        ChronicleEngineDialogueService.end(player);
        ChronicleEnginePlayerData.clearAll(player);
        syncMarkers(player);
        syncTracker(player);
        player.displayClientMessage(Component.translatable("message.chronicle_engine.quest.reset_all").withStyle(ChatFormatting.YELLOW), false);
    }

    public static void notifyObjective(ServerPlayer player, String type, String targetId, int amount) {
        notifyObjective(player, type, targetId, amount, true, false);
    }

    public static void notifyObjectiveFromTeam(ServerPlayer player, String type, String targetId, int amount) {
        notifyObjective(player, type, targetId, amount, false, true);
    }

    /** One death is one increment per eligible recipient, regardless of contributors or overlapping teams. */
    public static void notifyKillObjectives(Collection<ServerPlayer> creditedPlayers, String entityType) {
        Set<ServerPlayer> credited = new LinkedHashSet<>(creditedPlayers);
        Map<String, Map<ServerPlayer, String>> recipientsByQuest = new LinkedHashMap<>();
        for (ServerPlayer source : credited) {
            List<ServerPlayer> candidates = new ArrayList<>(ChronicleEngineTeamService.onlineTeamMembersForQuestSync(source));
            candidates.add(source);
            for (QuestSpec quest : ChronicleEngineData.quests()) {
                if (!quest.teamSync() || !ChronicleEnginePlayerData.isQuestActive(source, quest.id())
                        || !ChronicleEngineTeamService.canParticipateInQuest(source, quest)) {
                    continue;
                }
                QuestSpec.Phase sourcePhase = quest.phases().get(ChronicleEnginePlayerData.phase(source, quest.id()));
                if (sourcePhase == null || sourcePhase.objectives().stream().noneMatch(objective ->
                        "KILL".equalsIgnoreCase(objective.type()) && objective.targetId().equals(entityType))) {
                    continue;
                }
                Map<ServerPlayer, String> recipients = recipientsByQuest.computeIfAbsent(quest.id(), ignored -> new LinkedHashMap<>());
                for (ServerPlayer candidate : candidates) {
                    if (ChronicleEnginePlayerData.isQuestActive(candidate, quest.id())
                            && ChronicleEngineTeamService.canParticipateInQuest(candidate, quest)) {
                        recipients.putIfAbsent(candidate, ChronicleEnginePlayerData.phase(candidate, quest.id()));
                    }
                }
            }
        }
        for (ServerPlayer player : credited) {
            notifyObjective(player, "KILL", entityType, 1, false, false, true);
        }
        for (Map.Entry<String, Map<ServerPlayer, String>> questRecipients : recipientsByQuest.entrySet()) {
            for (Map.Entry<ServerPlayer, String> recipient : questRecipients.getValue().entrySet()) {
                notifyObjectiveForQuest(recipient.getKey(), questRecipients.getKey(), recipient.getValue(), "KILL", entityType, 1, false);
            }
        }
        // Publish only after everyone has received this death, so reconciliation
        // cannot move a recipient forward before their one increment is applied.
        for (ServerPlayer source : credited) {
            for (String questId : recipientsByQuest.keySet()) {
                ChronicleEngineTeamService.publishQuestState(source, questId);
            }
        }
    }

    /**
     * Server-thread callback for minigames and other mods. Both quest and phase
     * must still match, so a late CUSTOM/INTERACT result cannot advance another
     * quest or a later node. No new dialogue actions are needed.
     */
    public static boolean notifyObjectiveForQuest(ServerPlayer player, String questId, String phaseId, String type, String targetId, int amount) {
        return notifyObjectiveForQuest(player, questId, phaseId, type, targetId, amount, true);
    }

    public static boolean notifyObjectiveForQuestFromTeam(ServerPlayer player, String questId, String phaseId, String type, String targetId, int amount) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        return quest != null && quest.teamSync() && notifyObjectiveForQuest(player, questId, phaseId, type, targetId, amount, false);
    }

    private static boolean notifyObjectiveForQuest(ServerPlayer player, String questId, String phaseId, String type, String targetId, int amount, boolean propagateTeam) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || amount <= 0 || !ChronicleEnginePlayerData.isQuestActive(player, questId)
                || (quest.teamSync() && !ChronicleEngineTeamService.canParticipateInQuest(player, quest))
                || !phaseId.equals(ChronicleEnginePlayerData.phase(player, questId))) {
            return false;
        }
        QuestSpec.Phase phase = quest.phases().get(phaseId);
        if (phase == null) {
            return false;
        }
        ChronicleEngineQuestCursor eventCursor = cursor(ChronicleEnginePlayerData.quest(player, questId));
        boolean changed = false;
        CompoundTag progress = ChronicleEnginePlayerData.progress(player, questId);
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (objective.type().equalsIgnoreCase(type) && objective.targetId().equals(targetId)) {
                String key = progressKey(i, objective);
                int current = progress.getInt(key);
                int next = (int) Math.min(objective.requiredCount(), (long) current + amount);
                if (next > current) {
                    progress.putInt(key, next);
                    changed = true;
                }
            }
        }
        if (!changed) {
            return false;
        }
        checkPhase(player, quest, false);
        syncMarkers(player);
        syncTracker(player);
        if (propagateTeam && quest.teamSync()) {
            for (ServerPlayer member : ChronicleEngineTeamService.onlineTeamMembersForQuestSync(player)) {
                if (matchesCursor(member, questId, eventCursor))
                    notifyObjectiveForQuest(member, questId, phaseId, type, targetId, amount, false);
            }
            ChronicleEngineTeamService.publishQuestState(player, questId);
        }
        return true;
    }

    private static void notifyObjective(ServerPlayer player, String type, String targetId, int amount, boolean propagateTeam, boolean teamOnly) {
        notifyObjective(player, type, targetId, amount, propagateTeam, teamOnly, false);
    }

    private static void notifyObjective(ServerPlayer player, String type, String targetId, int amount, boolean propagateTeam, boolean teamOnly, boolean personalOnly) {
        boolean changed = false;
        Set<String> changedQuestIds = new LinkedHashSet<>();
        Map<String, String> changedQuestPhases = new LinkedHashMap<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if ((teamOnly && (!quest.teamSync() || !ChronicleEngineTeamService.canParticipateInQuest(player, quest)))
                    || (personalOnly && quest.teamSync())) {
                continue;
            }
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            boolean questChanged = false;
            CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
            for (int i = 0; i < phase.objectives().size(); i++) {
                QuestSpec.Objective objective = phase.objectives().get(i);
                if (objective.type().equalsIgnoreCase(type) && objective.targetId().equals(targetId)) {
                    String key = progressKey(i, objective);
                    int next = Math.min(objective.requiredCount(), progress.getInt(key) + Math.max(1, amount));
                    if (next != progress.getInt(key)) {
                        progress.putInt(key, next);
                        questChanged = true;
                    }
                }
            }
            if (questChanged) {
                changed = true;
                changedQuestIds.add(quest.id());
                changedQuestPhases.put(quest.id(), phase.phaseId());
                checkPhase(player, quest, false);
            }
        }
        if (changed) {
            syncMarkers(player);
            syncTracker(player);
            if (propagateTeam) {
                for (Map.Entry<String, String> changedQuest : changedQuestPhases.entrySet()) {
                    ChronicleEngineTeamService.propagateObjectiveForQuest(player, changedQuest.getKey(), changedQuest.getValue(), type, targetId, amount);
                }
                publishChangedQuestStates(player, changedQuestIds);
            }
        }
    }

    public static void notifyAdvancement(ServerPlayer player, String advancementId) {
        notifyAdvancement(player, advancementId, true, false);
    }

    public static void notifyAdvancementFromTeam(ServerPlayer player, String advancementId) {
        notifyAdvancement(player, advancementId, false, true);
    }

    public static boolean notifyAdvancementForQuestFromTeam(ServerPlayer player, String questId, String phaseId, String advancementId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !quest.teamSync() || !ChronicleEngineTeamService.canParticipateInQuest(player, quest)
                || !ChronicleEnginePlayerData.isQuestActive(player, questId)
                || !phaseId.equals(ChronicleEnginePlayerData.phase(player, questId))) {
            return false;
        }
        QuestSpec.Phase phase = quest.phases().get(phaseId);
        if (phase == null) {
            return false;
        }
        boolean changed = false;
        CompoundTag progress = ChronicleEnginePlayerData.progress(player, questId);
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (objectiveAdvancementId(objective).equals(advancementId) && progress.getInt(progressKey(i, objective)) < objective.requiredCount()) {
                progress.putInt(progressKey(i, objective), objective.requiredCount());
                changed = true;
            }
        }
        if (changed) {
            checkPhase(player, quest, false);
            syncMarkers(player);
            syncTracker(player);
        }
        return changed;
    }

    private static void notifyAdvancement(ServerPlayer player, String advancementId, boolean propagateTeam, boolean teamOnly) {
        boolean changed = false;
        Set<String> changedQuestIds = new LinkedHashSet<>();
        Map<String, String> changedQuestPhases = new LinkedHashMap<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (teamOnly && (!quest.teamSync() || !ChronicleEngineTeamService.canParticipateInQuest(player, quest))) {
                continue;
            }
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            boolean questChanged = false;
            CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
            for (int i = 0; i < phase.objectives().size(); i++) {
                QuestSpec.Objective objective = phase.objectives().get(i);
                if (!objectiveAdvancementId(objective).equals(advancementId)) {
                    continue;
                }
                String key = progressKey(i, objective);
                if (progress.getInt(key) < objective.requiredCount()) {
                    progress.putInt(key, objective.requiredCount());
                    questChanged = true;
                }
            }
            if (questChanged) {
                changed = true;
                changedQuestIds.add(quest.id());
                changedQuestPhases.put(quest.id(), phase.phaseId());
                checkPhase(player, quest, false);
            }
        }
        if (changed) {
            syncMarkers(player);
            syncTracker(player);
            if (propagateTeam) {
                for (Map.Entry<String, String> changedQuest : changedQuestPhases.entrySet()) {
                    ChronicleEngineTeamService.propagateAdvancementForQuest(player, changedQuest.getKey(), changedQuest.getValue(), advancementId);
                }
                publishChangedQuestStates(player, changedQuestIds);
            }
        }
    }

    public static boolean offer(ServerPlayer player, String questId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
            return false;
        }
        QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
        if (phase == null) {
            return false;
        }
        Map<String, Integer> requiredItems = pendingOfferCosts(player, phase, quest.id());
        if (requiredItems == null || requiredItems.isEmpty()) return false;
        List<ObjectiveProgress> offeredObjectives = new ArrayList<>();
        CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (!"OFFER".equalsIgnoreCase(objective.type())) {
                continue;
            }
            String key = progressKey(i, objective);
            int remaining = objective.requiredCount() - progress.getInt(key);
            if (remaining <= 0) {
                continue;
            }
            offeredObjectives.add(new ObjectiveProgress(objective.targetId(), remaining));
        }
        if (requiredItems.isEmpty()) {
            return false;
        }
        // Preflight every item (including repeated item IDs) before consuming
        // anything. A failed multi-material delivery leaves all items untouched.
        if (!ChronicleEngineItems.removeItems(player, requiredItems)) {
            for (QuestSpec.Objective objective : phase.objectives()) {
                if ("OFFER".equalsIgnoreCase(objective.type())
                        && requiredItems.containsKey(objective.targetId())
                        && ChronicleEngineItems.countItem(player, objective.targetId()) < requiredItems.get(objective.targetId())) {
                    player.displayClientMessage(Component.translatable("message.chronicle_engine.offer.missing", objective.displayText().component()).withStyle(ChatFormatting.RED), false);
                }
            }
            return false;
        }
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if ("OFFER".equalsIgnoreCase(objective.type()) && progress.getInt(progressKey(i, objective)) < objective.requiredCount()) {
                progress.putInt(progressKey(i, objective), objective.requiredCount());
                player.displayClientMessage(Component.translatable("message.chronicle_engine.offer.completed", objective.displayText().component()).withStyle(ChatFormatting.YELLOW), false);
            }
        }
        checkPhase(player, quest, false);
        syncMarkers(player);
        syncTracker(player);
        if (quest.teamSync()) {
            for (ObjectiveProgress objective : offeredObjectives) {
                ChronicleEngineTeamService.propagateObjectiveForQuest(player, quest.id(), phase.phaseId(), "OFFER", objective.targetId(), objective.amount());
            }
            ChronicleEngineTeamService.publishQuestState(player, quest.id());
        }
        return true;
    }

    /** Exact-phase, all-material preflight for dialogue confirmations. No progress or inventory mutation. */
    public static boolean offerReady(ServerPlayer player, String questId, String phaseId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !ChronicleEnginePlayerData.isQuestActive(player, questId)
                || !phaseId.equals(ChronicleEnginePlayerData.phase(player, questId))
                || !ChronicleEngineTeamService.canParticipateInQuest(player, quest)) return false;
        QuestSpec.Phase phase = quest.phases().get(phaseId);
        if (phase == null) return false;
        Map<String, Integer> costs = pendingOfferCosts(player, phase, questId);
        // Journal submission may have paid every OFFER while its conversation's
        // INTERACT still awaits confirmation. That paid phase remains ready.
        return phase.objectives().stream().anyMatch(objective -> "OFFER".equalsIgnoreCase(objective.type()))
                && costs != null && (costs.isEmpty() || ChronicleEngineItems.hasItems(player, costs));
    }

    private static Map<String, Integer> pendingOfferCosts(ServerPlayer player, QuestSpec.Phase phase, String questId) {
        return pendingOfferCosts(phase, ChronicleEnginePlayerData.progress(player, questId));
    }

    static Map<String, Integer> pendingOfferCosts(QuestSpec.Phase phase, CompoundTag progress) {
        Map<String, Integer> costs = new LinkedHashMap<>();
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (!"OFFER".equalsIgnoreCase(objective.type())) continue;
            int remaining = objective.requiredCount() - progress.getInt(progressKey(i, objective));
            if (remaining <= 0) continue;
            long total = (long) costs.getOrDefault(objective.targetId(), 0) + remaining;
            if (total > Integer.MAX_VALUE) return null;
            costs.put(objective.targetId(), (int) total);
        }
        return costs;
    }

    public static void updateCollectedItems(ServerPlayer player) {
        boolean changed = false;
        Set<String> changedQuestIds = new LinkedHashSet<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            boolean questChanged = false;
            List<ObjectiveProgress> teamUpdates = new ArrayList<>();
            CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
            for (int i = 0; i < phase.objectives().size(); i++) {
                QuestSpec.Objective objective = phase.objectives().get(i);
                if (!"COLLECT".equalsIgnoreCase(objective.type())) {
                    continue;
                }
                String key = progressKey(i, objective);
                int previous = progress.getInt(key);
                int next = Math.min(objective.requiredCount(), ChronicleEngineItems.countItem(player, objective.targetId()));
                if (next != previous) {
                    progress.putInt(key, next);
                    changed = true;
                    questChanged = true;
                    if (next > previous && quest.teamSync()) {
                        teamUpdates.add(new ObjectiveProgress(objective.targetId(), next - previous));
                    }
                }
            }
            if (questChanged) {
                changedQuestIds.add(quest.id());
                checkPhase(player, quest, false);
                for (ObjectiveProgress update : teamUpdates) {
                    ChronicleEngineTeamService.propagateObjectiveForQuest(player, quest.id(), phase.phaseId(), "COLLECT", update.targetId(), update.amount());
                }
            }
        }
        if (changed) {
            syncMarkers(player);
            syncTracker(player);
            publishChangedQuestStates(player, changedQuestIds);
        }
    }

    /**
     * Tracks the greatest number of matching items the player has held during the
     * current node. Unlike COLLECT, this progress never falls when an item is used.
     */
    public static void updateAcquiredItems(ServerPlayer player) {
        boolean changed = false;
        Set<String> changedQuestIds = new LinkedHashSet<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            boolean hasAcquireObjective = false;
            boolean questChanged = false;
            List<AcquiredObjectiveProgress> teamUpdates = new ArrayList<>();
            CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
            for (int i = 0; i < phase.objectives().size(); i++) {
                QuestSpec.Objective objective = phase.objectives().get(i);
                if (!isAcquireObjective(objective)) {
                    continue;
                }
                hasAcquireObjective = true;
                String key = progressKey(i, objective);
                int previous = progress.getInt(key);
                int held = ChronicleEngineItems.countItem(player, objective.targetId());
                int next = Math.max(previous, Math.min(objective.requiredCount(), held));
                if (next != previous) {
                    progress.putInt(key, next);
                    changed = true;
                    questChanged = true;
                    if (quest.teamSync()) {
                        teamUpdates.add(new AcquiredObjectiveProgress(objective.type(), objective.targetId(), next - previous));
                    }
                }
            }
            boolean phaseComplete = hasAcquireObjective && isPhaseComplete(player, quest, phase);
            if (hasAcquireObjective && (questChanged || phaseComplete)) {
                if (questChanged || phaseComplete) {
                    changedQuestIds.add(quest.id());
                }
                checkPhase(player, quest, false);
                for (AcquiredObjectiveProgress update : teamUpdates) {
                    ChronicleEngineTeamService.propagateObjectiveForQuest(player, quest.id(), phase.phaseId(), update.type(), update.targetId(), update.amount());
                }
                changed |= phaseComplete;
            }
        }
        if (changed) {
            syncMarkers(player);
            syncTracker(player);
            publishChangedQuestStates(player, changedQuestIds);
        }
    }

    public static void updateAdvancementObjectives(ServerPlayer player) {
        boolean changed = false;
        Set<String> changedQuestIds = new LinkedHashSet<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            boolean questChanged = false;
            CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
            for (int i = 0; i < phase.objectives().size(); i++) {
                QuestSpec.Objective objective = phase.objectives().get(i);
                String advancementId = objectiveAdvancementId(objective);
                if (advancementId.isBlank() || !hasAdvancement(player, advancementId)) {
                    continue;
                }
                String key = progressKey(i, objective);
                if (progress.getInt(key) < objective.requiredCount()) {
                    progress.putInt(key, objective.requiredCount());
                    questChanged = true;
                }
            }
            if (questChanged) {
                changed = true;
                changedQuestIds.add(quest.id());
                checkPhase(player, quest);
            }
        }
        if (changed) {
            syncMarkers(player);
            syncTracker(player);
            publishChangedQuestStates(player, changedQuestIds);
        }
    }

    public static List<JournalQuest> journal(ServerPlayer player) {
        List<JournalQuest> result = new ArrayList<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            boolean active = ChronicleEnginePlayerData.isQuestActive(player, quest.id());
            boolean completed = ChronicleEnginePlayerData.isQuestCompleted(player, quest.id());
            if (!active && !completed && !canAccept(player, quest)) {
                continue;
            }
            result.add(ChronicleEngineQuestPresentation.journal(quest, ChronicleEnginePlayerData.quest(player, quest.id()),
                    ChronicleEnginePlayerData.isQuestTracked(player, quest.id())));
        }
        return result;
    }

    private static void enterPhase(ServerPlayer player, QuestSpec quest, String phaseId, boolean notify) {
        QuestSpec.Phase phase = quest.phases().get(phaseId);
        if (phase == null) {
            completeQuest(player, quest, true);
            return;
        }
        CompoundTag state = ChronicleEnginePlayerData.quest(player, quest.id());
        state.putLong("phaseSequence", ChronicleEnginePlayerData.nextQuestSequence(player, quest.id()));
        state.putString("phase", phaseId);
        CompoundTag progress = new CompoundTag();
        state.put("progress", progress);
        state.putBoolean("phaseRewarded", false);
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (isAcquireObjective(objective)) {
                int held = ChronicleEngineItems.countItem(player, objective.targetId());
                progress.putInt(progressKey(i, objective), Math.min(objective.requiredCount(), held));
            }
        }
        for (String flag : phase.flagsToSetOnEnter()) {
            ChronicleEnginePlayerData.setFlag(player, flag);
        }
        if (notify) {
            player.displayClientMessage(Component.translatable("message.chronicle_engine.quest.updated", phase.displayName().component()).withStyle(ChatFormatting.AQUA), false);
        }
    }

    private static void checkPhase(ServerPlayer player, QuestSpec quest) {
        checkPhase(player, quest, true);
    }

    private static void checkPhase(ServerPlayer player, QuestSpec quest, boolean propagateTeam) {
        CompoundTag state = ChronicleEnginePlayerData.quest(player, quest.id());
        QuestSpec.Phase phase = quest.phases().get(state.getString("phase"));
        if (!"active".equals(state.getString("status")) || phase == null || !isPhaseComplete(player, quest, phase)) {
            return;
        }
        TransitionKey key = new TransitionKey(player.getUUID(), quest.id());
        if (!TRANSITIONS.add(key)) return;
        ChronicleEngineQuestCursor expected = cursor(state);
        try {
            // A saved receipt prevents duplicate rewards, not the transition
            // itself. Older interrupted saves can finish their pending step.
            if (!state.getBoolean("phaseRewarded")) {
                state.putBoolean("phaseRewarded", true);
                for (String flag : phase.flagsToSetOnComplete()) ChronicleEnginePlayerData.setFlag(player, flag);
                for (QuestSpec.Reward reward : phase.phaseRewards()) {
                    ChronicleEngineItems.executeReward(player, reward);
                    if (!sameTransition(player, quest.id(), state, expected)) return;
                }
            }
            if (!sameTransition(player, quest.id(), state, expected)) return;
            for (QuestSpec.Transition transition : phase.transitions()) {
                if (ChronicleEngineConditions.test(player, transition.condition())) {
                    if (sameTransition(player, quest.id(), state, expected))
                        enterPhase(player, quest, transition.targetPhaseId(), true);
                    return;
                }
            }
            completeQuest(player, quest, propagateTeam);
        } finally {
            TRANSITIONS.remove(key);
        }
    }

    private static boolean sameTransition(ServerPlayer player, String questId, CompoundTag state, ChronicleEngineQuestCursor expected) {
        return ChronicleEnginePlayerData.quest(player, questId) == state && matchesCursor(player, questId, expected);
    }

    private static boolean isPhaseComplete(ServerPlayer player, QuestSpec quest, QuestSpec.Phase phase) {
        CompoundTag progress = ChronicleEnginePlayerData.progress(player, quest.id());
        for (int i = 0; i < phase.objectives().size(); i++) {
            QuestSpec.Objective objective = phase.objectives().get(i);
            if (objective.optional()) {
                continue;
            }
            if (progress.getInt(progressKey(i, objective)) < objective.requiredCount()) {
                return false;
            }
        }
        return true;
    }

    private static void completeQuest(ServerPlayer player, QuestSpec quest, boolean propagateTeam) {
        boolean alreadyCompleted = ChronicleEnginePlayerData.isQuestCompleted(player, quest.id());
        if (alreadyCompleted) return;
        CompoundTag state = ChronicleEnginePlayerData.quest(player, quest.id());
        state.putLong("phaseSequence", ChronicleEnginePlayerData.nextQuestSequence(player, quest.id()));
        state.putString("status", "completed");
        state.putString("phase", "");
        state.put("progress", new CompoundTag());
        if (!alreadyCompleted) {
            state.putInt("completedCount", state.getInt("completedCount") + 1);
        }
        ChronicleEnginePlayerData.untrackQuest(player, quest.id());
        if (!alreadyCompleted) {
            for (String flag : quest.flagsToSetOnComplete()) {
                ChronicleEnginePlayerData.setFlag(player, flag);
            }
            for (QuestSpec.Reward reward : quest.completionRewards()) {
                ChronicleEngineItems.executeReward(player, reward);
            }
        }
        player.displayClientMessage(Component.translatable("message.chronicle_engine.quest.completed", quest.displayName().component()).withStyle(ChatFormatting.GOLD), false);
        syncMarkers(player);
        syncTracker(player);
        if (propagateTeam && quest.teamSync()) {
            for (ServerPlayer member : ChronicleEngineTeamService.onlineTeamMembersForQuestSync(player)) {
                if (ChronicleEngineTeamService.canParticipateInQuest(member, quest)
                        && !ChronicleEnginePlayerData.isQuestCompleted(member, quest.id())) {
                    completeQuest(member, quest, false);
                }
            }
            ChronicleEngineTeamService.publishQuestState(player, quest.id());
        }
    }

    private static void publishChangedQuestStates(ServerPlayer player, Set<String> questIds) {
        for (String questId : questIds) {
            QuestSpec quest = ChronicleEngineData.quest(questId);
            if (quest != null && quest.teamSync()) {
                ChronicleEngineTeamService.publishQuestState(player, questId);
            }
        }
    }

    private static String progressKey(int index, QuestSpec.Objective objective) {
        return index + "|" + objective.type() + "|" + objective.targetId();
    }

    private static String objectiveAdvancementId(QuestSpec.Objective objective) {
        if ("ADVANCEMENT".equalsIgnoreCase(objective.type()) || "ACHIEVEMENT".equalsIgnoreCase(objective.type())) {
            return objective.targetId();
        }
        return JsonUtil.string(objective.extraData(), "advancementId", "");
    }

    private static boolean isAcquireObjective(QuestSpec.Objective objective) {
        return "ACQUIRE".equalsIgnoreCase(objective.type())
                || "OBTAIN".equalsIgnoreCase(objective.type())
                || "OBTAIN_ITEM".equalsIgnoreCase(objective.type());
    }

    private static boolean hasAdvancement(ServerPlayer player, String advancementId) {
        ResourceLocation id = ResourceLocation.tryParse(advancementId);
        MinecraftServer server = player.getServer();
        if (id == null || server == null) {
            return false;
        }
        Advancement advancement = server.getAdvancements().getAdvancement(id);
        return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone();
    }

    public static void syncMarkers(ServerPlayer player) {
        if (isTransitioning(player)) { PENDING_MARKERS.add(player.getUUID()); return; }
        PENDING_MARKERS.remove(player.getUUID());
        List<ChronicleEngineNetwork.MarkerLine> markers = new ArrayList<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (!ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                continue;
            }
            QuestSpec.Phase phase = quest.phases().get(ChronicleEnginePlayerData.phase(player, quest.id()));
            if (phase == null) {
                continue;
            }
            for (QuestSpec.Objective objective : phase.objectives()) {
                if (!objective.extraData().has("x") || !objective.extraData().has("z")) {
                    continue;
                }
                String dimension = JsonUtil.string(objective.extraData(), "dimension", player.level().dimension().location().toString());
                markers.add(new ChronicleEngineNetwork.MarkerLine(
                        objective.displayText().plain(),
                        dimension,
                        JsonUtil.integer(objective.extraData(), "x", 0),
                        JsonUtil.integer(objective.extraData(), "y", 64),
                        JsonUtil.integer(objective.extraData(), "z", 0)
                ));
            }
        }
        ChronicleEngineNetwork.sendMarkers(player, markers);
    }

    public static void syncTracker(ServerPlayer player) {
        if (isTransitioning(player)) { PENDING_TRACKERS.add(player.getUUID()); return; }
        PENDING_TRACKERS.remove(player.getUUID());
        initializeTrackingSelection(player);
        List<String> trackedIds = new ArrayList<>(ChronicleEnginePlayerData.trackedQuestIds(player));
        trackedIds.removeIf(questId -> !ChronicleEnginePlayerData.isQuestActive(player, questId));
        ChronicleEnginePlayerData.setTrackedQuestIds(player, trackedIds);

        List<ChronicleEngineNetwork.TrackerQuest> trackers = new ArrayList<>();
        for (String questId : trackedIds) {
            QuestSpec quest = ChronicleEngineData.quest(questId);
            if (quest == null) {
                continue;
            }
            ChronicleEngineNetwork.TrackerQuest tracker = ChronicleEngineQuestPresentation.tracker(quest,
                    ChronicleEnginePlayerData.quest(player, quest.id()));
            if (tracker.visible()) trackers.add(tracker);
        }
        ChronicleEngineNetwork.sendTrackers(player, trackers);
    }

    public static void toggleTracking(ServerPlayer player, String questId) {
        if (!ChronicleEnginePlayerData.isQuestActive(player, questId)) {
            return;
        }
        List<String> tracked = new ArrayList<>(ChronicleEnginePlayerData.trackedQuestIds(player));
        if (tracked.remove(questId)) {
            ChronicleEnginePlayerData.setTrackedQuestIds(player, tracked);
            syncTracker(player);
            return;
        }
        if (tracked.size() >= 2) {
            player.displayClientMessage(Component.translatable("message.chronicle_engine.tracker.limit").withStyle(ChatFormatting.RED), false);
            return;
        }
        tracked.add(questId);
        ChronicleEnginePlayerData.setTrackedQuestIds(player, tracked);
        syncTracker(player);
    }

    private static void initializeTrackingSelection(ServerPlayer player) {
        if (ChronicleEnginePlayerData.hasTrackingSelection(player)) {
            return;
        }
        List<String> initial = new ArrayList<>();
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (ChronicleEnginePlayerData.isQuestActive(player, quest.id())) {
                initial.add(quest.id());
                if (initial.size() == 2) {
                    break;
                }
            }
        }
        ChronicleEnginePlayerData.setTrackedQuestIds(player, initial);
    }

    public record JournalQuest(String questId, Component title, Component description, boolean active, boolean completed, boolean tracked, String phaseId, Component phaseTitle, Component phaseDescription, List<JournalObjective> objectives, List<JournalNode> nodes) {
        public Component displayTitle() {
            return active && !phaseTitle.getString().isBlank() ? phaseTitle : title;
        }

        public Component displayDescription() {
            return active ? phaseDescription : description;
        }
    }

    public record JournalNode(String phaseId, Component title, Component description, String status, List<JournalObjective> objectives) {
    }

    public record JournalObjective(Component text, int progress, int required, String type) {
    }

    private record ObjectiveProgress(String targetId, int amount) {
    }

    private record AcquiredObjectiveProgress(String type, String targetId, int amount) {
    }
}

