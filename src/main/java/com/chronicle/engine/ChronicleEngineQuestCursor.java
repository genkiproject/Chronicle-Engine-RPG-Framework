package com.chronicle.engine;

/** Identifies one visit to a quest phase, including repeat visits to the same ID. */
public record ChronicleEngineQuestCursor(String phaseId, long phaseSequence, int completedCount) {
}
