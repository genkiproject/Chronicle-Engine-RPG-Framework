package com.chronicle.engine.client;

/** Client-thread delivery scope; read-only replies must never create a screen. */
public final class ChronicleEngineJournalSnapshotScope {
    private int depth;

    public boolean isSnapshot() {
        return depth > 0;
    }

    public boolean mayOpen(boolean alreadyOpen) {
        return alreadyOpen || !isSnapshot();
    }

    public void deliverSnapshot(Runnable delivery) {
        depth++;
        try {
            delivery.run();
        } finally {
            depth--;
        }
    }
}
