package com.chronicle.engine;

import com.chronicle.engine.data.ChronicleEngineData;
import com.chronicle.engine.data.QuestSpec;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

public final class ChronicleEngineTeamService {
    private static final Map<MinecraftServer, Set<PlayerQuest>> PENDING_QUESTS = new WeakHashMap<>();

    private record PlayerQuest(UUID playerId, String questId) {}

    private ChronicleEngineTeamService() {
    }

    public static void open(ServerPlayer player) {
        ChronicleEngineNetwork.openTeams(player, snapshot(player));
    }

    public static ChronicleEngineNetwork.OpenTeamsPacket snapshot(ServerPlayer viewer) {
        MinecraftServer server = viewer.getServer();
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        rememberOnlinePlayers(data, server);

        boolean serverAdmin = isServerAdmin(viewer);
        UUID viewerId = viewer.getUUID();
        List<ChronicleEngineNetwork.TeamLine> teams = new ArrayList<>();
        List<ChronicleEngineNetwork.TeamRequestLine> notifications = new ArrayList<>();
        for (ChronicleEngineTeamSavedData.Team team : sortedTeams(data)) {
            boolean member = team.members.contains(viewerId);
            boolean owner = team.owner.equals(viewerId);
            boolean teamAdmin = team.admins.contains(viewerId);
            boolean canManage = owner || teamAdmin || serverAdmin;
            if (canManage) {
                for (UUID pending : team.pending) {
                    notifications.add(new ChronicleEngineNetwork.TeamRequestLine(
                            team.id.toString(),
                            team.name,
                            pending.toString(),
                            name(data, pending)
                    ));
                }
            }
            teams.add(new ChronicleEngineNetwork.TeamLine(
                    team.id.toString(),
                    team.name,
                    name(data, team.owner),
                    team.owner.toString(),
                    member,
                    owner,
                    teamAdmin,
                    canManage,
                    team.friendlyFire,
                    team.pending.contains(viewerId),
                    team.blacklist.contains(viewerId),
                    members(data, server, team.members),
                    members(data, server, team.admins),
                    members(data, server, team.blacklist),
                    requests(data, team)
            ));
        }
        return new ChronicleEngineNetwork.OpenTeamsPacket(
                teams,
                onlinePlayers(data, server),
                notifications,
                serverAdmin,
                ownedTeams(data, viewerId),
                ChronicleEngineConfig.maxOwnedTeams()
        );
    }

    public static void handleAction(ServerPlayer player, String action, String teamIdRaw, String targetIdRaw) {
        MinecraftServer server = player.getServer();
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        rememberOnlinePlayers(data, server);
        UUID teamId = parseUuid(teamIdRaw);
        UUID targetId = parseUuid(targetIdRaw);
        UUID playerId = player.getUUID();
        boolean serverAdmin = isServerAdmin(player);
        ChronicleEngineTeamSavedData.Team team = teamId == null ? null : data.teams().get(teamId);
        boolean membershipChanged = false;

        switch (action) {
            case "CREATE" -> createTeam(player, data);
            case "REQUEST_JOIN" -> {
                if (team != null) {
                    membershipChanged = requestJoin(player, data, team, serverAdmin);
                }
            }
            case "APPROVE" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin)) {
                    team.pending.remove(targetId);
                    team.blacklist.remove(targetId);
                    membershipChanged = team.members.add(targetId);
                    data.setDirty();
                }
            }
            case "DENY" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin)) {
                    team.pending.remove(targetId);
                    data.setDirty();
                }
            }
            case "LEAVE" -> {
                if (team != null && team.members.contains(playerId) && !team.owner.equals(playerId)) {
                    team.members.remove(playerId);
                    team.admins.remove(playerId);
                    team.pending.remove(playerId);
                    data.setDirty();
                }
            }
            case "DISBAND" -> {
                if (team != null && (team.owner.equals(playerId) || serverAdmin)) {
                    data.teams().remove(team.id);
                    data.setDirty();
                }
            }
            case "TOGGLE_FRIENDLY_FIRE" -> {
                if (team != null && canManage(team, playerId, serverAdmin)) {
                    team.friendlyFire = !team.friendlyFire;
                    data.setDirty();
                }
            }
            case "ADD_ADMIN" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin) && team.members.contains(targetId) && !team.owner.equals(targetId)) {
                    team.admins.add(targetId);
                    data.setDirty();
                }
            }
            case "REMOVE_ADMIN" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin)) {
                    team.admins.remove(targetId);
                    data.setDirty();
                }
            }
            case "TRANSFER" -> {
                if (team != null && targetId != null && (team.owner.equals(playerId) || serverAdmin) && team.members.contains(targetId)) {
                    team.admins.remove(targetId);
                    team.admins.add(team.owner);
                    team.owner = targetId;
                    team.members.add(targetId);
                    data.setDirty();
                }
            }
            case "KICK", "KICK_BLACKLIST" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin) && !team.owner.equals(targetId)) {
                    team.members.remove(targetId);
                    team.admins.remove(targetId);
                    team.pending.remove(targetId);
                    if ("KICK_BLACKLIST".equals(action)) {
                        team.blacklist.add(targetId);
                    }
                    data.setDirty();
                }
            }
            case "UNBLACKLIST" -> {
                if (team != null && targetId != null && canManage(team, playerId, serverAdmin)) {
                    team.blacklist.remove(targetId);
                    data.setDirty();
                }
            }
            default -> {
                // Ignore unknown client actions from older/newer builds.
            }
        }
        if (team != null && membershipChanged) {
            synchronizeTeam(data, team, server);
        }
        open(player);
    }

    public static boolean shouldBlockFriendlyFire(ServerPlayer attacker, Player target) {
        MinecraftServer server = attacker.getServer();
        if (!(target instanceof ServerPlayer victim) || server == null) {
            return false;
        }
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        UUID attackerId = attacker.getUUID();
        UUID victimId = victim.getUUID();
        if (attackerId.equals(victimId)) {
            return false;
        }
        for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
            if (!team.friendlyFire && team.members.contains(attackerId) && team.members.contains(victimId)) {
                return true;
            }
        }
        return false;
    }

    public static void propagateQuestAccept(ServerPlayer source, String questId) {
        for (ServerPlayer member : onlineTeamMembersForQuestSync(source)) {
            ChronicleEngineQuestService.acceptFromTeam(member, questId);
        }
    }

    public static boolean canParticipateInQuest(ServerPlayer player, QuestSpec quest) {
        return quest != null && ChronicleEngineConditions.matchesPlayerPersistedConditions(player, quest.unlockConditions());
    }

    public static void propagateObjective(ServerPlayer source, String type, String targetId, int amount) {
        for (ServerPlayer member : onlineTeamMembersForQuestSync(source)) {
            ChronicleEngineQuestService.notifyObjectiveFromTeam(member, type, targetId, amount);
        }
    }

    public static void propagateObjectiveForQuest(ServerPlayer source, String questId, String phaseId, String type, String targetId, int amount) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !quest.teamSync() || !canParticipateInQuest(source, quest)) {
            return;
        }
        for (ServerPlayer member : onlineTeamMembersForQuestSync(source)) {
            ChronicleEngineQuestService.notifyObjectiveForQuestFromTeam(member, questId, phaseId, type, targetId, amount);
        }
    }

    public static void propagateAdvancement(ServerPlayer source, String advancementId) {
        for (ServerPlayer member : onlineTeamMembersForQuestSync(source)) {
            ChronicleEngineQuestService.notifyAdvancementFromTeam(member, advancementId);
        }
    }

    public static void propagateAdvancementForQuest(ServerPlayer source, String questId, String phaseId, String advancementId) {
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (quest == null || !quest.teamSync() || !canParticipateInQuest(source, quest)) {
            return;
        }
        for (ServerPlayer member : onlineTeamMembersForQuestSync(source)) {
            ChronicleEngineQuestService.notifyAdvancementForQuestFromTeam(member, questId, phaseId, advancementId);
        }
    }

    /**
     * Publishes one team quest after its normal reward and transition logic has run.
     * The shared snapshot repairs online members that missed the original event.
     */
    public static void publishQuestState(ServerPlayer source, String questId) {
        MinecraftServer server = source.getServer();
        QuestSpec quest = ChronicleEngineData.quest(questId);
        if (server == null || quest == null || !quest.teamSync() || !canParticipateInQuest(source, quest)) {
            return;
        }
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        Set<ServerPlayer> changedPlayers = new LinkedHashSet<>();
        for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
            if (team.members.contains(source.getUUID())) {
                reconcileQuest(data, team, quest, server, source.getUUID(), changedPlayers);
            }
        }
        refreshQuestUi(changedPlayers);
    }

    /** Retry on the server END tick, after rewards and nested objective callbacks settle. */
    public static void flushPendingQuestStates(MinecraftServer server) {
        Set<PlayerQuest> pending = PENDING_QUESTS.remove(server);
        if (pending == null || pending.isEmpty()) return;
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        Set<ServerPlayer> changedPlayers = new LinkedHashSet<>();
        for (PlayerQuest entry : pending) {
            QuestSpec quest = ChronicleEngineData.quest(entry.questId());
            if (quest == null || !quest.teamSync()) continue;
            for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
                if (team.members.contains(entry.playerId())) {
                    reconcileQuest(data, team, quest, server, entry.playerId(), changedPlayers);
                }
            }
        }
        refreshQuestUi(changedPlayers);
    }

    /** Reconciles persistent team quest snapshots after login or dimension travel. */
    public static void synchronizePlayer(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        Set<ServerPlayer> changedPlayers = new LinkedHashSet<>();
        for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
            if (team.members.contains(player.getUUID())) {
                reconcileTeam(data, team, server, changedPlayers);
            }
        }
        ChronicleEngineQuestService.resumeCompletedPhases(player);
        refreshQuestUi(changedPlayers);
        // The client world is rebuilt during dimension travel, so resend even when
        // the persistent quest state itself did not need repairing.
        ChronicleEngineQuestService.syncMarkers(player);
        ChronicleEngineQuestService.syncTracker(player);
    }

    private static void synchronizeTeam(ChronicleEngineTeamSavedData data, ChronicleEngineTeamSavedData.Team team, MinecraftServer server) {
        Set<ServerPlayer> changedPlayers = new LinkedHashSet<>();
        reconcileTeam(data, team, server, changedPlayers);
        refreshQuestUi(changedPlayers);
    }

    private static void reconcileTeam(
            ChronicleEngineTeamSavedData data,
            ChronicleEngineTeamSavedData.Team team,
            MinecraftServer server,
            Set<ServerPlayer> changedPlayers
    ) {
        for (QuestSpec quest : ChronicleEngineData.quests()) {
            if (quest.teamSync()) {
                reconcileQuest(data, team, quest, server, null, changedPlayers);
            }
        }
    }

    private static void reconcileQuest(
            ChronicleEngineTeamSavedData data,
            ChronicleEngineTeamSavedData.Team team,
            QuestSpec quest,
            MinecraftServer server,
            UUID sourceHint,
            Set<ServerPlayer> changedPlayers
    ) {
        // A reward can synchronously publish another player's state before this
        // player's transition has committed. Never snapshot or overwrite that
        // intermediate cursor, even when a different teammate is the publisher.
        for (UUID memberId : team.members) {
            ServerPlayer member = server.getPlayerList().getPlayer(memberId);
            if (member != null && ChronicleEngineQuestService.isTransitioning(member, quest.id())) {
                PENDING_QUESTS.computeIfAbsent(server, ignored -> new LinkedHashSet<>())
                        .add(new PlayerQuest(sourceHint == null ? memberId : sourceHint, quest.id()));
                return;
            }
        }
        ChronicleEngineTeamSavedData.SyncedQuest previous = team.syncedQuests.get(quest.id());
        CompoundTag mergedState = previous == null ? null
                : ChronicleEngineQuestStateMerge.merge(quest, null, previous.state);
        CompoundTag mergedFlags = previous == null ? new CompoundTag() : previous.flags.copy();
        UUID snapshotSource = previous == null ? sourceHint : previous.source;

        // The first explicit publisher establishes a branch only when no shared
        // snapshot exists. An established branch wins an incomparable tie.
        Set<UUID> orderedMembers = new LinkedHashSet<>();
        if (previous == null && sourceHint != null && team.members.contains(sourceHint)) orderedMembers.add(sourceHint);
        orderedMembers.addAll(team.members);
        for (UUID memberId : orderedMembers) {
            ServerPlayer member = server.getPlayerList().getPlayer(memberId);
            if (member == null || !canParticipateInQuest(member, quest)) {
                continue;
            }
            CompoundTag quests = ChronicleEnginePlayerData.quests(member);
            if (quests.contains(quest.id())) {
                CompoundTag candidate = quests.getCompound(quest.id());
                if (ChronicleEngineQuestStateMerge.meaningful(candidate)) {
                    CompoundTag selected = ChronicleEngineQuestStateMerge.merge(quest, mergedState, candidate);
                    if (mergedState == null || !selected.equals(mergedState)) {
                        mergedState = selected;
                        snapshotSource = memberId;
                    }
                }
            }
            mergeFlags(mergedFlags, collectQuestFlags(member, quest));
        }

        if (!ChronicleEngineQuestStateMerge.meaningful(mergedState)) {
            return;
        }

        boolean snapshotChanged = previous == null
                || !previous.state.equals(mergedState)
                || !previous.flags.equals(mergedFlags);
        ChronicleEngineTeamSavedData.SyncedQuest snapshot = previous;
        if (snapshotChanged) {
            long revision = ++team.nextQuestRevision;
            snapshot = new ChronicleEngineTeamSavedData.SyncedQuest(revision, snapshotSource, mergedState, mergedFlags);
            team.syncedQuests.put(quest.id(), snapshot);
            data.setDirty();
        }

        for (UUID memberId : team.members) {
            ServerPlayer member = server.getPlayerList().getPlayer(memberId);
            if (member != null && canParticipateInQuest(member, quest) && applySnapshot(member, quest.id(), snapshot)) {
                changedPlayers.add(member);
            }
        }
    }

    private static boolean applySnapshot(ServerPlayer player, String questId, ChronicleEngineTeamSavedData.SyncedQuest snapshot) {
        if (ChronicleEngineQuestService.isTransitioning(player, questId)) {
            PENDING_QUESTS.computeIfAbsent(player.getServer(), ignored -> new LinkedHashSet<>())
                    .add(new PlayerQuest(player.getUUID(), questId));
            return false;
        }
        CompoundTag quests = ChronicleEnginePlayerData.quests(player);
        CompoundTag local = quests.contains(questId) ? quests.getCompound(questId) : null;
        CompoundTag received = ChronicleEngineQuestStateMerge.forRecipient(local, snapshot.state);
        boolean changed = local == null || !local.equals(received);
        if (changed) {
            ChronicleEnginePlayerData.setQuestState(player, questId, received);
        }
        for (String flag : snapshot.flags.getAllKeys()) {
            if (snapshot.flags.getBoolean(flag) && !ChronicleEnginePlayerData.hasFlag(player, flag)) {
                ChronicleEnginePlayerData.setFlag(player, flag);
                changed = true;
            }
        }
        return changed;
    }

    private static CompoundTag collectQuestFlags(ServerPlayer player, QuestSpec quest) {
        CompoundTag flags = new CompoundTag();
        for (String flag : questFlags(quest)) {
            if (ChronicleEnginePlayerData.hasFlag(player, flag)) {
                flags.putBoolean(flag, true);
            }
        }
        return flags;
    }

    private static Set<String> questFlags(QuestSpec quest) {
        Set<String> result = new LinkedHashSet<>();
        result.addAll(quest.flagsToSetOnAccept());
        result.addAll(quest.flagsToSetOnComplete());
        for (QuestSpec.Phase phase : quest.phases().values()) {
            result.addAll(phase.flagsToSetOnEnter());
            result.addAll(phase.flagsToSetOnComplete());
        }
        result.removeIf(String::isBlank);
        return result;
    }

    private static void mergeFlags(CompoundTag target, CompoundTag source) {
        for (String key : source.getAllKeys()) {
            if (source.getBoolean(key)) {
                target.putBoolean(key, true);
            }
        }
    }

    private static void refreshQuestUi(Set<ServerPlayer> players) {
        for (ServerPlayer player : players) {
            ChronicleEngineQuestService.syncMarkers(player);
            ChronicleEngineQuestService.syncTracker(player);
        }
    }

    private static void createTeam(ServerPlayer player, ChronicleEngineTeamSavedData data) {
        int max = ChronicleEngineConfig.maxOwnedTeams();
        if (max <= 0 || ownedTeams(data, player.getUUID()) >= max) {
            player.displayClientMessage(Component.translatable("message.chronicle_engine.team.create_limit", max).withStyle(ChatFormatting.RED), false);
            return;
        }
        int index = ownedTeams(data, player.getUUID()) + 1;
        String name = player.getGameProfile().getName() + "'s Team " + index;
        ChronicleEngineTeamSavedData.Team team = new ChronicleEngineTeamSavedData.Team(UUID.randomUUID(), name, player.getUUID());
        data.teams().put(team.id, team);
        data.remember(player.getUUID(), player.getGameProfile().getName());
        data.setDirty();
    }

    private static boolean requestJoin(ServerPlayer player, ChronicleEngineTeamSavedData data, ChronicleEngineTeamSavedData.Team team, boolean serverAdmin) {
        UUID playerId = player.getUUID();
        if (team.blacklist.contains(playerId) && !serverAdmin) {
            player.displayClientMessage(Component.translatable("message.chronicle_engine.team.blacklisted").withStyle(ChatFormatting.RED), false);
            return false;
        }
        boolean joined = false;
        if (serverAdmin) {
            joined = team.members.add(playerId);
            team.pending.remove(playerId);
        } else if (!team.members.contains(playerId)) {
            team.pending.add(playerId);
        }
        data.remember(playerId, player.getGameProfile().getName());
        data.setDirty();
        return joined;
    }

    public static List<ServerPlayer> onlineTeamMembersForQuestSync(ServerPlayer source) {
        MinecraftServer server = source.getServer();
        ChronicleEngineTeamSavedData data = ChronicleEngineTeamSavedData.get(server);
        UUID sourceId = source.getUUID();
        Set<UUID> ids = new LinkedHashSet<>();
        for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
            if (team.members.contains(sourceId)) {
                ids.addAll(team.members);
            }
        }
        ids.remove(sourceId);
        List<ServerPlayer> players = new ArrayList<>();
        for (UUID id : ids) {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) {
                players.add(player);
            }
        }
        return players;
    }

    private static boolean canManage(ChronicleEngineTeamSavedData.Team team, UUID player, boolean serverAdmin) {
        return serverAdmin || team.owner.equals(player) || team.admins.contains(player);
    }

    private static int ownedTeams(ChronicleEngineTeamSavedData data, UUID owner) {
        int count = 0;
        for (ChronicleEngineTeamSavedData.Team team : data.teams().values()) {
            if (team.owner.equals(owner)) {
                count++;
            }
        }
        return count;
    }

    private static boolean isServerAdmin(ServerPlayer player) {
        return player.hasPermissions(2);
    }

    private static void rememberOnlinePlayers(ChronicleEngineTeamSavedData data, MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            data.remember(player.getUUID(), player.getGameProfile().getName());
        }
    }

    private static List<ChronicleEngineTeamSavedData.Team> sortedTeams(ChronicleEngineTeamSavedData data) {
        return data.teams().values().stream()
                .sorted(Comparator.comparing(team -> team.name.toLowerCase()))
                .toList();
    }

    private static List<ChronicleEngineNetwork.TeamMemberLine> onlinePlayers(ChronicleEngineTeamSavedData data, MinecraftServer server) {
        List<ChronicleEngineNetwork.TeamMemberLine> result = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            result.add(new ChronicleEngineNetwork.TeamMemberLine(player.getUUID().toString(), player.getGameProfile().getName(), true));
            data.remember(player.getUUID(), player.getGameProfile().getName());
        }
        result.sort(Comparator.comparing(ChronicleEngineNetwork.TeamMemberLine::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static List<ChronicleEngineNetwork.TeamMemberLine> members(ChronicleEngineTeamSavedData data, MinecraftServer server, Set<UUID> ids) {
        List<ChronicleEngineNetwork.TeamMemberLine> result = new ArrayList<>();
        for (UUID id : ids) {
            result.add(new ChronicleEngineNetwork.TeamMemberLine(id.toString(), name(data, id), server.getPlayerList().getPlayer(id) != null));
        }
        result.sort(Comparator.comparing(ChronicleEngineNetwork.TeamMemberLine::name, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static List<ChronicleEngineNetwork.TeamRequestLine> requests(ChronicleEngineTeamSavedData data, ChronicleEngineTeamSavedData.Team team) {
        List<ChronicleEngineNetwork.TeamRequestLine> result = new ArrayList<>();
        for (UUID id : team.pending) {
            result.add(new ChronicleEngineNetwork.TeamRequestLine(team.id.toString(), team.name, id.toString(), name(data, id)));
        }
        result.sort(Comparator.comparing(ChronicleEngineNetwork.TeamRequestLine::playerName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static String name(ChronicleEngineTeamSavedData data, UUID id) {
        return data.knownNames().getOrDefault(id, id.toString().substring(0, 8));
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
