package com.chronicle.engine;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Pure session gate, separately testable without launching Minecraft. */
final class ChronicleEngineDialogueSessions<T> {
    private final Map<UUID, Session<T>> sessions = new HashMap<>();
    private long nextId;

    synchronized Session<T> open(UUID playerId, String dialogueId, String nodeId, T npcName, Set<String> choices) {
        return open(playerId, dialogueId, nodeId, npcName, choices, Map.of());
    }

    synchronized Session<T> open(UUID playerId, String dialogueId, String nodeId, T npcName, Set<String> choices,
            Map<String, ChronicleEngineQuestCursor> questContext) {
        Session<T> session = new Session<>(++nextId, dialogueId, nodeId, npcName, Set.copyOf(choices), Map.copyOf(questContext));
        sessions.put(playerId, session);
        return session;
    }

    synchronized Session<T> current(UUID playerId) {
        return sessions.get(playerId);
    }

    synchronized boolean consume(UUID playerId, String dialogueId, String nodeId, String choiceId, long sessionId) {
        Session<T> session = sessions.get(playerId);
        if (session == null || !session.matches(dialogueId, nodeId, choiceId, sessionId)) {
            return false;
        }
        sessions.remove(playerId);
        return true;
    }

    synchronized void end(UUID playerId) {
        sessions.remove(playerId);
    }

    synchronized boolean end(UUID playerId, long sessionId) {
        Session<T> session = sessions.get(playerId);
        if (session == null || session.sessionId() != sessionId) {
            return false;
        }
        sessions.remove(playerId);
        return true;
    }

    record Session<T>(long sessionId, String dialogueId, String nodeId, T npcName, Set<String> choiceIds,
            Map<String, ChronicleEngineQuestCursor> questContext) {
        boolean matches(String dialogueId, String nodeId, String choiceId, long sessionId) {
            return this.sessionId == sessionId && this.dialogueId.equals(dialogueId)
                    && this.nodeId.equals(nodeId) && choiceIds.contains(choiceId);
        }
    }
}
