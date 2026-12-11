package com.rummy.engine.event;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record GameFinishedEvent(
        String eventId,
        String gameId,
        long sequence,
        Instant timestamp,
        String winnerPlayerId,
        Map<String, Integer> finalScores,
        String deckCommitHash,
        String deckRevealSalt,
        List<String> initialDeckOrder
) implements GameEvent {
    public GameFinishedEvent(
            String eventId,
            String gameId,
            long sequence,
            Instant timestamp,
            String winnerPlayerId,
            Map<String, Integer> finalScores
    ) {
        this(eventId, gameId, sequence, timestamp, winnerPlayerId, finalScores, null, null, null);
    }
}
