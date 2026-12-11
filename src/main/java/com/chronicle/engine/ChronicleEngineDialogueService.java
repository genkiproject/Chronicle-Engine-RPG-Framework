package com.chronicle.engine;

import com.chronicle.engine.data.DialogueSpec;
import com.chronicle.engine.data.JsonUtil;
import com.chronicle.engine.data.ChronicleEngineData;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.LinkedHashMap;

public final class ChronicleEngineDialogueService {
    /** Allows timed story integrations to wait instead of replacing an active conversation. */
    public static boolean hasOpenSession(ServerPlayer player) {
        return SESSIONS.current(player.getUUID()) != null;
    }
    private static final ChronicleEngineDialogueSessions<Component> SESSIONS = new ChronicleEngineDialogueSessions<>();

    private ChronicleEngineDialogueService() {
    }

    public static void open(ServerPlayer player, String dialogueId) {
        DialogueSpec dialogue = ChronicleEngineData.dialogue(dialogueId);
        if (dialogue != null) {
            openNode(player, dialogue, dialogue.startNodeId(), dialogue.defaultNpc().component());
        }
    }

    public static void open(ServerPlayer player, String dialogueId, Component npcName) {
        DialogueSpec dialogue = ChronicleEngineData.dialogue(dialogueId);
        if (dialogue != null) {
            openNode(player, dialogue, dialogue.startNodeId(), npcName == null ? dialogue.defaultNpc().component() : npcName);
        }
    }

    public static void choose(ServerPlayer player, String dialogueId, String nodeId, String choiceId) {
        ChronicleEngineDialogueSessions.Session<Component> session = SESSIONS.current(player.getUUID());
        if (session != null) {
            choose(player, dialogueId, nodeId, choiceId, session.sessionId());
        }
    }

    /** Called by the network with the one-use nonce issued for the visible node. */
    public static void choose(ServerPlayer player, String dialogueId, String nodeId, String choiceId, long sessionId) {
        ChronicleEngineDialogueSessions.Session<Component> session = SESSIONS.current(player.getUUID());
        if (session == null || !session.matches(dialogueId, nodeId, choiceId, sessionId)) {
            return;
        }
        if ("__close".equals(choiceId)) {
            end(player);
            ChronicleEngineNetwork.closeScreen(player);
            return;
        }
        DialogueSpec dialogue = ChronicleEngineData.dialogue(dialogueId);
        if (dialogue == null) {
            end(player);
            ChronicleEngineNetwork.closeScreen(player);
            return;
        }
        DialogueSpec.Node node = dialogue.nodes().get(nodeId);
        if (node == null) {
            end(player);
            ChronicleEngineNetwork.closeScreen(player);
            return;
        }
        DialogueSpec.Choice choice = node.choices().stream()
                .filter(candidate -> candidate.choiceId().equals(choiceId))
                .findFirst()
                .orElse(null);
        if (choice == null || !ChronicleEngineConditions.all(player, choice.conditions())) {
            openNode(player, dialogue, nodeId, session.npcName(), session.questContext());
            return;
        }
        // Consume before commands or rewards, including reentrant commands that
        // open a different dialogue. A duplicate packet cannot execute twice.
        if (!SESSIONS.consume(player.getUUID(), dialogueId, nodeId, choiceId, sessionId)) {
            return;
        }

        boolean close = choice.actions().stream().anyMatch(action -> "close".equals(action.type()));
        if (close) {
            // Dismiss the old node before commands/phase rewards can open a new
            // game UI or another dialogue. Do not send a second close afterwards.
            ChronicleEngineNetwork.closeScreen(player);
        }
        boolean openedExternalScreen = false;
        Map<String, ChronicleEngineQuestCursor> questContext = new LinkedHashMap<>(session.questContext());
        for (DialogueSpec.Action action : choice.actions()) {
            String type = action.type();
            if ("close".equals(type)) {
                continue;
            }
            if ("start_quest".equals(type)) {
                String questId = JsonUtil.string(action.raw(), "questId", "");
                if (ChronicleEngineQuestService.accept(player, questId)) {
                    ChronicleEngineQuestCursor cursor = ChronicleEngineQuestService.dialogueContext(player).get(questId);
                    if (cursor != null) questContext.put(questId, cursor);
                }
            } else if ("notify_interact".equals(type)) {
                ChronicleEngineQuestService.notifyDialogueObjective(player, questContext, "INTERACT", JsonUtil.string(action.raw(), "targetId", ""), 1);
            } else if ("set_flag".equals(type)) {
                String flag = JsonUtil.string(action.raw(), "flagName", JsonUtil.string(action.raw(), "flag", ""));
                ChronicleEnginePlayerData.setFlag(player, flag);
            } else if ("open_trade".equals(type) || "open_shop".equals(type)) {
                ChronicleEngineNpcFocusService.release(player);
                ChronicleEngineShopService.open(player, JsonUtil.string(action.raw(), "shopId", ""));
                openedExternalScreen = true;
            } else {
                ChronicleEngineItems.executeReward(player, type, action.raw());
            }
        }

        boolean openedAnotherDialogue = SESSIONS.current(player.getUUID()) != null;
        if (!choice.nextNodeId().isBlank() && !close && !openedExternalScreen && !openedAnotherDialogue) {
            openNode(player, dialogue, choice.nextNodeId(), session.npcName(), questContext);
        } else if (!openedExternalScreen && !openedAnotherDialogue && !close) {
            end(player);
            ChronicleEngineNetwork.closeScreen(player);
        }
    }

    /** Registers every packet, including dialogues opened directly by other mods. */
    public static ChronicleEngineNetwork.OpenDialoguePacket beginSession(ServerPlayer player, ChronicleEngineNetwork.OpenDialoguePacket packet) {
        return beginSession(player, packet, packet.npcName());
    }

    /** The conversation's NPC context is separate from a node's visible speaker. */
    public static ChronicleEngineNetwork.OpenDialoguePacket beginSession(ServerPlayer player, ChronicleEngineNetwork.OpenDialoguePacket packet, Component npcContext) {
        return beginSession(player, packet, npcContext, ChronicleEngineQuestService.dialogueContext(player));
    }

    public static ChronicleEngineNetwork.OpenDialoguePacket beginSession(ServerPlayer player, ChronicleEngineNetwork.OpenDialoguePacket packet,
            Component npcContext, Map<String, ChronicleEngineQuestCursor> questContext) {
        Set<String> choices = new HashSet<>();
        for (ChronicleEngineNetwork.ChoiceLine choice : packet.choices()) {
            choices.add(choice.choiceId());
        }
        ChronicleEngineDialogueSessions.Session<Component> session = SESSIONS.open(player.getUUID(), packet.dialogueId(), packet.nodeId(), npcContext, choices, questContext);
        return new ChronicleEngineNetwork.OpenDialoguePacket(packet.dialogueId(), packet.nodeId(), packet.npcName(), packet.text(), packet.allowEscClose(), packet.choices(), session.sessionId());
    }

    public static void end(ServerPlayer player) {
        SESSIONS.end(player.getUUID());
        ChronicleEngineNpcFocusService.release(player);
    }

    public static void end(ServerPlayer player, long sessionId) {
        if (SESSIONS.end(player.getUUID(), sessionId)) {
            ChronicleEngineNpcFocusService.release(player);
        }
    }

    private static void openNode(ServerPlayer player, DialogueSpec dialogue, String nodeId, Component npcName) {
        openNode(player, dialogue, nodeId, npcName, ChronicleEngineQuestService.dialogueContext(player));
    }

    private static void openNode(ServerPlayer player, DialogueSpec dialogue, String nodeId, Component npcName,
            Map<String, ChronicleEngineQuestCursor> questContext) {
        DialogueSpec.Node node = dialogue.nodes().get(nodeId);
        if (node == null) {
            return;
        }

        Component text = node.text().component();
        for (DialogueSpec.ConditionalText conditionalText : DialogueSpec.sortedConditionalTexts(node)) {
            if (ChronicleEngineConditions.all(player, conditionalText.conditions())) {
                text = conditionalText.text().component();
                break;
            }
        }

        List<ChronicleEngineNetwork.ChoiceLine> choices = new ArrayList<>();
        for (DialogueSpec.Choice choice : node.choices()) {
            if (ChronicleEngineConditions.all(player, choice.conditions())) {
                choices.add(new ChronicleEngineNetwork.ChoiceLine(choice.choiceId(), choice.text().component()));
            }
        }
        if (choices.isEmpty()) {
            choices.add(new ChronicleEngineNetwork.ChoiceLine("__close", Component.translatable("screen.chronicle_engine.dialogue.close")));
        }
        Component speaker = node.speaker() == null || node.speaker().plain().isBlank() ? npcName : node.speaker().component();
        ChronicleEngineNetwork.openDialogue(player, new ChronicleEngineNetwork.OpenDialoguePacket(dialogue.id(), node.nodeId(), speaker, text, dialogue.allowEscClose(), choices), npcName, questContext);
    }

}

