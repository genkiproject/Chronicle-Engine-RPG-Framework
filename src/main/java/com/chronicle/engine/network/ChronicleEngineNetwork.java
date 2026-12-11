package com.chronicle.engine.network;

import com.chronicle.engine.data.ChronicleEngineData;
import com.chronicle.engine.data.QuestGroupSpec.Placement;
import com.chronicle.engine.ChronicleEngine;
import com.chronicle.engine.ChronicleEngineDialogueService;
import com.chronicle.engine.ChronicleEngineEditorService;
import com.chronicle.engine.ChronicleEngineNpcFocusService;
import com.chronicle.engine.ChronicleEngineQuestService;
import com.chronicle.engine.ChronicleEngineShopService;
import com.chronicle.engine.ChronicleEngineTeamService;
import com.chronicle.engine.ChronicleEngineWalletService;
import com.chronicle.engine.client.ChronicleEngineClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class ChronicleEngineNetwork {
    private static final String PROTOCOL = "13";
    private static int nextId = 0;
    private static long clientDialogueSessionId;

    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(ChronicleEngine.id("main"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(PROTOCOL::equals)
            .serverAcceptedVersions(PROTOCOL::equals)
            .simpleChannel();

    private ChronicleEngineNetwork() {
    }

    public static void register() {
        CHANNEL.registerMessage(nextId++, OpenDialoguePacket.class, OpenDialoguePacket::encode, OpenDialoguePacket::decode, OpenDialoguePacket::handle);
        CHANNEL.registerMessage(nextId++, ChooseDialoguePacket.class, ChooseDialoguePacket::encode, ChooseDialoguePacket::decode, ChooseDialoguePacket::handle);
        CHANNEL.registerMessage(nextId++, OpenShopPacket.class, OpenShopPacket::encode, OpenShopPacket::decode, OpenShopPacket::handle);
        CHANNEL.registerMessage(nextId++, BuyShopPacket.class, BuyShopPacket::encode, BuyShopPacket::decode, BuyShopPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenJournalPacket.class, OpenJournalPacket::encode, OpenJournalPacket::decode, OpenJournalPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenJournalRequestPacket.class, OpenJournalRequestPacket::encode, OpenJournalRequestPacket::decode, OpenJournalRequestPacket::handle);
        CHANNEL.registerMessage(nextId++, OfferQuestPacket.class, OfferQuestPacket::encode, OfferQuestPacket::decode, OfferQuestPacket::handle);
        CHANNEL.registerMessage(nextId++, SyncMarkersPacket.class, SyncMarkersPacket::encode, SyncMarkersPacket::decode, SyncMarkersPacket::handle);
        CHANNEL.registerMessage(nextId++, SyncTrackerPacket.class, SyncTrackerPacket::encode, SyncTrackerPacket::decode, SyncTrackerPacket::handle);
        CHANNEL.registerMessage(nextId++, CloseScreenPacket.class, CloseScreenPacket::encode, CloseScreenPacket::decode, CloseScreenPacket::handle);
        CHANNEL.registerMessage(nextId++, EndDialoguePacket.class, EndDialoguePacket::encode, EndDialoguePacket::decode, EndDialoguePacket::handle);
        CHANNEL.registerMessage(nextId++, ToggleTrackPacket.class, ToggleTrackPacket::encode, ToggleTrackPacket::decode, ToggleTrackPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenWalletPacket.class, OpenWalletPacket::encode, OpenWalletPacket::decode, OpenWalletPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenWalletRequestPacket.class, OpenWalletRequestPacket::encode, OpenWalletRequestPacket::decode, OpenWalletRequestPacket::handle);
        CHANNEL.registerMessage(nextId++, WithdrawWalletPacket.class, WithdrawWalletPacket::encode, WithdrawWalletPacket::decode, WithdrawWalletPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenTeamsPacket.class, OpenTeamsPacket::encode, OpenTeamsPacket::decode, OpenTeamsPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenTeamsRequestPacket.class, OpenTeamsRequestPacket::encode, OpenTeamsRequestPacket::decode, OpenTeamsRequestPacket::handle);
        CHANNEL.registerMessage(nextId++, TeamActionPacket.class, TeamActionPacket::encode, TeamActionPacket::decode, TeamActionPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenEditorPacket.class, OpenEditorPacket::encode, OpenEditorPacket::decode, OpenEditorPacket::handle);
        CHANNEL.registerMessage(nextId++, RequestEditorDocumentPacket.class, RequestEditorDocumentPacket::encode, RequestEditorDocumentPacket::decode, RequestEditorDocumentPacket::handle);
        CHANNEL.registerMessage(nextId++, EditorDocumentPacket.class, EditorDocumentPacket::encode, EditorDocumentPacket::decode, EditorDocumentPacket::handle);
        CHANNEL.registerMessage(nextId++, SaveEditorDocumentPacket.class, SaveEditorDocumentPacket::encode, SaveEditorDocumentPacket::decode, SaveEditorDocumentPacket::handle);
        CHANNEL.registerMessage(nextId++, DeleteEditorDocumentPacket.class, DeleteEditorDocumentPacket::encode, DeleteEditorDocumentPacket::decode, DeleteEditorDocumentPacket::handle);
        CHANNEL.registerMessage(nextId++, EditorStatusPacket.class, EditorStatusPacket::encode, EditorStatusPacket::decode, EditorStatusPacket::handle);
        // Append messages so every existing discriminator and payload stays intact.
        CHANNEL.registerMessage(nextId++, JournalSnapshotPacket.class, JournalSnapshotPacket::encode, JournalSnapshotPacket::decode, JournalSnapshotPacket::handle);
        CHANNEL.registerMessage(nextId++, OpenJournalFromClientRequestPacket.class, OpenJournalFromClientRequestPacket::encode, OpenJournalFromClientRequestPacket::decode, OpenJournalFromClientRequestPacket::handle);
    }

    public static void openDialogue(ServerPlayer player, OpenDialoguePacket packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), ChronicleEngineDialogueService.beginSession(player, packet));
    }

    public static void openDialogue(ServerPlayer player, OpenDialoguePacket packet, Component npcContext) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), ChronicleEngineDialogueService.beginSession(player, packet, npcContext));
    }

    public static void openDialogue(ServerPlayer player, OpenDialoguePacket packet, Component npcContext,
            java.util.Map<String, com.chronicle.engine.ChronicleEngineQuestCursor> questContext) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), ChronicleEngineDialogueService.beginSession(player, packet, npcContext, questContext));
    }

    public static void openShop(ServerPlayer player, OpenShopPacket packet) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void openJournal(ServerPlayer player, OpenJournalPacket packet) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    /** Sends read-only journal data without changing a dialogue session or focus. */
    public static void sendJournalSnapshot(ServerPlayer player, OpenJournalPacket packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new JournalSnapshotPacket(packet));
    }

    public static void openWallet(ServerPlayer player, OpenWalletPacket packet) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void openTeams(ServerPlayer player, OpenTeamsPacket packet) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void openEditor(ServerPlayer player, OpenEditorPacket packet) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void openEditorDocument(ServerPlayer player, EditorDocumentPacket packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void editorStatus(ServerPlayer player, EditorStatusPacket packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    public static void sendMarkers(ServerPlayer player, List<MarkerLine> markers) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncMarkersPacket(markers));
    }

    public static void sendTrackers(ServerPlayer player, List<TrackerQuest> trackers) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncTrackerPacket(trackers));
    }

    public static void closeScreen(ServerPlayer player) {
        ChronicleEngineDialogueService.end(player);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CloseScreenPacket());
    }

    public static void requestJournal() {
        CHANNEL.sendToServer(new OpenJournalRequestPacket());
    }

    /** Intentional UI navigation; requestJournal() remains the read-only refresh ABI. */
    public static void requestJournalOpen() {
        CHANNEL.sendToServer(new OpenJournalFromClientRequestPacket());
    }

    public static void requestWallet() {
        CHANNEL.sendToServer(new OpenWalletRequestPacket());
    }

    public static void requestTeams() {
        CHANNEL.sendToServer(new OpenTeamsRequestPacket());
    }

    public static void requestEditorDocument(String path) {
        CHANNEL.sendToServer(new RequestEditorDocumentPacket(path));
    }

    public static void saveEditorDocument(String path, String content) {
        CHANNEL.sendToServer(new SaveEditorDocumentPacket(path, content));
    }

    public static void deleteEditorDocument(String path) {
        CHANNEL.sendToServer(new DeleteEditorDocumentPacket(path));
    }

    public static void chooseDialogue(String dialogueId, String nodeId, String choiceId) {
        chooseDialogue(dialogueId, nodeId, choiceId, clientDialogueSessionId);
    }

    public static void chooseDialogue(String dialogueId, String nodeId, String choiceId, long sessionId) {
        CHANNEL.sendToServer(new ChooseDialoguePacket(dialogueId, nodeId, choiceId, sessionId));
    }

    public static void buyShopEntry(String shopId, String entryId) {
        CHANNEL.sendToServer(new BuyShopPacket(shopId, entryId));
    }

    public static void offerQuest(String questId) {
        CHANNEL.sendToServer(new OfferQuestPacket(questId));
    }

    public static void toggleTrack(String questId) {
        CHANNEL.sendToServer(new ToggleTrackPacket(questId));
    }

    public static void withdrawWallet(String itemId, long amount) {
        CHANNEL.sendToServer(new WithdrawWalletPacket(itemId, amount));
    }

    public static void teamAction(String action, String teamId, String targetId) {
        CHANNEL.sendToServer(new TeamActionPacket(action, teamId == null ? "" : teamId, targetId == null ? "" : targetId));
    }

    public static void endDialogue() {
        endDialogue(clientDialogueSessionId);
    }

    public static void endDialogue(long sessionId) {
        CHANNEL.sendToServer(new EndDialoguePacket(sessionId));
    }

    private static void writeChoice(FriendlyByteBuf buffer, ChoiceLine choice) {
        buffer.writeUtf(choice.choiceId());
        buffer.writeComponent(choice.text());
    }

    private static ChoiceLine readChoice(FriendlyByteBuf buffer) {
        return new ChoiceLine(buffer.readUtf(), buffer.readComponent());
    }

    private static void writeShopEntry(FriendlyByteBuf buffer, ShopEntryLine entry) {
        buffer.writeUtf(entry.entryId());
        buffer.writeUtf(entry.category());
        buffer.writeComponent(entry.name());
        buffer.writeUtf(entry.costs());
        buffer.writeUtf(entry.rewards());
        writeShopItems(buffer, entry.costItems());
        writeShopItems(buffer, entry.rewardItems());
    }

    private static ShopEntryLine readShopEntry(FriendlyByteBuf buffer) {
        return new ShopEntryLine(buffer.readUtf(), buffer.readUtf(), buffer.readComponent(), buffer.readUtf(), buffer.readUtf(), readShopItems(buffer), readShopItems(buffer));
    }

    private static void writeShopItems(FriendlyByteBuf buffer, List<ShopItemLine> items) {
        buffer.writeVarInt(items.size());
        for (ShopItemLine item : items) {
            buffer.writeUtf(item.itemId());
            buffer.writeVarInt(item.count());
            buffer.writeUtf(item.enchantmentId());
            buffer.writeVarInt(item.enchantmentLevel());
            buffer.writeUtf(item.nbt());
        }
    }

    private static List<ShopItemLine> readShopItems(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        List<ShopItemLine> items = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            items.add(new ShopItemLine(buffer.readUtf(), buffer.readVarInt(), buffer.readUtf(), buffer.readVarInt(), buffer.readUtf()));
        }
        return items;
    }

    private static void writeShopCategory(FriendlyByteBuf buffer, ShopCategoryLine category) {
        buffer.writeUtf(category.categoryId());
        buffer.writeComponent(category.name());
    }

    private static ShopCategoryLine readShopCategory(FriendlyByteBuf buffer) {
        return new ShopCategoryLine(buffer.readUtf(), buffer.readComponent());
    }

    private static void writeWalletLine(FriendlyByteBuf buffer, WalletLine line) {
        buffer.writeUtf(line.currencyId());
        buffer.writeUtf(line.itemId());
        buffer.writeComponent(line.name());
        buffer.writeVarLong(line.amount());
    }

    private static WalletLine readWalletLine(FriendlyByteBuf buffer) {
        return new WalletLine(buffer.readUtf(), buffer.readUtf(), buffer.readComponent(), buffer.readVarLong());
    }

    private static void writeTeamMember(FriendlyByteBuf buffer, TeamMemberLine member) {
        buffer.writeUtf(member.playerId());
        buffer.writeUtf(member.name());
        buffer.writeBoolean(member.online());
    }

    private static TeamMemberLine readTeamMember(FriendlyByteBuf buffer) {
        return new TeamMemberLine(buffer.readUtf(), buffer.readUtf(), buffer.readBoolean());
    }

    private static void writeTeamRequest(FriendlyByteBuf buffer, TeamRequestLine request) {
        buffer.writeUtf(request.teamId());
        buffer.writeUtf(request.teamName());
        buffer.writeUtf(request.playerId());
        buffer.writeUtf(request.playerName());
    }

    private static TeamRequestLine readTeamRequest(FriendlyByteBuf buffer) {
        return new TeamRequestLine(buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readUtf());
    }

    private static void writeTeamMembers(FriendlyByteBuf buffer, List<TeamMemberLine> members) {
        buffer.writeVarInt(members.size());
        for (TeamMemberLine member : members) {
            writeTeamMember(buffer, member);
        }
    }

    private static List<TeamMemberLine> readTeamMembers(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        List<TeamMemberLine> members = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            members.add(readTeamMember(buffer));
        }
        return members;
    }

    private static void writeTeamRequests(FriendlyByteBuf buffer, List<TeamRequestLine> requests) {
        buffer.writeVarInt(requests.size());
        for (TeamRequestLine request : requests) {
            writeTeamRequest(buffer, request);
        }
    }

    private static List<TeamRequestLine> readTeamRequests(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        List<TeamRequestLine> requests = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            requests.add(readTeamRequest(buffer));
        }
        return requests;
    }

    private static void writeTeamLine(FriendlyByteBuf buffer, TeamLine team) {
        buffer.writeUtf(team.teamId());
        buffer.writeUtf(team.name());
        buffer.writeUtf(team.ownerName());
        buffer.writeUtf(team.ownerId());
        buffer.writeBoolean(team.member());
        buffer.writeBoolean(team.owner());
        buffer.writeBoolean(team.admin());
        buffer.writeBoolean(team.canManage());
        buffer.writeBoolean(team.friendlyFire());
        buffer.writeBoolean(team.pendingForMe());
        buffer.writeBoolean(team.blacklisted());
        writeTeamMembers(buffer, team.members());
        writeTeamMembers(buffer, team.admins());
        writeTeamMembers(buffer, team.blacklist());
        writeTeamRequests(buffer, team.requests());
    }

    private static TeamLine readTeamLine(FriendlyByteBuf buffer) {
        return new TeamLine(
                buffer.readUtf(),
                buffer.readUtf(),
                buffer.readUtf(),
                buffer.readUtf(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                readTeamMembers(buffer),
                readTeamMembers(buffer),
                readTeamMembers(buffer),
                readTeamRequests(buffer)
        );
    }

    private static void writeJournalQuest(FriendlyByteBuf buffer, ChronicleEngineQuestService.JournalQuest quest) {
        buffer.writeUtf(quest.questId());
        buffer.writeComponent(quest.title());
        buffer.writeComponent(quest.description());
        buffer.writeBoolean(quest.active());
        buffer.writeBoolean(quest.completed());
        buffer.writeBoolean(quest.tracked());
        buffer.writeUtf(quest.phaseId());
        buffer.writeComponent(quest.phaseTitle());
        buffer.writeComponent(quest.phaseDescription());
        buffer.writeVarInt(quest.objectives().size());
        for (ChronicleEngineQuestService.JournalObjective objective : quest.objectives()) {
            buffer.writeComponent(objective.text());
            buffer.writeVarInt(objective.progress());
            buffer.writeVarInt(objective.required());
            buffer.writeUtf(objective.type());
        }
        buffer.writeVarInt(quest.nodes().size());
        for (ChronicleEngineQuestService.JournalNode node : quest.nodes()) {
            writeJournalNode(buffer, node);
        }
    }

    private static ChronicleEngineQuestService.JournalQuest readJournalQuest(FriendlyByteBuf buffer) {
        String questId = buffer.readUtf();
        Component title = buffer.readComponent();
        Component description = buffer.readComponent();
        boolean active = buffer.readBoolean();
        boolean completed = buffer.readBoolean();
        boolean tracked = buffer.readBoolean();
        String phaseId = buffer.readUtf();
        Component phaseTitle = buffer.readComponent();
        Component phaseDescription = buffer.readComponent();
        int size = buffer.readVarInt();
        List<ChronicleEngineQuestService.JournalObjective> objectives = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            objectives.add(new ChronicleEngineQuestService.JournalObjective(buffer.readComponent(), buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf()));
        }
        int nodeSize = buffer.readVarInt();
        List<ChronicleEngineQuestService.JournalNode> nodes = new ArrayList<>();
        for (int i = 0; i < nodeSize; i++) {
            nodes.add(readJournalNode(buffer));
        }
        return new ChronicleEngineQuestService.JournalQuest(questId, title, description, active, completed, tracked, phaseId, phaseTitle, phaseDescription, objectives, nodes);
    }

    private static void writeJournalNode(FriendlyByteBuf buffer, ChronicleEngineQuestService.JournalNode node) {
        buffer.writeUtf(node.phaseId());
        buffer.writeComponent(node.title());
        buffer.writeComponent(node.description());
        buffer.writeUtf(node.status());
        buffer.writeVarInt(node.objectives().size());
        for (ChronicleEngineQuestService.JournalObjective objective : node.objectives()) {
            buffer.writeComponent(objective.text());
            buffer.writeVarInt(objective.progress());
            buffer.writeVarInt(objective.required());
            buffer.writeUtf(objective.type());
        }
    }

    private static ChronicleEngineQuestService.JournalNode readJournalNode(FriendlyByteBuf buffer) {
        String phaseId = buffer.readUtf();
        Component title = buffer.readComponent();
        Component description = buffer.readComponent();
        String status = buffer.readUtf();
        int size = buffer.readVarInt();
        List<ChronicleEngineQuestService.JournalObjective> objectives = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            objectives.add(new ChronicleEngineQuestService.JournalObjective(buffer.readComponent(), buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf()));
        }
        return new ChronicleEngineQuestService.JournalNode(phaseId, title, description, status, objectives);
    }

    private static void writeMarker(FriendlyByteBuf buffer, MarkerLine marker) {
        buffer.writeUtf(marker.label());
        buffer.writeUtf(marker.dimension());
        buffer.writeVarInt(marker.x());
        buffer.writeVarInt(marker.y());
        buffer.writeVarInt(marker.z());
    }

    private static MarkerLine readMarker(FriendlyByteBuf buffer) {
        return new MarkerLine(buffer.readUtf(), buffer.readUtf(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }

    private static void writeTrackerLine(FriendlyByteBuf buffer, TrackerLine line) {
        buffer.writeComponent(line.text());
        buffer.writeVarInt(line.progress());
        buffer.writeVarInt(line.required());
        buffer.writeUtf(line.type());
    }

    private static TrackerLine readTrackerLine(FriendlyByteBuf buffer) {
        return new TrackerLine(buffer.readComponent(), buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf());
    }

    public record ChoiceLine(String choiceId, Component text) {
    }

    public record ShopItemLine(String itemId, int count, String enchantmentId, int enchantmentLevel, String nbt) {
    }

    public record ShopEntryLine(String entryId, String category, Component name, String costs, String rewards, List<ShopItemLine> costItems, List<ShopItemLine> rewardItems) {
    }

    public record ShopCategoryLine(String categoryId, Component name) {
    }

    public record WalletLine(String currencyId, String itemId, Component name, long amount) {
    }

    public record TeamMemberLine(String playerId, String name, boolean online) {
    }

    public record TeamRequestLine(String teamId, String teamName, String playerId, String playerName) {
    }

    public record TeamLine(String teamId, String name, String ownerName, String ownerId, boolean member, boolean owner, boolean admin, boolean canManage, boolean friendlyFire, boolean pendingForMe, boolean blacklisted, List<TeamMemberLine> members, List<TeamMemberLine> admins, List<TeamMemberLine> blacklist, List<TeamRequestLine> requests) {
    }

    public record MarkerLine(String label, String dimension, int x, int y, int z) {
    }

    public record TrackerLine(Component text, int progress, int required, String type) {
    }

    public record TrackerQuest(boolean visible, Component questTitle, Component phaseTitle, Component description, List<TrackerLine> objectives) {
        public static TrackerQuest hidden() {
            return new TrackerQuest(false, Component.empty(), Component.empty(), Component.empty(), List.of());
        }
    }

    public record EditorFileLine(String path, String kind, String id, String title, long modified) {
    }

    public record OpenTeamsPacket(List<TeamLine> teams, List<TeamMemberLine> onlinePlayers, List<TeamRequestLine> notifications, boolean serverAdmin, int ownedTeams, int maxOwnedTeams) {
        public static void encode(OpenTeamsPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.teams.size());
            for (TeamLine team : packet.teams) {
                writeTeamLine(buffer, team);
            }
            writeTeamMembers(buffer, packet.onlinePlayers);
            writeTeamRequests(buffer, packet.notifications);
            buffer.writeBoolean(packet.serverAdmin);
            buffer.writeVarInt(packet.ownedTeams);
            buffer.writeVarInt(packet.maxOwnedTeams);
        }

        public static OpenTeamsPacket decode(FriendlyByteBuf buffer) {
            int teamSize = buffer.readVarInt();
            List<TeamLine> teams = new ArrayList<>();
            for (int i = 0; i < teamSize; i++) {
                teams.add(readTeamLine(buffer));
            }
            return new OpenTeamsPacket(
                    teams,
                    readTeamMembers(buffer),
                    readTeamRequests(buffer),
                    buffer.readBoolean(),
                    buffer.readVarInt(),
                    buffer.readVarInt()
            );
        }

        public static void handle(OpenTeamsPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openTeams(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record OpenDialoguePacket(String dialogueId, String nodeId, Component npcName, Component text, boolean allowEscClose, List<ChoiceLine> choices, long sessionId) {
        public OpenDialoguePacket(String dialogueId, String nodeId, Component npcName, Component text, boolean allowEscClose, List<ChoiceLine> choices) {
            this(dialogueId, nodeId, npcName, text, allowEscClose, choices, 0L);
        }

        public static void encode(OpenDialoguePacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.dialogueId);
            buffer.writeUtf(packet.nodeId);
            buffer.writeComponent(packet.npcName);
            buffer.writeComponent(packet.text);
            buffer.writeBoolean(packet.allowEscClose);
            buffer.writeVarInt(packet.choices.size());
            for (ChoiceLine choice : packet.choices) {
                writeChoice(buffer, choice);
            }
            buffer.writeLong(packet.sessionId);
        }

        public static OpenDialoguePacket decode(FriendlyByteBuf buffer) {
            String dialogueId = buffer.readUtf();
            String nodeId = buffer.readUtf();
            Component npcName = buffer.readComponent();
            Component text = buffer.readComponent();
            boolean allowEscClose = buffer.readBoolean();
            int size = buffer.readVarInt();
            List<ChoiceLine> choices = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                choices.add(readChoice(buffer));
            }
            return new OpenDialoguePacket(dialogueId, nodeId, npcName, text, allowEscClose, choices, buffer.readLong());
        }

        public static void handle(OpenDialoguePacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                clientDialogueSessionId = packet.sessionId();
                ChronicleEngineClient.openDialogue(packet);
            }));
            context.get().setPacketHandled(true);
        }
    }

    public record ChooseDialoguePacket(String dialogueId, String nodeId, String choiceId, long sessionId) {
        public ChooseDialoguePacket(String dialogueId, String nodeId, String choiceId) {
            this(dialogueId, nodeId, choiceId, clientDialogueSessionId);
        }

        public static void encode(ChooseDialoguePacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.dialogueId);
            buffer.writeUtf(packet.nodeId);
            buffer.writeUtf(packet.choiceId);
            buffer.writeLong(packet.sessionId);
        }

        public static ChooseDialoguePacket decode(FriendlyByteBuf buffer) {
            return new ChooseDialoguePacket(buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readLong());
        }

        public static void handle(ChooseDialoguePacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineDialogueService.choose(player, packet.dialogueId, packet.nodeId, packet.choiceId, packet.sessionId);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record OpenShopPacket(String shopId, Component title, List<ShopCategoryLine> categories, List<ShopEntryLine> entries, List<WalletLine> wallet) {
        public static void encode(OpenShopPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.shopId);
            buffer.writeComponent(packet.title);
            buffer.writeVarInt(packet.categories.size());
            for (ShopCategoryLine category : packet.categories) {
                writeShopCategory(buffer, category);
            }
            buffer.writeVarInt(packet.entries.size());
            for (ShopEntryLine entry : packet.entries) {
                writeShopEntry(buffer, entry);
            }
            buffer.writeVarInt(packet.wallet.size());
            for (WalletLine line : packet.wallet) {
                writeWalletLine(buffer, line);
            }
        }

        public static OpenShopPacket decode(FriendlyByteBuf buffer) {
            String shopId = buffer.readUtf();
            Component title = buffer.readComponent();
            int categorySize = buffer.readVarInt();
            List<ShopCategoryLine> categories = new ArrayList<>();
            for (int i = 0; i < categorySize; i++) {
                categories.add(readShopCategory(buffer));
            }
            int size = buffer.readVarInt();
            List<ShopEntryLine> entries = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                entries.add(readShopEntry(buffer));
            }
            int walletSize = buffer.readVarInt();
            List<WalletLine> wallet = new ArrayList<>();
            for (int i = 0; i < walletSize; i++) {
                wallet.add(readWalletLine(buffer));
            }
            return new OpenShopPacket(shopId, title, categories, entries, wallet);
        }

        public static void handle(OpenShopPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openShop(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record BuyShopPacket(String shopId, String entryId) {
        public static void encode(BuyShopPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.shopId);
            buffer.writeUtf(packet.entryId);
        }

        public static BuyShopPacket decode(FriendlyByteBuf buffer) {
            return new BuyShopPacket(buffer.readUtf(), buffer.readUtf());
        }

        public static void handle(BuyShopPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineShopService.buy(player, packet.shopId, packet.entryId);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record OpenJournalPacket(List<ChronicleEngineQuestService.JournalQuest> quests,
                                    java.util.Map<String, Placement> paths) {
        public OpenJournalPacket(List<ChronicleEngineQuestService.JournalQuest> quests) {
            this(quests, quests.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    ChronicleEngineQuestService.JournalQuest::questId, quest -> ChronicleEngineData.placement(quest.questId()))));
        }

        public static void encode(OpenJournalPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.quests.size());
            for (ChronicleEngineQuestService.JournalQuest quest : packet.quests) {
                writeJournalQuest(buffer, quest);
                packet.paths.get(quest.questId()).write(buffer);
            }
        }

        public static OpenJournalPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            List<ChronicleEngineQuestService.JournalQuest> quests = new ArrayList<>();
            java.util.Map<String, Placement> paths = new java.util.HashMap<>();
            for (int i = 0; i < size; i++) {
                var quest = readJournalQuest(buffer);
                quests.add(quest);
                paths.put(quest.questId(), Placement.read(buffer));
            }
            return new OpenJournalPacket(quests, paths);
        }

        public static void handle(OpenJournalPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openJournal(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record OpenJournalRequestPacket() {
        public static void encode(OpenJournalRequestPacket packet, FriendlyByteBuf buffer) {
        }

        public static OpenJournalRequestPacket decode(FriendlyByteBuf buffer) {
            return new OpenJournalRequestPacket();
        }

        public static void handle(OpenJournalRequestPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineNetwork.sendJournalSnapshot(player, new OpenJournalPacket(ChronicleEngineQuestService.journal(player)));
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    /** The original journal payload, delivered without screen-opening authority. */
    public record JournalSnapshotPacket(OpenJournalPacket snapshot) {
        public static void encode(JournalSnapshotPacket packet, FriendlyByteBuf buffer) {
            OpenJournalPacket.encode(packet.snapshot, buffer);
        }

        public static JournalSnapshotPacket decode(FriendlyByteBuf buffer) {
            return new JournalSnapshotPacket(OpenJournalPacket.decode(buffer));
        }

        public static void handle(JournalSnapshotPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> ChronicleEngineClient.receiveJournalSnapshot(packet.snapshot)));
            context.get().setPacketHandled(true);
        }
    }

    public record OpenJournalFromClientRequestPacket() {
        public static void encode(OpenJournalFromClientRequestPacket packet, FriendlyByteBuf buffer) {
        }

        public static OpenJournalFromClientRequestPacket decode(FriendlyByteBuf buffer) {
            return new OpenJournalFromClientRequestPacket();
        }

        public static void handle(OpenJournalFromClientRequestPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineNetwork.openJournal(player, new OpenJournalPacket(ChronicleEngineQuestService.journal(player)));
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record OpenWalletPacket(List<WalletLine> wallet) {
        public static void encode(OpenWalletPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.wallet.size());
            for (WalletLine line : packet.wallet) {
                writeWalletLine(buffer, line);
            }
        }

        public static OpenWalletPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            List<WalletLine> wallet = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                wallet.add(readWalletLine(buffer));
            }
            return new OpenWalletPacket(wallet);
        }

        public static void handle(OpenWalletPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openWallet(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record OpenWalletRequestPacket() {
        public static void encode(OpenWalletRequestPacket packet, FriendlyByteBuf buffer) {
        }

        public static OpenWalletRequestPacket decode(FriendlyByteBuf buffer) {
            return new OpenWalletRequestPacket();
        }

        public static void handle(OpenWalletRequestPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineWalletService.openWallet(player);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record WithdrawWalletPacket(String itemId, long amount) {
        public static void encode(WithdrawWalletPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.itemId);
            buffer.writeVarLong(packet.amount);
        }

        public static WithdrawWalletPacket decode(FriendlyByteBuf buffer) {
            return new WithdrawWalletPacket(buffer.readUtf(), buffer.readVarLong());
        }

        public static void handle(WithdrawWalletPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineWalletService.withdraw(player, packet.itemId, packet.amount);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record OpenTeamsRequestPacket() {
        public static void encode(OpenTeamsRequestPacket packet, FriendlyByteBuf buffer) {
        }

        public static OpenTeamsRequestPacket decode(FriendlyByteBuf buffer) {
            return new OpenTeamsRequestPacket();
        }

        public static void handle(OpenTeamsRequestPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineTeamService.open(player);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record TeamActionPacket(String action, String teamId, String targetId) {
        public static void encode(TeamActionPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.action);
            buffer.writeUtf(packet.teamId);
            buffer.writeUtf(packet.targetId);
        }

        public static TeamActionPacket decode(FriendlyByteBuf buffer) {
            return new TeamActionPacket(buffer.readUtf(), buffer.readUtf(), buffer.readUtf());
        }

        public static void handle(TeamActionPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineTeamService.handleAction(player, packet.action, packet.teamId, packet.targetId);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record OfferQuestPacket(String questId) {
        public static void encode(OfferQuestPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.questId);
        }

        public static OfferQuestPacket decode(FriendlyByteBuf buffer) {
            return new OfferQuestPacket(buffer.readUtf());
        }

        public static void handle(OfferQuestPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineQuestService.offer(player, packet.questId);
                    ChronicleEngineNetwork.sendJournalSnapshot(player, new OpenJournalPacket(ChronicleEngineQuestService.journal(player)));
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record SyncMarkersPacket(List<MarkerLine> markers) {
        public static void encode(SyncMarkersPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.markers.size());
            for (MarkerLine marker : packet.markers) {
                writeMarker(buffer, marker);
            }
        }

        public static SyncMarkersPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            List<MarkerLine> markers = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                markers.add(readMarker(buffer));
            }
            return new SyncMarkersPacket(markers);
        }

        public static void handle(SyncMarkersPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.setMarkers(packet.markers)));
            context.get().setPacketHandled(true);
        }
    }

    public record SyncTrackerPacket(List<TrackerQuest> trackers) {
        public static void encode(SyncTrackerPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.trackers.size());
            for (TrackerQuest tracker : packet.trackers) {
                buffer.writeBoolean(tracker.visible());
                buffer.writeComponent(tracker.questTitle());
                buffer.writeComponent(tracker.phaseTitle());
                buffer.writeComponent(tracker.description());
                buffer.writeVarInt(tracker.objectives().size());
                for (TrackerLine line : tracker.objectives()) {
                    writeTrackerLine(buffer, line);
                }
            }
        }

        public static SyncTrackerPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            List<TrackerQuest> trackers = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                boolean visible = buffer.readBoolean();
                Component questTitle = buffer.readComponent();
                Component phaseTitle = buffer.readComponent();
                Component description = buffer.readComponent();
                int objectiveSize = buffer.readVarInt();
                List<TrackerLine> objectives = new ArrayList<>();
                for (int objectiveIndex = 0; objectiveIndex < objectiveSize; objectiveIndex++) {
                    objectives.add(readTrackerLine(buffer));
                }
                trackers.add(new TrackerQuest(visible, questTitle, phaseTitle, description, objectives));
            }
            return new SyncTrackerPacket(trackers);
        }

        public static void handle(SyncTrackerPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.setTrackers(packet.trackers)));
            context.get().setPacketHandled(true);
        }
    }

    public record ToggleTrackPacket(String questId) {
        public static void encode(ToggleTrackPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.questId);
        }

        public static ToggleTrackPacket decode(FriendlyByteBuf buffer) {
            return new ToggleTrackPacket(buffer.readUtf());
        }

        public static void handle(ToggleTrackPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineQuestService.toggleTracking(player, packet.questId);
                    ChronicleEngineNetwork.sendJournalSnapshot(player, new OpenJournalPacket(ChronicleEngineQuestService.journal(player)));
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record CloseScreenPacket() {
        public static void encode(CloseScreenPacket packet, FriendlyByteBuf buffer) {
        }

        public static CloseScreenPacket decode(FriendlyByteBuf buffer) {
            return new CloseScreenPacket();
        }

        public static void handle(CloseScreenPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> ChronicleEngineClient::closeScreen));
            context.get().setPacketHandled(true);
        }
    }

    public record EndDialoguePacket(long sessionId) {
        public EndDialoguePacket() {
            this(clientDialogueSessionId);
        }

        public static void encode(EndDialoguePacket packet, FriendlyByteBuf buffer) {
            buffer.writeLong(packet.sessionId);
        }

        public static EndDialoguePacket decode(FriendlyByteBuf buffer) {
            return new EndDialoguePacket(buffer.readLong());
        }

        public static void handle(EndDialoguePacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineDialogueService.end(player, packet.sessionId);
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record QuestChoice(String id, Component title, String owner, Component groupName) {}

    public record OpenEditorPacket(List<EditorFileLine> files, List<QuestChoice> catalog) {
        public OpenEditorPacket(List<EditorFileLine> files) {
            this(files, ChronicleEngineData.quests().stream().map(q -> {
                Placement path = ChronicleEngineData.placement(q.id());
                String owner = path.group().startsWith("group/") ? path.group().substring(6) : "";
                return new QuestChoice(q.id(), q.displayName().component(), owner, path.title());
            }).toList());
        }

        public static void encode(OpenEditorPacket packet, FriendlyByteBuf buffer) {
            buffer.writeVarInt(packet.files.size());
            for (EditorFileLine file : packet.files) {
                buffer.writeUtf(file.path());
                buffer.writeUtf(file.kind());
                buffer.writeUtf(file.id());
                buffer.writeUtf(file.title());
                buffer.writeLong(file.modified());
            }
            buffer.writeVarInt(packet.catalog.size());
            for (var choice : packet.catalog) {
                buffer.writeUtf(choice.id()).writeComponent(choice.title());
                buffer.writeUtf(choice.owner()).writeComponent(choice.groupName());
            }
        }

        public static OpenEditorPacket decode(FriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            List<EditorFileLine> files = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                files.add(new EditorFileLine(buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readUtf(), buffer.readLong()));
            }
            int count = buffer.readVarInt();
            List<QuestChoice> catalog = new ArrayList<>();
            for (int i = 0; i < count; i++)
                catalog.add(new QuestChoice(buffer.readUtf(), buffer.readComponent(), buffer.readUtf(), buffer.readComponent()));
            return new OpenEditorPacket(files, catalog);
        }

        public static void handle(OpenEditorPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openEditor(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record RequestEditorDocumentPacket(String path) {
        public static void encode(RequestEditorDocumentPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.path());
        }

        public static RequestEditorDocumentPacket decode(FriendlyByteBuf buffer) {
            return new RequestEditorDocumentPacket(buffer.readUtf());
        }

        public static void handle(RequestEditorDocumentPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineEditorService.sendDocument(player, packet.path());
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record EditorDocumentPacket(String path, String content) {
        public static void encode(EditorDocumentPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.path());
            buffer.writeUtf(packet.content(), ChronicleEngineEditorService.MAX_DOCUMENT_LENGTH);
        }

        public static EditorDocumentPacket decode(FriendlyByteBuf buffer) {
            return new EditorDocumentPacket(buffer.readUtf(), buffer.readUtf(ChronicleEngineEditorService.MAX_DOCUMENT_LENGTH));
        }

        public static void handle(EditorDocumentPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.openEditorDocument(packet)));
            context.get().setPacketHandled(true);
        }
    }

    public record SaveEditorDocumentPacket(String path, String content) {
        public static void encode(SaveEditorDocumentPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.path());
            buffer.writeUtf(packet.content(), ChronicleEngineEditorService.MAX_DOCUMENT_LENGTH);
        }

        public static SaveEditorDocumentPacket decode(FriendlyByteBuf buffer) {
            return new SaveEditorDocumentPacket(buffer.readUtf(), buffer.readUtf(ChronicleEngineEditorService.MAX_DOCUMENT_LENGTH));
        }

        public static void handle(SaveEditorDocumentPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineEditorService.saveDocument(player, packet.path(), packet.content());
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record DeleteEditorDocumentPacket(String path) {
        public static void encode(DeleteEditorDocumentPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUtf(packet.path());
        }

        public static DeleteEditorDocumentPacket decode(FriendlyByteBuf buffer) {
            return new DeleteEditorDocumentPacket(buffer.readUtf());
        }

        public static void handle(DeleteEditorDocumentPacket packet, Supplier<NetworkEvent.Context> context) {
            ServerPlayer player = context.get().getSender();
            context.get().enqueueWork(() -> {
                if (player != null) {
                    ChronicleEngineEditorService.deleteDocument(player, packet.path());
                }
            });
            context.get().setPacketHandled(true);
        }
    }

    public record EditorStatusPacket(boolean success, Component message) {
        public static void encode(EditorStatusPacket packet, FriendlyByteBuf buffer) {
            buffer.writeBoolean(packet.success());
            buffer.writeComponent(packet.message());
        }

        public static EditorStatusPacket decode(FriendlyByteBuf buffer) {
            return new EditorStatusPacket(buffer.readBoolean(), buffer.readComponent());
        }

        public static void handle(EditorStatusPacket packet, Supplier<NetworkEvent.Context> context) {
            context.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ChronicleEngineClient.editorStatus(packet)));
            context.get().setPacketHandled(true);
        }
    }
}

