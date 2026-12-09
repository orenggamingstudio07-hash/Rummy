package com.rummy.engine.model;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * Encapsulates the active turn state of a table actor.
 */
public final class TurnState implements Serializable {

    private final int turnNumber;
    private final String currentPlayerId;
    private final TurnPhase phase;
    private final Instant turnStartedAt;
    private final Instant turnDeadline;
    private final String drawnCardInstanceId;
    private final boolean drawnFromDiscard;
    /** The player ran out of normal turn time and is now using their extra-time bank. */
    private final boolean extraTime;
    /** Turn entered server-staged auto-play after AWAITING_DRAW timed out and drew from closed deck. */
    private final boolean autoPlayPending;

    public TurnState(int turnNumber,
                     String currentPlayerId,
                     TurnPhase phase,
                     Instant turnStartedAt,
                     Instant turnDeadline,
                     String drawnCardInstanceId,
                     boolean drawnFromDiscard) {
        this(turnNumber, currentPlayerId, phase, turnStartedAt, turnDeadline, drawnCardInstanceId, drawnFromDiscard, false, false);
    }

    public TurnState(int turnNumber,
                     String currentPlayerId,
                     TurnPhase phase,
                     Instant turnStartedAt,
                     Instant turnDeadline,
                     String drawnCardInstanceId,
                     boolean drawnFromDiscard,
                     boolean extraTime) {
        this(turnNumber, currentPlayerId, phase, turnStartedAt, turnDeadline, drawnCardInstanceId, drawnFromDiscard, extraTime, false);
    }

    public TurnState(int turnNumber,
                     String currentPlayerId,
                     TurnPhase phase,
                     Instant turnStartedAt,
                     Instant turnDeadline,
                     String drawnCardInstanceId,
                     boolean drawnFromDiscard,
                     boolean extraTime,
                     boolean autoPlayPending) {
        this.extraTime = extraTime;
        this.autoPlayPending = autoPlayPending;
        this.turnNumber = turnNumber;
        this.currentPlayerId = Objects.requireNonNull(currentPlayerId, "currentPlayerId must not be null");
        this.phase = Objects.requireNonNull(phase, "phase must not be null");
        this.turnStartedAt = Objects.requireNonNull(turnStartedAt, "turnStartedAt must not be null");
        this.turnDeadline = Objects.requireNonNull(turnDeadline, "turnDeadline must not be null");
        this.drawnCardInstanceId = drawnCardInstanceId;
        this.drawnFromDiscard = drawnFromDiscard;
    }

    /**
     * Start a new turn for a player awaiting draw.
     */
    public static TurnState startTurn(int turnNumber, String playerId, Instant now, long turnDurationSeconds) {
        Instant deadline = now.plusSeconds(turnDurationSeconds);
        return new TurnState(turnNumber, playerId, TurnPhase.AWAITING_DRAW, now, deadline, null, false);
    }

    /**
     * Transition turn to AWAITING_DISCARD after drawing a card.
     */
    public TurnState withCardDrawn(String cardInstanceId, boolean fromDiscard) {
        return withCardDrawn(cardInstanceId, fromDiscard, this.turnDeadline);
    }

    /**
     * Transition turn to AWAITING_DISCARD after drawing a card, updating the turn deadline.
     */
    public TurnState withCardDrawn(String cardInstanceId, boolean fromDiscard, Instant turnDeadline) {
        if (this.phase != TurnPhase.AWAITING_DRAW) {
            throw new IllegalStateException("Cannot draw card when phase is " + this.phase);
        }
        return new TurnState(this.turnNumber, this.currentPlayerId, TurnPhase.AWAITING_DISCARD,
                this.turnStartedAt, Objects.requireNonNull(turnDeadline, "turnDeadline must not be null"),
                cardInstanceId, fromDiscard, this.extraTime, false);
    }

    /**
     * Step 1 of timeout auto-play: draw from closed deck into hand and hold until {@code discardDeadline}
     * before automatically discarding that card and passing the turn.
     */
    public TurnState withAutoPlayDrawn(String cardInstanceId, Instant discardDeadline) {
        if (this.phase != TurnPhase.AWAITING_DRAW) {
            throw new IllegalStateException("Cannot start auto-play draw when phase is " + this.phase);
        }
        return new TurnState(this.turnNumber, this.currentPlayerId, TurnPhase.AWAITING_DISCARD,
                this.turnStartedAt, Objects.requireNonNull(discardDeadline, "discardDeadline must not be null"),
                cardInstanceId, false, this.extraTime, true);
    }

    /** Same turn and phase, continued on the player's extra time until {@code deadline}. */
    public TurnState withExtraTime(Instant deadline) {
        return new TurnState(this.turnNumber, this.currentPlayerId, this.phase,
                this.turnStartedAt, deadline, this.drawnCardInstanceId, this.drawnFromDiscard, true, false);
    }

    /**
     * Transition turn to AWAITING_DECLARE_VALIDATION.
     */
    public TurnState withDeclarationInitiated() {
        if (this.phase != TurnPhase.AWAITING_DISCARD) {
            throw new IllegalStateException("Cannot initiate declare when phase is " + this.phase);
        }
        return new TurnState(this.turnNumber, this.currentPlayerId, TurnPhase.AWAITING_DECLARE_VALIDATION,
                this.turnStartedAt, this.turnDeadline, this.drawnCardInstanceId, this.drawnFromDiscard);
    }

    /**
     * Transition to turn COMPLETED.
     */
    public TurnState withCompleted() {
        return new TurnState(this.turnNumber, this.currentPlayerId, TurnPhase.COMPLETED,
                this.turnStartedAt, this.turnDeadline, this.drawnCardInstanceId, this.drawnFromDiscard);
    }

    public boolean isExpired(Instant now) {
        return now.isAfter(turnDeadline);
    }

    public int getTurnNumber() {
        return turnNumber;
    }

    public String getCurrentPlayerId() {
        return currentPlayerId;
    }

    public TurnPhase getPhase() {
        return phase;
    }

    public Instant getTurnStartedAt() {
        return turnStartedAt;
    }

    public Instant getTurnDeadline() {
        return turnDeadline;
    }

    public String getDrawnCardInstanceId() {
        return drawnCardInstanceId;
    }

    public boolean isDrawnFromDiscard() {
        return drawnFromDiscard;
    }

    public boolean isExtraTime() {
        return extraTime;
    }

    public boolean isAutoPlayPending() {
        return autoPlayPending;
    }

    @Override
    public String toString() {
        return "TurnState[turn=" + turnNumber + ", player=" + currentPlayerId + ", phase=" + phase + "]";
    }
}
