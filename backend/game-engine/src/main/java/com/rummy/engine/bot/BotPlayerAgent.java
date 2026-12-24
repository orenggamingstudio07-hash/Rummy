package com.rummy.engine.bot;

import com.rummy.engine.command.*;
import com.rummy.engine.model.Card;
import com.rummy.engine.model.CardInstance;
import com.rummy.engine.model.PlayerGameView;
import com.rummy.engine.model.PlayerStatus;
import com.rummy.engine.model.TurnPhase;
import com.rummy.engine.rules.CardGroup;
import com.rummy.engine.rules.GroupType;
import com.rummy.engine.rules.RummyRules;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Production AI Bot Player implementing zero-knowledge fair play.
 * Generates valid GameCommands based strictly on the player's private PlayerGameView
 * and public table history (picks, discards, passed open cards, standings, and rules).
 */
public final class BotPlayerAgent implements PlayerAgent {

    public static final String BOT_VERSION = "3.0.0";

    /** Chance of playing one more turn on a hand it would middle-drop, so drops do not land on a fixed beat. */
    static final double DROP_HESITATION = 0.10;
    /** Standard improvement (in {@link HandSolver#cost} points) required to expose hand by taking open card. */
    static final int OPEN_CARD_MIN_GAIN = 8;
    /** Lower pickup threshold when an open card completes the mandatory 2nd sequence. */
    static final int OPEN_CARD_SECOND_SEQ_GAIN = 4;
    /** Lower pickup threshold when an open card leaves <= 2 unmelded cards (1-away wait). */
    static final int OPEN_CARD_ONE_AWAY_GAIN = 2;

    private final String playerId;
    private final String displayName;
    private final BotDifficulty difficulty;
    private final Random random;
    private final Set<Card> opponentPicks;
    private final Map<String, Set<Card>> opponentPicksByPlayer;
    private final Map<String, List<Card>> opponentDiscardsByPlayer;
    private final Map<String, Set<Card>> opponentPassedByPlayer;
    private final Map<String, Map<Card, Integer>> opponentPickSeqByPlayer;
    private final Map<String, Map<Card, Integer>> opponentDiscardSeqByPlayer;
    private final Map<String, Map<Card, Integer>> opponentPassSeqByPlayer;
    private final Map<String, Map<Card, Integer>> opponentHeldCountsByPlayer;
    private int publicEventSeq;
    private int botTurnCountInDeal;

    // Hand State Caching
    private String lastHandState = "";
    private HandEvaluator.EvaluationResult cachedDeadwood;

    public BotPlayerAgent(String playerId, String displayName, BotDifficulty difficulty) {
        this(playerId, displayName, difficulty, new Random());
    }

    BotPlayerAgent(String playerId, String displayName, BotDifficulty difficulty, Random random) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        this.displayName = displayName != null ? displayName : "Bot_" + playerId;
        this.difficulty = difficulty != null ? difficulty : BotDifficulty.HARD;
        this.random = random;
        this.opponentPicks = ConcurrentHashMap.newKeySet();
        this.opponentPicksByPlayer = new ConcurrentHashMap<>();
        this.opponentDiscardsByPlayer = new ConcurrentHashMap<>();
        this.opponentPassedByPlayer = new ConcurrentHashMap<>();
        this.opponentPickSeqByPlayer = new ConcurrentHashMap<>();
        this.opponentDiscardSeqByPlayer = new ConcurrentHashMap<>();
        this.opponentPassSeqByPlayer = new ConcurrentHashMap<>();
        this.opponentHeldCountsByPlayer = new ConcurrentHashMap<>();
        this.publicEventSeq = 0;
        this.botTurnCountInDeal = 0;
    }

    @Override
    public String getPlayerId() {
        return playerId;
    }

    @Override
    public boolean isBot() {
        return true;
    }

    public BotDifficulty getDifficulty() {
        return difficulty;
    }

    public String getVersion() {
        return BOT_VERSION;
    }

    /** Records a card picked by an opponent from the open discard pile. */
    public void recordOpponentPick(Card card) {
        if (card != null && !card.isPrintedJoker()) {
            opponentPicks.add(card);
        }
    }

    /**
     * Records a card picked by a specific opponent player.
     * Enables downstream-specific defense against the next player clockwise.
     */
    public void recordOpponentPick(String opponentPlayerId, Card card) {
        if (card != null && !card.isPrintedJoker()) {
            opponentPicks.add(card);
            if (opponentPlayerId != null) {
                int seq = ++publicEventSeq;
                opponentPicksByPlayer.computeIfAbsent(opponentPlayerId,
                        k -> ConcurrentHashMap.newKeySet()).add(card);
                opponentPickSeqByPlayer.computeIfAbsent(opponentPlayerId,
                        k -> new ConcurrentHashMap<>()).put(card, seq);
                opponentHeldCountsByPlayer.computeIfAbsent(opponentPlayerId,
                        k -> new ConcurrentHashMap<>()).merge(card, 1, Integer::sum);
            }
        }
    }

    /**
     * Records a card an opponent threw away in chronological order.
     */
    public void recordOpponentDiscard(String opponentPlayerId, Card card) {
        if (opponentPlayerId != null && card != null && !card.isPrintedJoker()) {
            int seq = ++publicEventSeq;
            opponentDiscardsByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> new CopyOnWriteArrayList<>()).add(card);
            opponentDiscardSeqByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> new ConcurrentHashMap<>()).put(card, seq);
            Map<Card, Integer> held = opponentHeldCountsByPlayer.get(opponentPlayerId);
            if (held != null) {
                held.computeIfPresent(card, (k, v) -> v > 1 ? v - 1 : null);
            }
        }
    }

    /**
     * Records a pickable open discard card that an opponent explicitly passed over (drew from closed deck instead).
     */
    public void recordOpponentPass(String opponentPlayerId, Card ignoredOpenCard) {
        if (opponentPlayerId != null && ignoredOpenCard != null && !ignoredOpenCard.isPrintedJoker()) {
            int seq = ++publicEventSeq;
            opponentPassedByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> ConcurrentHashMap.newKeySet()).add(ignoredOpenCard);
            opponentPassSeqByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> new ConcurrentHashMap<>()).put(ignoredOpenCard, seq);
        }
    }

    /** Resets the memory of opponent table actions at the start of each new deal. */
    public void resetDealMemory() {
        opponentPicks.clear();
        opponentPicksByPlayer.clear();
        opponentDiscardsByPlayer.clear();
        opponentPassedByPlayer.clear();
        opponentPickSeqByPlayer.clear();
        opponentDiscardSeqByPlayer.clear();
        opponentPassSeqByPlayer.clear();
        opponentHeldCountsByPlayer.clear();
        publicEventSeq = 0;
        botTurnCountInDeal = 0;
        lastHandState = "";
        cachedDeadwood = null;
    }

    private List<Card> knownOpponentHeldCards() {
        if (opponentHeldCountsByPlayer.isEmpty()) {
            return List.of();
        }
        List<Card> out = new ArrayList<>();
        for (Map<Card, Integer> held : opponentHeldCountsByPlayer.values()) {
            for (Map.Entry<Card, Integer> e : held.entrySet()) {
                for (int i = 0; i < e.getValue(); i++) {
                    out.add(e.getKey());
                }
            }
        }
        return out;
    }

    public Set<Card> getOpponentPicks() {
        return Collections.unmodifiableSet(opponentPicks);
    }

    public Map<String, Set<Card>> getOpponentPicksByPlayer() {
        return Collections.unmodifiableMap(opponentPicksByPlayer);
    }

    public Map<String, Set<Card>> getOpponentPassedByPlayer() {
        return Collections.unmodifiableMap(opponentPassedByPlayer);
    }

    @Override
    public GameCommand decideAction(PlayerGameView view, RummyRules rules) {
        Objects.requireNonNull(view, "PlayerGameView must not be null");
        Objects.requireNonNull(rules, "RummyRules must not be null");

        if (!view.isMyTurn()) {
            throw new IllegalStateException("Bot " + playerId + " cannot act when it is not its turn");
        }

        Card cutCard = view.cutJoker() != null ? view.cutJoker().getCard() : null;
        Instant now = Instant.now();
        String cmdId = UUID.randomUUID().toString();

        if (view.turnPhase() == TurnPhase.AWAITING_DRAW) {
            botTurnCountInDeal++;

            int activeOpponents = (int) view.opponents().stream()
                    .filter(o -> o.status() == PlayerStatus.ACTIVE)
                    .count();
            int contenderCount = 1 + (int) view.opponents().stream()
                    .filter(o -> !o.isEliminated() && o.status() != PlayerStatus.ELIMINATED)
                    .count();
            boolean manualDropAllowed = view.manualDropAllowed()
                    && (rules == null || rules.isManualDropAllowed(contenderCount));

            // Turn-1 smart first drop: (a) multiplayer hopeless brick hand, OR (b) Deals final-deal chip lead lock
            if (manualDropAllowed && !view.hasTakenFirstTurn() && view.firstDropAvailable() && difficulty == BotDifficulty.HARD) {
                if (HandEvaluator.shouldTakeFirstDrop(view.hand(), cutCard, rules,
                        view.viewerCumulativeScore(), view.eliminationThreshold(), activeOpponents)) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
                // Crowded-table (4–6P) 21-Card Turn-1 drop: 0 pure sequences and 0 jokers lost 3/3 (-119.7 avg vs -30 drop).
                if (rules.getRequiredPureSequences() >= 3 && activeOpponents >= 3
                        && HandEvaluator.countPureSequences(view.hand(), cutCard) == 0
                        && view.hand().stream().noneMatch(c -> c.isPrintedJoker() || c.getCard().isWildJoker(cutCard))) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
                if (rules.getRequiredPureSequences() < 3 && !rules.isDealsGame()
                        && activeOpponents >= 3 && shouldTakeCrowdedExtendedFirstDrop(view, cutCard, rules)) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
                long chipLead = dealsChipLead(view);
                if (HandEvaluator.shouldTakeDealsProtectiveDrop(view.hand(), cutCard, rules,
                        chipLead, view.dealNumber(), view.totalDeals(), contenderCount)) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
            }

            boolean opponentInBustZone = isAnyActiveOpponentInPoolBustZone(view);
            if (manualDropAllowed && view.hasTakenFirstTurn() && difficulty != BotDifficulty.EASY && !shouldHoldInDeals(view, rules)
                    && !opponentInBustZone) {
                boolean dropNow = HandEvaluator.shouldTakeMiddleDrop(view.hand(), cutCard, rules, view.viewerCumulativeScore(),
                        view.eliminationThreshold(), botTurnCountInDeal, activeOpponents);
                // Crowded-table (4–6P) 13-card HARD drop: 1,200-deal EV sim showed 0/82 wins (-68.8 avg vs -40 drop)
                // at Turn 3+ with 0 pure + 0 joker, and 0/13 wins (-53.5 avg) at Turn 4+ with 1 joker & deadwood >= 65.
                if (!dropNow && difficulty == BotDifficulty.HARD && rules.getRequiredPureSequences() < 3
                        && activeOpponents >= 3 && botTurnCountInDeal >= 3) {
                    int dropPen = rules.getMiddleDropPenalty();
                    boolean safePool = view.eliminationThreshold() == 0
                            || view.viewerCumulativeScore() + dropPen < view.eliminationThreshold();
                    boolean noPure = !HandEvaluator.hasPureSequence(view.hand(), cutCard, rules);
                    int losingPts = rules.scoreLosingHand(view.hand(), cutCard);
                    if (safePool && dropPen < rules.getMaximumPenalty() && noPure && losingPts > dropPen) {
                        long jokerCount = view.hand().stream()
                                .filter(c -> c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)).count();
                        if (jokerCount == 0) {
                            dropNow = true;
                        } else if (jokerCount == 1 && botTurnCountInDeal >= 4
                                && losingPts >= 65 && countConsecutiveSuited(view.hand()) <= 1) {
                            dropNow = true;
                        }
                    }
                }
                // Heads-up / 3P 13-card Points HARD drop: pro-vs-pro duplicate A/B (600 deals) saved +127 pts with 0 WR loss
                // when dropping Turn 4+ with 0 pure, 0 jokers, deadwood >= 60, and at most 1 consecutive suited pair.
                // Scoped strictly to Points Rummy so Pool/Deals never take an early -40 hit on tournament equity.
                if (!dropNow && difficulty == BotDifficulty.HARD
                        && rules.getRequiredPureSequences() < 3 && !rules.isDealsGame() && view.eliminationThreshold() == 0
                        && activeOpponents < 3 && botTurnCountInDeal >= 4) {
                    int dropPen = rules.getMiddleDropPenalty();
                    boolean noPure = !HandEvaluator.hasPureSequence(view.hand(), cutCard, rules);
                    int losingPts = rules.scoreLosingHand(view.hand(), cutCard);
                    long jokerCount = view.hand().stream()
                            .filter(c -> c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)).count();
                    if (dropPen < rules.getMaximumPenalty() && noPure && jokerCount == 0
                            && losingPts >= 60 && countConsecutiveSuited(view.hand()) <= 1) {
                        dropNow = true;
                    }
                }
                if (dropNow && (difficulty == BotDifficulty.HARD || random.nextDouble() >= DROP_HESITATION)) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
            }

            return decideDraw(view, cutCard, rules, cmdId, now);
        } else if (view.turnPhase() == TurnPhase.AWAITING_DISCARD) {
            return decideDiscardOrDeclare(view, cutCard, rules, cmdId, now);
        }

        throw new IllegalStateException("Unhandled turn phase for bot: " + view.turnPhase());
    }

    private GameCommand decideDraw(PlayerGameView view, Card cutCard, RummyRules rules, String cmdId, Instant now) {
        CardInstance topDiscard = view.topDiscard();

        if (topDiscard != null) {
            boolean isTopJoker = topDiscard.isPrintedJoker() || (cutCard != null && topDiscard.getCard().isWildJoker(cutCard));
            if (isTopJoker && view.topDiscardPickable()) {
                return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.DISCARD_PILE, now);
            }
            if (!isTopJoker) {
                // INTENTIONAL BLUNDER: Medium bot has 8% chance to ignore a good open card
                boolean blunder = (difficulty == BotDifficulty.MEDIUM && random.nextDouble() < 0.08);
                int deckCount = rules != null ? rules.getDeckCount() : 2;

                if (!blunder) {
                    // 1. Instant win declaration check (never finish using the open card we just picked)
                    List<CardInstance> potentialHand = new ArrayList<>(view.hand());
                    potentialHand.add(topDiscard);
                    if (HandEvaluator.findWinningDeclaration(potentialHand, cutCard, rules, topDiscard.getInstanceId()).isPresent()) {
                        return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.DISCARD_PILE, now);
                    }

                    // 2. Variants requiring 3 pure sequences (21-Card) vs standard 13-card variants
                    int requiredPure = rules != null ? rules.getRequiredPureSequences() : 1;
                    String nextPlayerId = findNextActiveOpponentId(view);
                    boolean denialCandidate = difficulty == BotDifficulty.HARD
                            && nextPlayerId != null
                            && opponentPicksByPlayer.getOrDefault(nextPlayerId, Set.of()).size() >= 2
                            && BotInference.heatmapDanger(topDiscard, opponentPicksByPlayer, nextPlayerId, true) >= 80;
                    boolean mitigationUrgent = difficulty == BotDifficulty.HARD
                            && isScoreMitigationUrgent(view, cutCard);

                    if (requiredPure >= 3) {
                        if (takingOpenCardPays21(potentialHand, topDiscard, cutCard, requiredPure, denialCandidate, mitigationUrgent)) {
                            return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.DISCARD_PILE, now);
                        }
                    } else if (view.hand().size() < 3) {
                        // Tiny synthetic hands (< 3 cards) cannot discard after drawing; allow pure trio completion if not duplicated
                        if (!containsEquivalentCard(view.hand(), topDiscard.getCard())
                                && HandEvaluator.doesCardFormPureSequence(topDiscard, view.hand())) {
                            return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.DISCARD_PILE, now);
                        }
                    } else {
                        boolean rushKnockout = difficulty == BotDifficulty.HARD
                                && hasComfortablePoolKnockoutWindow(view, rules);
                        if (takingOpenCardPays(potentialHand, topDiscard, cutCard, denialCandidate, mitigationUrgent,
                                rushKnockout, false)) {
                            return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.DISCARD_PILE, now);
                        }
                    }
                }
            }
        }

        return new DrawCommand(cmdId, view.gameId(), playerId, DrawSource.CLOSED_DECK, now);
    }

    /**
     * Evaluates whether picking the open card genuinely melds it into the hand (increasing melded copies so duplicates
     * cannot replace an already-melded twin and unmelded bricks cannot be picked just for point swaps), and whether the
     * gain clears pure-sequence, 2nd-sequence, 1-away, knockout, denial, mitigation, or standard value thresholds.
     */
    private boolean takingOpenCardPays(
            List<CardInstance> handWithOpenCard,
            CardInstance openCard,
            Card cutCard,
            boolean denialCandidate,
            boolean mitigationUrgent,
            boolean rushKnockout,
            boolean headsUpPoints
    ) {
        int openIndex = handWithOpenCard.size() - 1;
        if (!HandSolver.fits(handWithOpenCard)) {
            List<CardInstance> beforeHand = handWithOpenCard.subList(0, openIndex);
            return !containsEquivalentCard(beforeHand, openCard.getCard())
                    && HandEvaluator.hasPureSequence(beforeHand, cutCard)
                    && HandEvaluator.doesCardImproveHand(openCard, beforeHand, cutCard);
        }
        HandSolver solver = new HandSolver(handWithOpenCard, cutCard);
        int nowMask = solver.without(openIndex);
        HandSolver.Solution now = solver.solve(nowMask);
        int nowMeldedMask = nowMask & ~now.freeMask();
        int meldedBefore = countMeldedCopies(handWithOpenCard, nowMeldedMask, openCard.getCard());

        HandSolver.Solution bestAfter = null;
        int bestAfterMask = 0;
        boolean bestMelds = false;
        for (int i = 0; i < handWithOpenCard.size(); i++) {
            if (i == openIndex) {
                continue;
            }
            // Never pick an open card only to immediately discard an identical copy already in hand.
            CardInstance candDiscard = handWithOpenCard.get(i);
            if (!openCard.isPrintedJoker() && !candDiscard.isPrintedJoker()
                    && candDiscard.getCard().equals(openCard.getCard())) {
                continue;
            }
            int candMask = solver.without(i);
            HandSolver.Solution cand = solver.solve(candMask);
            int candMeldedMask = candMask & ~cand.freeMask();
            boolean candMelds = openCardActivelyMelds(
                    handWithOpenCard, candMeldedMask, openIndex, openCard.getCard(), meldedBefore);
            if (isBetter13Candidate(cand, candMelds, bestAfter, bestMelds)) {
                bestAfter = cand;
                bestAfterMask = candMask;
                bestMelds = candMelds;
            }
        }
        if (bestAfter == null || !bestMelds) {
            return false;
        }
        int gain = now.cost() - bestAfter.cost();
        int openPts = openCard.getCard().points(cutCard);

        // Before holding a pure sequence, pick an open card only if it builds the 1st pure sequence
        if (!now.hasPure()) {
            return bestAfter.hasPure() && gain > 0;
        }
        if (!bestAfter.hasPure() || (now.hasTwoSequences() && !bestAfter.hasTwoSequences())) {
            return false;
        }

        if (bestAfter.hasTwoSequences()) {
            if (!now.hasTwoSequences() && gain >= OPEN_CARD_SECOND_SEQ_GAIN) {
                return true;
            }
            if (bestAfter.unmeldedCount() <= 2 && gain >= OPEN_CARD_ONE_AWAY_GAIN) {
                return true;
            }
            if (rushKnockout && bestAfter.unmeldedCount() <= 3 && gain >= 4) {
                return true;
            }
        }
        if (gain >= OPEN_CARD_SECOND_SEQ_GAIN && isCardInPureGroup(solver.bestGroups(bestAfterMask), openCard, cutCard)) {
            return true;
        }
        if (denialCandidate && gain >= 2) {
            return true;
        }
        if (mitigationUrgent && openPts <= 5 && gain >= 5) {
            return true;
        }
        int requiredGain = (botTurnCountInDeal <= 2 && !now.hasTwoSequences() && openPts >= 10)
                || (headsUpPoints && botTurnCountInDeal >= 3 && !now.hasTwoSequences())
                ? 10
                : OPEN_CARD_MIN_GAIN;
        return gain >= requiredGain;
    }

    private static boolean isCardInPureGroup(
            List<CardGroup> groups,
            CardInstance targetCard,
            Card cutCard
    ) {
        if (groups == null || targetCard == null) {
            return false;
        }
        String targetId = targetCard.getInstanceId();
        for (CardGroup g : groups) {
            boolean containsTarget = false;
            for (CardInstance ci : g.getCards()) {
                if (targetId.equals(ci.getInstanceId())) {
                    containsTarget = true;
                    break;
                }
            }
            if (containsTarget && HandEvaluator.classifyCandidateGroup(g, cutCard) == GroupType.PURE_SEQUENCE) {
                return true;
            }
        }
        return false;
    }

    private boolean takingOpenCardPays21(
            List<CardInstance> handWithOpenCard,
            CardInstance openCard,
            Card cutCard,
            int requiredPure,
            boolean denialCandidate,
            boolean mitigationUrgent
    ) {
        int openIndex = handWithOpenCard.size() - 1;
        TwentyOneCardBotSolver solver21 = new TwentyOneCardBotSolver(handWithOpenCard, cutCard);
        TwentyOneCardBotSolver.Evaluation now = solver21.evaluate(solver21.without(openIndex));
        TwentyOneCardBotSolver.Evaluation baseline = solver21.evaluate(solver21.fullMask());
        int meldedBefore = countMeldedCopies(handWithOpenCard, now.usedMask(), openCard.getCard());

        TwentyOneCardBotSolver.Evaluation bestAfter = null;
        boolean bestMelds = false;
        for (int i = 0; i < handWithOpenCard.size(); i++) {
            if (i == openIndex) {
                continue;
            }
            // Never pick an open card only to immediately discard an identical copy already in hand.
            CardInstance candDiscard = handWithOpenCard.get(i);
            if (!openCard.isPrintedJoker() && !candDiscard.isPrintedJoker()
                    && candDiscard.getCard().equals(openCard.getCard())) {
                continue;
            }
            TwentyOneCardBotSolver.Evaluation cand = solver21.evaluateWithout(i, baseline);
            boolean candMelds = openCardActivelyMelds(
                    handWithOpenCard, cand.usedMask(), openIndex, openCard.getCard(), meldedBefore);
            if (isBetter21Candidate(cand, candMelds, bestAfter, bestMelds)) {
                bestAfter = cand;
                bestMelds = candMelds;
            }
        }
        if (bestAfter == null || !bestMelds) {
            return false;
        }
        int gain = now.cost() - bestAfter.cost();
        int openPts = openCard.getCard().points(cutCard);

        // Before holding 3 pure sequences/Tunnelas, only pick open cards that increase pure sequence count
        // (or allow a cheap Set/Impure denial pickup once already at 2 pure sequences).
        if (now.pureCount() < requiredPure) {
            if (bestAfter.pureCount() > now.pureCount() && gain > 0) {
                return true;
            }
            boolean allowDenialAtTwoPures = denialCandidate && now.pureCount() >= requiredPure - 1 && openPts <= 5;
            if (!allowDenialAtTwoPures) {
                return false;
            }
        } else if (bestAfter.pureCount() < requiredPure) {
            return false;
        }

        if (denialCandidate && gain >= 2) {
            return true;
        }
        if (mitigationUrgent && openPts <= 5 && gain >= 5) {
            return true;
        }
        return gain >= OPEN_CARD_MIN_GAIN || (bestAfter.unmeldedCount() <= 2 && gain >= OPEN_CARD_ONE_AWAY_GAIN);
    }

    private static boolean containsEquivalentCard(List<CardInstance> hand, Card targetCard) {
        if (targetCard == null || targetCard.isPrintedJoker()) {
            return false;
        }
        for (CardInstance c : hand) {
            if (!c.isPrintedJoker() && c.getCard().equals(targetCard)) {
                return true;
            }
        }
        return false;
    }

    private static int countMeldedCopies(List<CardInstance> cards, int meldedMask, Card targetCard) {
        if (targetCard == null || targetCard.isPrintedJoker()) {
            return 0;
        }
        int count = 0;
        for (int m = meldedMask; m != 0; m &= m - 1) {
            CardInstance ci = cards.get(Integer.numberOfTrailingZeros(m));
            if (!ci.isPrintedJoker() && ci.getCard().equals(targetCard)) {
                count++;
            }
        }
        return count;
    }

    private static boolean openCardActivelyMelds(
            List<CardInstance> cards,
            int candMeldedMask,
            int openIndex,
            Card openCard,
            int meldedBefore
    ) {
        return (candMeldedMask & (1 << openIndex)) != 0
                && countMeldedCopies(cards, candMeldedMask, openCard) > meldedBefore;
    }

    private static boolean isBetter13Candidate(
            HandSolver.Solution cand,
            boolean candMelds,
            HandSolver.Solution bestAfter,
            boolean bestMelds
    ) {
        if (bestAfter == null) {
            return true;
        }
        if (cand.cost() != bestAfter.cost()) {
            return cand.cost() < bestAfter.cost();
        }
        if (cand.unmeldedCount() != bestAfter.unmeldedCount()) {
            return cand.unmeldedCount() < bestAfter.unmeldedCount();
        }
        if (cand.hasPure() != bestAfter.hasPure()) {
            return cand.hasPure();
        }
        if (cand.hasTwoSequences() != bestAfter.hasTwoSequences()) {
            return cand.hasTwoSequences();
        }
        return candMelds && !bestMelds;
    }

    private static boolean isBetter21Candidate(
            TwentyOneCardBotSolver.Evaluation cand,
            boolean candMelds,
            TwentyOneCardBotSolver.Evaluation bestAfter,
            boolean bestMelds
    ) {
        if (bestAfter == null) {
            return true;
        }
        if (cand.cost() != bestAfter.cost()) {
            return cand.cost() < bestAfter.cost();
        }
        if (cand.unmeldedCount() != bestAfter.unmeldedCount()) {
            return cand.unmeldedCount() < bestAfter.unmeldedCount();
        }
        if (cand.pureCount() != bestAfter.pureCount()) {
            return cand.pureCount() > bestAfter.pureCount();
        }
        return candMelds && !bestMelds;
    }

    private GameCommand decideDiscardOrDeclare(PlayerGameView view, Card cutCard, RummyRules rules, String cmdId, Instant now) {
        List<CardInstance> hand = view.hand();
        String forbiddenCardId = (view.isDrawnFromDiscard() && view.drawnCardInstanceId() != null)
                ? view.drawnCardInstanceId()
                : null;

        // 1. Check if post-draw hand contains a winning declaration
        Optional<HandEvaluator.EvaluationResult> winning = HandEvaluator.findWinningDeclaration(hand, cutCard, rules, forbiddenCardId);
        if (winning.isPresent()) {
            HandEvaluator.EvaluationResult win = winning.get();
            return new DeclareCommand(cmdId, view.gameId(), playerId, win.finishCard().getInstanceId(), win.meldedGroups(), now);
        }

        // 2. Identify the immediate next clockwise active opponent for downstream defense
        String nextPlayerId = findNextActiveOpponentId(view);
        int deckCount = rules != null ? rules.getDeckCount() : 2;

        if (difficulty != BotDifficulty.EASY && HandSolver.fits(hand)) {
            CardInstance best = chooseDiscard(view, cutCard, forbiddenCardId, nextPlayerId, deckCount, rules);
            if (best != null) {
                return new DiscardCommand(cmdId, view.gameId(), playerId, best.getInstanceId(), now);
            }
        } else if (difficulty != BotDifficulty.EASY && rules != null && rules.getRequiredPureSequences() >= 3) {
            CardInstance best21 = chooseDiscard21(view, cutCard, forbiddenCardId, nextPlayerId, deckCount, rules);
            if (best21 != null) {
                return new DiscardCommand(cmdId, view.gameId(), playerId, best21.getInstanceId(), now);
            }
        }

        // 3. Fallback selection for EASY difficulty or edge hand sizes
        HandEvaluator.EvaluationResult eval = getCachedDeadwood(view, cutCard);
        List<CardInstance> deadwood = eval.deadwoodCards();

        CardInstance cardToDiscard;
        List<CardInstance> eligibleDeadwood = deadwood.stream()
                .filter(c -> forbiddenCardId == null || !c.getInstanceId().equals(forbiddenCardId))
                .toList();

        if (!eligibleDeadwood.isEmpty()) {
            List<CardInstance> sortedDeadwood = new ArrayList<>(eligibleDeadwood);
            sortedDeadwood.sort((c1, c2) -> {
                int score1 = calculateDiscardDesirability(c1, view, cutCard, nextPlayerId, deckCount);
                int score2 = calculateDiscardDesirability(c2, view, cutCard, nextPlayerId, deckCount);
                return Integer.compare(score2, score1);
            });

            if (difficulty == BotDifficulty.EASY && sortedDeadwood.size() > 1 && random.nextDouble() < 0.25) {
                cardToDiscard = sortedDeadwood.get(random.nextInt(sortedDeadwood.size()));
            } else {
                cardToDiscard = sortedDeadwood.get(0);
            }
        } else {
            cardToDiscard = hand.stream()
                    .filter(c -> forbiddenCardId == null || !c.getInstanceId().equals(forbiddenCardId))
                    .filter(c -> !c.isPrintedJoker() && !c.getCard().isWildJoker(cutCard))
                    .max(Comparator.comparingInt(c -> calculateDiscardDesirability(c, view, cutCard, nextPlayerId, deckCount)))
                    .orElseGet(() -> hand.stream()
                            .filter(c -> forbiddenCardId == null || !c.getInstanceId().equals(forbiddenCardId))
                            .findFirst()
                            .orElse(hand.get(hand.size() - 1)));
        }

        return new DiscardCommand(cmdId, view.gameId(), playerId, cardToDiscard.getInstanceId(), now);
    }

    /**
     * Picks the discard that leaves the closest declarable 13-card hand ({@link HandSolver.Solution}),
     * measuring connectors strictly against free/unmelded cards, rewarding 1-away waits, shedding high deadwood
     * under late-game / elimination pressure, and avoiding feeding opponents (or preferring passed safe cards).
     */
    private CardInstance chooseDiscard(
            PlayerGameView view,
            Card cutCard,
            String forbiddenCardId,
            String nextPlayerId,
            int deckCount,
            RummyRules rules
    ) {
        List<CardInstance> hand = view.hand();
        HandSolver solver = new HandSolver(hand, cutCard);
        HandSolver.Solution fullSol = solver.solve(solver.fullMask());
        RiskProfile risk = computeRiskProfile(view, rules, cutCard, fullSol.hasPure());
        int printedPerDeck = rules != null ? rules.getPrintedJokersPerDeck() : 1;
        List<Card> knownOpponentCards = knownOpponentHeldCards();
        BotInference.UnseenDeck unseenDeck = BotInference.UnseenDeck.from(
                hand, view.discardHistory(), knownOpponentCards, cutCard, deckCount, printedPerDeck);

        // When the hand is capped at max penalty (e.g. >= 80 pts in 13-card) and lacks a pure sequence,
        // shaving 100 -> 90 saves 0 cash: maximize pure-sequence formation instead of shedding connectors!
        int maxPenalty = rules != null ? rules.getMaximumPenalty() : 80;
        int fullRawPts = hand.stream().mapToInt(ci -> ci.getCard().points(cutCard)).sum();
        boolean prioritizePureForCap = difficulty == BotDifficulty.HARD && !fullSol.hasPure() && fullRawPts >= maxPenalty;

        Card forbiddenCard = null;
        if (forbiddenCardId != null) {
            for (CardInstance ci : hand) {
                if (forbiddenCardId.equals(ci.getInstanceId())) {
                    forbiddenCard = ci.getCard();
                    break;
                }
            }
        }
        final Card drawnOpenCard = (view.isDrawnFromDiscard() && forbiddenCard != null && !forbiddenCard.isPrintedJoker())
                ? forbiddenCard
                : null;

        int fullUnmeldedCount = Integer.bitCount(fullSol.freeMask());
        CardInstance best = null;
        double bestCost = Double.MAX_VALUE;
        List<int[]> closeCands = (difficulty == BotDifficulty.HARD) ? new ArrayList<>() : null;
        List<Double> closeCosts = (difficulty == BotDifficulty.HARD) ? new ArrayList<>() : null;
        for (int i = 0; i < hand.size(); i++) {
            CardInstance c = hand.get(i);
            if (c.getInstanceId().equals(forbiddenCardId) || c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)) {
                continue;
            }
            if (drawnOpenCard != null && !c.isPrintedJoker() && c.getCard().equals(drawnOpenCard)) {
                continue;
            }
            int candMask = solver.without(i);
            HandSolver.Solution sol = solver.solve(candMask);
            List<CardInstance> freeOnly = solver.cardsInMask(sol.freeMask());
            List<CardInstance> connectorPool = new ArrayList<>(freeOnly.size() + 1);
            connectorPool.addAll(freeOnly);
            connectorPool.add(c);

            int connScore = HandEvaluator.calculateConnectorScore(
                    c, connectorPool, hand, knownOpponentCards, cutCard, view.discardHistory(), deckCount,
                    false, !sol.hasPure());
            // Before forming a pure sequence, strongly protect consecutive suited run pairs over deadwood points
            if (!sol.hasPure() && connScore >= 10) {
                connScore += 10;
            }
            double rolloutBonus = 0.0;
            if (difficulty == BotDifficulty.HARD) {
                List<CardGroup> candGroups = (sol.hasPure() && sol.hasTwoSequences() && sol.unmeldedCount() == 1)
                        ? solver.bestGroups(candMask)
                        : List.of();
                rolloutBonus = BotInference.oneDrawExpectationBonus(sol, freeOnly, candGroups, unseenDeck, cutCard);
            }
            double oneAwayBonus = (sol.hasPure() && sol.hasTwoSequences() && sol.unmeldedCount() <= 2 && rolloutBonus <= 0.0)
                    ? -8.0
                    : 0.0;
            double dangerAdj = dangerAdjustment(c, nextPlayerId, risk.dangerWeight);
            double extraPtsWeight = (prioritizePureForCap && !sol.hasPure()) ? 0.0 : risk.extraPointsWeight;
            double extraHighCardShed = extraPtsWeight * c.getCard().points(cutCard);
            double breakPenalty = 0.0;
            if (difficulty == BotDifficulty.HARD) {
                if (fullSol.hasPure() && !sol.hasPure()) {
                    breakPenalty += 1000.0;
                }
                if (fullSol.hasTwoSequences() && !sol.hasTwoSequences()) {
                    breakPenalty += 500.0;
                }
                // Never break a completed meld/set (stranding 2+ extra cards) merely to avoid feeding an opponent.
                if (sol.unmeldedCount() - fullUnmeldedCount >= 2) {
                    breakPenalty += 250.0;
                }
            }

            // Apply dead-neighbor safety tiebreaker only in non-elimination games (Points & Deals);
            // Pool benchmarks proved strict point-shedding beats subtle tiebreaking across multi-deal eliminations.
            double safeTiebreak = (difficulty == BotDifficulty.HARD && view.eliminationThreshold() == 0)
                    ? BotInference.neighborhoodSafetyBonus(c, unseenDeck, cutCard)
                    : 0.0;
            double totalCost = sol.cost() + breakPenalty + connScore + dangerAdj + oneAwayBonus + rolloutBonus
                    - safeTiebreak - extraHighCardShed;
            if (closeCands != null) {
                closeCands.add(new int[] {i, candMask});
                closeCosts.add(totalCost);
            }
            if (totalCost < bestCost) {
                bestCost = totalCost;
                best = c;
            }
        }
        boolean protectSafetyPoints = difficulty == BotDifficulty.HARD
                && ((shouldHoldInDeals(view, rules) && dealsChipLead(view) > 0)
                || (view.eliminationThreshold() > 0 && (view.eliminationThreshold() - view.viewerCumulativeScore()) <= 60));
        if (!protectSafetyPoints && closeCands != null && closeCands.size() >= 2) {
            List<Integer> order = new ArrayList<>();
            for (int k = 0; k < closeCands.size(); k++) order.add(k);
            order.sort(Comparator.comparingDouble(closeCosts::get));
            double topCost = closeCosts.get(order.get(0));
            // Wide close-call lookahead (<= 6.5 cost, top 5 candidates): beat baseline HARD across 2P Points (+182),
            // 6P 1v5 Points (+293), and 2P Pool 101 (61-59) in mirrored pro-vs-pro benchmarks.
            final double closeGap = 6.5;
            if (closeCosts.get(order.get(1)) - topCost <= closeGap) {
                int limitCands = Math.min(5, order.size());
                List<Integer> evalHandIndices = new ArrayList<>(limitCands);
                List<Integer> evalMasks = new ArrayList<>(limitCands);
                for (int r = 0; r < limitCands; r++) {
                    int idx = order.get(r);
                    if (closeCosts.get(idx) - topCost > closeGap) break;
                    evalHandIndices.add(closeCands.get(idx)[0]);
                    evalMasks.add(closeCands.get(idx)[1]);
                }
                List<Card> sharedDrawTypes = new ArrayList<>();
                List<Integer> sharedDrawCounts = new ArrayList<>();
                collectCloseCallDrawCandidates(evalMasks, solver, unseenDeck, sharedDrawTypes, sharedDrawCounts);
                double bestLookahead = Double.MAX_VALUE;
                CardInstance bestLookCard = best;
                for (int r = 0; r < evalHandIndices.size(); r++) {
                    int idx = order.get(r);
                    double cCost = closeCosts.get(idx);
                    int handIdx = evalHandIndices.get(r);
                    int candMask = evalMasks.get(r);
                    double laScore = cCost + closeCallExpectationLookahead(
                            hand, handIdx, candMask, solver, unseenDeck, cutCard,
                            view.eliminationThreshold() == 0, sharedDrawTypes, sharedDrawCounts);
                    if (laScore < bestLookahead) {
                        bestLookahead = laScore;
                        bestLookCard = hand.get(handIdx);
                    }
                }
                best = bestLookCard;
            }
        }
        return best;
    }

    /**
     * Collects a single shared pool of plausible unseen draw cards across all close-call candidates
     * so every candidate is evaluated apples-to-apples without sampling bias toward one candidate's neighbors.
     */
    private static void collectCloseCallDrawCandidates(
            List<Integer> candMasks,
            HandSolver solver,
            BotInference.UnseenDeck unseenDeck,
            List<Card> drawnTypes,
            List<Integer> drawnCounts
    ) {
        boolean[][] seen = new boolean[com.rummy.engine.model.Suit.values().length][com.rummy.engine.model.Rank.values().length];
        for (int candMask : candMasks) {
            HandSolver.Solution baseSol = solver.solve(candMask);
            for (CardInstance fi : solver.cardsInMask(baseSol.freeMask())) {
                if (fi.isPrintedJoker()) continue;
                Card fc = fi.getCard();
                com.rummy.engine.model.Suit s = fc.suit();
                int ord = fc.rank().getOrder();
                for (int d = -2; d <= 2; d++) {
                    if (d == 0) continue;
                    int no = ord + d;
                    if (no < 1 || no > 13) continue;
                    addDrawCandidateIfUnseen(s, com.rummy.engine.model.Rank.values()[no - 1], unseenDeck, seen, drawnTypes, drawnCounts);
                }
                if (fc.rank() == com.rummy.engine.model.Rank.ACE) {
                    addDrawCandidateIfUnseen(s, com.rummy.engine.model.Rank.KING, unseenDeck, seen, drawnTypes, drawnCounts);
                    addDrawCandidateIfUnseen(s, com.rummy.engine.model.Rank.QUEEN, unseenDeck, seen, drawnTypes, drawnCounts);
                } else if (fc.rank() == com.rummy.engine.model.Rank.KING || fc.rank() == com.rummy.engine.model.Rank.QUEEN) {
                    addDrawCandidateIfUnseen(s, com.rummy.engine.model.Rank.ACE, unseenDeck, seen, drawnTypes, drawnCounts);
                }
                for (com.rummy.engine.model.Suit os : com.rummy.engine.model.Suit.values()) {
                    if (os != s) {
                        addDrawCandidateIfUnseen(os, fc.rank(), unseenDeck, seen, drawnTypes, drawnCounts);
                    }
                }
            }
        }
    }

    private static void addDrawCandidateIfUnseen(
            com.rummy.engine.model.Suit s,
            com.rummy.engine.model.Rank r,
            BotInference.UnseenDeck unseenDeck,
            boolean[][] seen,
            List<Card> drawnTypes,
            List<Integer> drawnCounts
    ) {
        if (!seen[s.ordinal()][r.ordinal()]) {
            int cnt = unseenDeck.unseenCopies(s, r);
            if (cnt > 0) {
                seen[s.ordinal()][r.ordinal()] = true;
                drawnTypes.add(Card.of(s, r));
                drawnCounts.add(cnt);
            }
        }
    }

    /**
     * Exact 1-draw expected-improvement lookahead used strictly to break close ties (&lt;= 3.5 cost)
     * among the top 2–3 discard candidates without disturbing clear-cut heuristic choices.
     */
    private static double closeCallExpectationLookahead(
            List<CardInstance> hand,
            int discardIdx,
            int candMask,
            HandSolver solver,
            BotInference.UnseenDeck unseenDeck,
            Card cutCard,
            boolean cashGame,
            List<Card> drawnTypes,
            List<Integer> drawnCounts
    ) {
        HandSolver.Solution baseSol = solver.solve(candMask);
        int totalUnseen = unseenDeck.totalUnseenCards();
        int jokersLeft = unseenDeck.remainingWildJokers();
        if (drawnTypes.isEmpty() && jokersLeft <= 0) {
            return 0.0;
        }
        List<CardInstance> base13 = new ArrayList<>(14);
        for (int i = 0; i < hand.size(); i++) {
            if (i != discardIdx) base13.add(hand.get(i));
        }
        double expectedImprovement = 0.0;
        int curCost = baseSol.cost();
        int maxChecks = Math.min(drawnTypes.size(), 18);
        for (int t = 0; t < maxChecks; t++) {
            Card drawCard = drawnTypes.get(t);
            int cnt = drawnCounts.get(t);
            base13.add(new CardInstance("LA_" + t, drawCard, 1));
            HandSolver laSolver = new HandSolver(base13, cutCard);
            int bestAfter = curCost;
            for (int d = 0; d < base13.size(); d++) {
                CardInstance dc = base13.get(d);
                if (dc.isPrintedJoker() || dc.getCard().isWildJoker(cutCard)) continue;
                int c = laSolver.cost(laSolver.without(d));
                if (c < bestAfter) bestAfter = c;
            }
            base13.remove(base13.size() - 1);
            int imp = Math.max(0, curCost - bestAfter);
            if (bestAfter == 0) imp += cashGame ? 20 : 25;
            expectedImprovement += ((double) cnt / totalUnseen) * imp;
        }
        if (jokersLeft > 0) {
            base13.add(new CardInstance("LA_J", Card.printedJoker(), 1));
            HandSolver laSolver = new HandSolver(base13, cutCard);
            int bestAfter = curCost;
            for (int d = 0; d < base13.size(); d++) {
                CardInstance dc = base13.get(d);
                if (dc.isPrintedJoker() || dc.getCard().isWildJoker(cutCard)) continue;
                int c = laSolver.cost(laSolver.without(d));
                if (c < bestAfter) bestAfter = c;
            }
            base13.remove(base13.size() - 1);
            int imp = Math.max(0, curCost - bestAfter);
            if (bestAfter == 0) imp += cashGame ? 20 : 25;
            expectedImprovement += ((double) jokersLeft / totalUnseen) * imp;
        }
        return -expectedImprovement * 1.25;
    }

    /**
     * Picks the strongest discard in 21-Card Rummy using {@link TwentyOneCardBotSolver}
     * (prioritizing 3 pure sequences / Tunnelas first, keeping Tunnela pairs, and applying
     * 3-deck 1-draw expectation rollout and dead 1-away trap avoidance).
     */
    private CardInstance chooseDiscard21(
            PlayerGameView view,
            Card cutCard,
            String forbiddenCardId,
            String nextPlayerId,
            int deckCount,
            RummyRules rules
    ) {
        List<CardInstance> hand = view.hand();
        TwentyOneCardBotSolver solver21 = new TwentyOneCardBotSolver(hand, cutCard);
        TwentyOneCardBotSolver.Evaluation baseline = solver21.evaluate(solver21.fullMask());
        RiskProfile risk = computeRiskProfile(view, rules, cutCard, baseline.pureCount() >= 3);
        int printedPerDeck = rules != null ? rules.getPrintedJokersPerDeck() : 2;
        List<Card> knownOpponentCards = knownOpponentHeldCards();
        BotInference.UnseenDeck unseenDeck = BotInference.UnseenDeck.from(
                hand, view.discardHistory(), knownOpponentCards, cutCard, deckCount, printedPerDeck);

        // When hand is capped at max penalty (e.g. >= 120 pts in 21-Card) and lacks 3 pure sequences,
        // shaving 150 -> 140 saves 0 cash: maximize pure-sequence/Tunnela formation instead of shedding connectors.
        int maxPenalty = rules != null ? rules.getMaximumPenalty() : 120;
        int fullRawPts = hand.stream().mapToInt(ci -> ci.getCard().points(cutCard)).sum();
        boolean prioritizePureForCap = difficulty == BotDifficulty.HARD
                && baseline.pureCount() < 3 && fullRawPts >= maxPenalty;

        Card forbiddenCard = null;
        if (forbiddenCardId != null) {
            for (CardInstance ci : hand) {
                if (forbiddenCardId.equals(ci.getInstanceId())) {
                    forbiddenCard = ci.getCard();
                    break;
                }
            }
        }
        final Card drawnOpenCard = (view.isDrawnFromDiscard() && forbiddenCard != null && !forbiddenCard.isPrintedJoker())
                ? forbiddenCard
                : null;

        CardInstance best = null;
        double bestCost = Double.MAX_VALUE;
        for (int i = 0; i < hand.size(); i++) {
            CardInstance c = hand.get(i);
            if (c.getInstanceId().equals(forbiddenCardId) || c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)) {
                continue;
            }
            if (drawnOpenCard != null && !c.isPrintedJoker() && c.getCard().equals(drawnOpenCard)) {
                continue;
            }
            TwentyOneCardBotSolver.Evaluation eval = solver21.evaluateWithout(i, baseline);
            List<CardInstance> freeOnly = solver21.cardsInMask(eval.freeMask());
            List<CardInstance> connectorPool = new ArrayList<>(freeOnly.size() + 1);
            connectorPool.addAll(freeOnly);
            connectorPool.add(c);

            int connScore = HandEvaluator.calculateConnectorScore(
                    c, connectorPool, hand, knownOpponentCards, cutCard, view.discardHistory(), deckCount,
                    true, eval.pureCount() < 3);
            if (eval.pureCount() < 3 && connScore >= 10) {
                connScore += 8;
            }
            double rolloutBonus = difficulty == BotDifficulty.HARD
                    ? BotInference.oneDrawExpectationBonus21(
                            eval, freeOnly,
                            (eval.pureCount() >= 3 && eval.unmeldedCount() == 1) ? eval.melds() : List.of(),
                            unseenDeck, cutCard)
                    : 0.0;
            double oneAwayBonus = (eval.pureCount() >= 3 && eval.unmeldedCount() <= 2 && rolloutBonus <= 0.0) ? -14.0 : 0.0;
            double dangerAdj = dangerAdjustment(c, nextPlayerId, risk.dangerWeight);
            double extraPtsWeight = (prioritizePureForCap && eval.pureCount() < 3) ? 0.0 : risk.extraPointsWeight;
            double extraHighCardShed = extraPtsWeight * c.getCard().points(cutCard);
            double breakPenalty = 0.0;
            if (difficulty == BotDifficulty.HARD) {
                if (eval.pureCount() < Math.min(3, baseline.pureCount())) {
                    breakPenalty += 1000.0;
                }
                if (eval.unmeldedCount() - baseline.unmeldedCount() >= 2) {
                    breakPenalty += 250.0;
                }
            }
            double safeTiebreak = (difficulty == BotDifficulty.HARD)
                    ? BotInference.neighborhoodSafetyBonus(c, unseenDeck, cutCard)
                    : 0.0;

            double totalCost = eval.cost() + breakPenalty + connScore + dangerAdj + oneAwayBonus + rolloutBonus
                    - safeTiebreak - extraHighCardShed;
            if (totalCost < bestCost) {
                bestCost = totalCost;
                best = c;
            }
        }
        return best;
    }

    private record RiskProfile(double dangerWeight, double extraPointsWeight) {}

    private RiskProfile computeRiskProfile(PlayerGameView view, RummyRules rules, Card cutCard) {
        return computeRiskProfile(view, rules, cutCard, true);
    }

    private RiskProfile computeRiskProfile(PlayerGameView view, RummyRules rules, Card cutCard, boolean viewerHasPure) {
        double dangerWeight = 0.30;
        double extraPointsWeight = 0.0;

        int limit = view.eliminationThreshold();
        int score = view.viewerCumulativeScore();
        boolean isDeals = rules != null && rules.isDealsGame();
        boolean anyOpenPick = opponentPicksByPlayer.values().stream().anyMatch(s -> !s.isEmpty());
        boolean opponentWarmingUp = opponentPicksByPlayer.values().stream().anyMatch(s -> s.size() >= 2);
        int activeOppCount = (int) view.opponents().stream()
                .filter(o -> o.status() == PlayerStatus.ACTIVE)
                .count();
        boolean crowded = difficulty == BotDifficulty.HARD && activeOppCount >= 3;
        boolean lateLowDiscard = BotInference.hasLateLowDiscardSignal(opponentDiscardsByPlayer, botTurnCountInDeal, cutCard);

        // At crowded tables (4–6P), defending against one downstream player protects only a fraction of the table;
        // dialing danger weight down preserves our own meld speed and reduces points lost.
        if (crowded) {
            dangerWeight = 0.16;
        }

        // Points Rummy (every point is a direct cash loss up to 80): shed isolated high deadwood proactively
        // when still lacking a pure sequence by turn 4+ or once an opponent starts picking from the open pile.
        if (difficulty == BotDifficulty.HARD && limit == 0 && !isDeals) {
            if (!viewerHasPure && botTurnCountInDeal >= 4) {
                extraPointsWeight = Math.max(extraPointsWeight, 0.22);
            } else if (anyOpenPick && botTurnCountInDeal >= 3) {
                extraPointsWeight = Math.max(extraPointsWeight, 0.14);
            }
        }

        if (difficulty == BotDifficulty.HARD && limit > 0) {
            int remaining = limit - score;
            int maxLoss = rules != null ? rules.getMaximumPenalty() : 80;
            if (remaining <= 35 || score >= limit * 0.70) {
                dangerWeight = 0.14;
                extraPointsWeight = 0.48;
            } else if (remaining <= maxLoss && (remaining <= 60 || botTurnCountInDeal >= 4 || opponentWarmingUp)) {
                // Within single-hand elimination range in Pool 101/201: shed isolated high deadwood early
                dangerWeight = 0.24;
                extraPointsWeight = 0.28;
            } else if (score <= limit * 0.25) {
                dangerWeight = crowded ? 0.22 : 0.42;
            }
            if (isAnyActiveOpponentInPoolBustZone(view) && remaining >= 40) {
                extraPointsWeight = Math.max(extraPointsWeight, 0.25);
            }
        }

        // Show-proximity / heads-up no-drop / late-game / deck-exhaustion urgency
        if (!view.manualDropAllowed() && (botTurnCountInDeal >= 5 || opponentWarmingUp)) {
            extraPointsWeight = Math.max(extraPointsWeight, 0.18);
        }
        if (botTurnCountInDeal >= 6 || opponentWarmingUp || lateLowDiscard) {
            dangerWeight += crowded ? 0.06 : 0.14;
            extraPointsWeight = Math.max(extraPointsWeight, lateLowDiscard ? 0.30 : 0.22);
        }
        if (view.closedDeckRemaining() > 0 && view.closedDeckRemaining() <= 8) {
            extraPointsWeight += 0.12;
        }

        // Deals Rummy final-round chip-lead pressure awareness (never sabotage melds or lower guard against leader)
        if (difficulty == BotDifficulty.HARD && shouldHoldInDeals(view, rules)) {
            long lead = dealsChipLead(view);
            if (lead < 0) {
                // Keep tight defense so leader cannot close cheaply, and never dump high connectors just to save losing points
                dangerWeight = Math.max(dangerWeight, 0.35);
                extraPointsWeight = 0.0;
            } else if (lead > 0) {
                if (lead <= 80 && !viewerHasPure) {
                    // Losing by >= lead forfeits the whole Deals match; keeping points strictly below lead wins it!
                    dangerWeight = Math.max(dangerWeight, 0.32);
                    extraPointsWeight = Math.max(extraPointsWeight, botTurnCountInDeal >= 4 ? 0.45 : 0.32);
                } else {
                    // Gentle safety bias: guard danger moderately and trim unmelded bricks without breaking winning hands
                    dangerWeight = Math.max(dangerWeight, lead > 20 ? 0.38 : 0.34);
                    extraPointsWeight = Math.max(extraPointsWeight, lead <= 60 ? 0.25 : 0.16);
                }
            }
        }
        return new RiskProfile(dangerWeight, extraPointsWeight);
    }

    private boolean isScoreMitigationUrgent(PlayerGameView view, Card cutCard) {
        boolean heavyOpenPicks = opponentPicksByPlayer.values().stream().anyMatch(s -> s.size() >= 3);
        int activeOppCount = (int) view.opponents().stream()
                .filter(o -> o.status() == PlayerStatus.ACTIVE)
                .count();
        boolean crowded = difficulty == BotDifficulty.HARD && activeOppCount >= 3;
        boolean lateLowDiscard = BotInference.hasLateLowDiscardSignal(opponentDiscardsByPlayer, botTurnCountInDeal, cutCard);
        boolean closeToRecycle = view.closedDeckRemaining() > 0 && view.closedDeckRemaining() <= 8;
        int limit = view.eliminationThreshold();
        int remaining = limit - view.viewerCumulativeScore();
        boolean tightPoolBuffer = limit > 0 && (remaining <= 45 || (remaining <= 65 && botTurnCountInDeal >= 4));
        return heavyOpenPicks || lateLowDiscard || closeToRecycle || tightPoolBuffer;
    }

    private boolean hasComfortablePoolKnockoutWindow(PlayerGameView view, RummyRules rules) {
        int limit = view.eliminationThreshold();
        if (limit <= 0) {
            return false;
        }
        int myRemaining = limit - view.viewerCumulativeScore();
        int middlePenalty = rules != null ? rules.getMiddleDropPenalty() : 40;
        return myRemaining >= middlePenalty && isAnyActiveOpponentInPoolBustZone(view);
    }

    private static long dealsChipLead(PlayerGameView view) {
        long myChips = view.viewerChipBalance();
        if (myChips <= 0 && view.standings() != null) {
            for (PlayerGameView.PlayerStanding st : view.standings()) {
                if (view.viewerPlayerId().equals(st.playerId())) {
                    myChips = st.chipBalance();
                    break;
                }
            }
        }
        if (myChips <= 0) {
            return 0L;
        }
        long maxOppChips = 0L;
        if (view.opponents() != null) {
            for (PlayerGameView.OpponentView opp : view.opponents()) {
                if (opp.status() != PlayerStatus.ELIMINATED) {
                    maxOppChips = Math.max(maxOppChips, opp.chipBalance());
                }
            }
        }
        if (maxOppChips <= 0 && view.standings() != null) {
            for (PlayerGameView.PlayerStanding st : view.standings()) {
                if (!view.viewerPlayerId().equals(st.playerId()) && !st.isEliminated()) {
                    maxOppChips = Math.max(maxOppChips, st.chipBalance());
                }
            }
        }
        return maxOppChips > 0 ? (myChips - maxOppChips) : 0L;
    }

    private static boolean shouldTakeCrowdedExtendedFirstDrop(PlayerGameView view, Card cutCard, RummyRules rules) {
        int firstDrop = rules.getFirstDropPenalty();
        if (firstDrop <= 0 || firstDrop >= rules.getMiddleDropPenalty()) {
            return false;
        }
        if (view.eliminationThreshold() > 0 && view.viewerCumulativeScore() + firstDrop >= view.eliminationThreshold()) {
            return false;
        }
        List<CardInstance> hand = view.hand();
        if (HandEvaluator.hasPureSequence(hand, cutCard, rules)) {
            return false;
        }
        long jokers = hand.stream().filter(c -> c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)).count();
        int pts = rules.scoreLosingHand(hand, cutCard);
        int consec = countConsecutiveSuited(hand);
        int suited = countSuitedRunLinks(hand);
        int sets = countSetPairings(hand);
        // 1,200-deal 6P EV: 0-joker >=65 (0/6 wins, -53.8 avg) and 1-joker >=70 (1/16 wins, -42.1 avg)
        if (jokers == 0 && pts >= 65 && consec <= 2 && suited <= 3 && sets <= 2) {
            return true;
        }
        return jokers == 1 && pts >= 70 && consec <= 1 && suited <= 2;
    }

    private static int countConsecutiveSuited(List<CardInstance> hand) {
        int c = 0;
        for (int i = 0; i < hand.size(); i++) {
            if (hand.get(i).isPrintedJoker()) continue;
            Card a = hand.get(i).getCard();
            for (int j = i + 1; j < hand.size(); j++) {
                if (hand.get(j).isPrintedJoker()) continue;
                Card b = hand.get(j).getCard();
                if (a.suit() == b.suit()) {
                    int d = Math.min(Math.abs(a.rank().getOrder() - b.rank().getOrder()),
                            Math.abs(a.rank().getAceHighOrder() - b.rank().getAceHighOrder()));
                    if (d == 1) c++;
                }
            }
        }
        return c;
    }

    private static int countSuitedRunLinks(List<CardInstance> hand) {
        int c = 0;
        for (int i = 0; i < hand.size(); i++) {
            if (hand.get(i).isPrintedJoker()) continue;
            Card a = hand.get(i).getCard();
            for (int j = i + 1; j < hand.size(); j++) {
                if (hand.get(j).isPrintedJoker()) continue;
                Card b = hand.get(j).getCard();
                if (a.suit() == b.suit()) {
                    int d = Math.min(Math.abs(a.rank().getOrder() - b.rank().getOrder()),
                            Math.abs(a.rank().getAceHighOrder() - b.rank().getAceHighOrder()));
                    if (d == 1 || d == 2) c++;
                }
            }
        }
        return c;
    }

    private static int countSetPairings(List<CardInstance> hand) {
        Map<com.rummy.engine.model.Rank, Set<com.rummy.engine.model.Suit>> m = new EnumMap<>(com.rummy.engine.model.Rank.class);
        for (CardInstance ci : hand) {
            if (!ci.isPrintedJoker()) {
                m.computeIfAbsent(ci.getCard().rank(), r -> EnumSet.noneOf(com.rummy.engine.model.Suit.class))
                        .add(ci.getCard().suit());
            }
        }
        int draws = 0;
        for (Set<com.rummy.engine.model.Suit> s : m.values()) {
            if (s.size() >= 2) draws += s.size() - 1;
        }
        return draws;
    }

    private static boolean isAnyActiveOpponentInPoolBustZone(PlayerGameView view) {
        int limit = view.eliminationThreshold();
        if (limit <= 0 || view.opponents() == null) {
            return false;
        }
        int bustCutoff = Math.max(1, limit - 25);
        for (PlayerGameView.OpponentView opp : view.opponents()) {
            if (opp.status() == PlayerStatus.ACTIVE && opp.cumulativeScore() >= bustCutoff) {
                return true;
            }
        }
        return false;
    }

    private double dangerAdjustment(CardInstance c, String nextPlayerId, double dangerWeight) {
        int danger = dangerScore(c, nextPlayerId);
        if (danger > 0) {
            return dangerWeight * danger;
        }
        if (nextPlayerId == null) {
            return 0.0;
        }
        boolean passed = nextPlayerPassedCard(nextPlayerId, c.getCard());
        boolean rejected = nextPlayerRejected(nextPlayerId, c.getCard());
        // Explicit downstream-rejected signal (-0.75) beats subtle unseen-neighbor tiebreaks without overruling real points
        if (passed) {
            return rejected ? -5.75 : -5.0;
        }
        return rejected ? -0.75 : 0.0;
    }

    private int dangerScore(CardInstance c, String nextPlayerId) {
        boolean ignoreNonNext = (difficulty == BotDifficulty.HARD);
        int danger = !opponentPicksByPlayer.isEmpty() && nextPlayerId != null
                ? (difficulty == BotDifficulty.HARD
                        ? BotInference.heatmapDangerRecency(c, opponentPicksByPlayer, opponentPickSeqByPlayer, publicEventSeq, nextPlayerId, ignoreNonNext)
                        : BotInference.heatmapDanger(c, opponentPicksByPlayer, nextPlayerId, ignoreNonNext))
                : HandEvaluator.calculateOpponentDangerScore(c, opponentPicks);
        if (danger > 0 && nextPlayerId != null) {
            if (nextPlayerRejected(nextPlayerId, c.getCard())) {
                danger /= 2;
            }
            if (nextPlayerPassedCard(nextPlayerId, c.getCard())) {
                danger /= 2;
            }
        }
        return danger;
    }

    private boolean hasNewerAdjacentPick(String playerId, Card card, int refSeq) {
        if (playerId == null || card == null || card.isPrintedJoker()) {
            return false;
        }
        Map<Card, Integer> pickSeqs = opponentPickSeqByPlayer.get(playerId);
        if (pickSeqs == null || pickSeqs.isEmpty()) {
            return false;
        }
        for (Map.Entry<Card, Integer> entry : pickSeqs.entrySet()) {
            if (entry.getValue() <= refSeq) {
                continue;
            }
            Card picked = entry.getKey();
            if (picked == null || picked.isPrintedJoker()) {
                continue;
            }
            if (picked.rank() == card.rank()) {
                return true;
            }
            if (picked.suit() == card.suit()) {
                int gapLow = Math.abs(picked.rank().getOrder() - card.rank().getOrder());
                int gapHigh = Math.abs(picked.rank().getAceHighOrder() - card.rank().getAceHighOrder());
                if (Math.min(gapLow, gapHigh) <= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean nextPlayerPassedCard(String playerId, Card card) {
        if (playerId == null || card == null) {
            return false;
        }
        Set<Card> passedCards = opponentPassedByPlayer.get(playerId);
        if (passedCards == null || !passedCards.contains(card)) {
            return false;
        }
        int passSeq = opponentPassSeqByPlayer.getOrDefault(playerId, Map.of()).getOrDefault(card, 0);
        return !hasNewerAdjacentPick(playerId, card, passSeq);
    }

    private boolean nextPlayerRejected(String playerId, Card card) {
        if (playerId == null || card == null) {
            return false;
        }
        Collection<Card> discards = opponentDiscardsByPlayer.get(playerId);
        if (discards == null) {
            return false;
        }
        Map<Card, Integer> discardSeqs = opponentDiscardSeqByPlayer.getOrDefault(playerId, Map.of());
        for (Card d : discards) {
            boolean matches = d.rank() == card.rank();
            if (!matches && d.suit() == card.suit()) {
                int gapLow = Math.abs(d.rank().getOrder() - card.rank().getOrder());
                int gapHigh = Math.abs(d.rank().getAceHighOrder() - card.rank().getAceHighOrder());
                matches = Math.min(gapLow, gapHigh) <= 1;
            }
            if (matches) {
                int discardSeq = discardSeqs.getOrDefault(d, 0);
                if (!hasNewerAdjacentPick(playerId, card, discardSeq)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean shouldHoldInDeals(PlayerGameView view, RummyRules rules) {
        return rules != null && rules.isDealsGame() && view.totalDeals() > 1 && view.dealNumber() >= view.totalDeals();
    }

    private int calculateDiscardDesirability(CardInstance c, PlayerGameView view, Card cutCard, String nextPlayerId, int deckCount) {
        int rawPts = c.getCard().points(cutCard);
        int connScore = HandEvaluator.calculateConnectorScore(c, view.hand(), cutCard, view.discardHistory(), deckCount);
        int danger = difficulty == BotDifficulty.EASY ? 0 : dangerScore(c, nextPlayerId);

        double pointsWeight = 2.0;
        double dangerWeight = 3.0;

        if (difficulty == BotDifficulty.HARD) {
            int score = view.viewerCumulativeScore();
            int limit = view.eliminationThreshold();
            if (limit > 0) {
                if (score >= limit * 0.75) {
                    pointsWeight = 3.5;
                    dangerWeight = 2.0;
                } else if (score <= limit * 0.25) {
                    pointsWeight = 1.0;
                    dangerWeight = 4.0;
                }
            }
        }

        return (int) (rawPts * pointsWeight) - connScore - (int) (danger * dangerWeight);
    }

    private String findNextActiveOpponentId(PlayerGameView view) {
        int viewerSeat = view.viewerSeatIndex();
        List<PlayerGameView.OpponentView> activeOpponents = view.opponents().stream()
                .filter(o -> o.status() == PlayerStatus.ACTIVE)
                .toList();
        if (activeOpponents.isEmpty()) {
            return null;
        }

        for (int step = 1; step < 6; step++) {
            int targetSeat = (viewerSeat + step) % 6;
            for (PlayerGameView.OpponentView opp : activeOpponents) {
                if (opp.seatIndex() == targetSeat) {
                    return opp.playerId();
                }
            }
        }
        return activeOpponents.get(0).playerId();
    }

    private HandEvaluator.EvaluationResult getCachedDeadwood(PlayerGameView view, Card cutCard) {
        List<String> ids = new ArrayList<>();
        for (CardInstance c : view.hand()) ids.add(c.getInstanceId());
        Collections.sort(ids);
        String currentState = String.join(",", ids);

        if (!currentState.equals(lastHandState) || cachedDeadwood == null) {
            lastHandState = currentState;
            cachedDeadwood = HandEvaluator.evaluateDeadwood(view.hand(), cutCard);
        }
        return cachedDeadwood;
    }

    public long getThinkTimeMillis(PlayerGameView view, RummyRules rules, int totalPlayers) {
        long thinkMillis;
        TurnPhase phase = view.turnPhase();

        if (phase == TurnPhase.AWAITING_DRAW) {
            thinkMillis = ThreadLocalRandom.current().nextLong(1000, 2500);
        } else {
            thinkMillis = ThreadLocalRandom.current().nextLong(1500, 3500);
        }

        if (difficulty == BotDifficulty.HARD) {
            thinkMillis = (long) (thinkMillis * 0.85);
        } else if (difficulty == BotDifficulty.EASY) {
            thinkMillis = (long) (thinkMillis * 1.3);
        }

        if (!view.hasTakenFirstTurn() && phase == TurnPhase.AWAITING_DRAW) {
            int cardsPerPlayer = rules != null ? rules.getCardsPerPlayer() : 13;
            int totalCards = totalPlayers * cardsPerPlayer;
            long dealDurationMs = Math.max(0, totalCards - 1) * 120L + 460L + 280L;
            long initialArrangementTime = ThreadLocalRandom.current().nextLong(3000, 5000);
            thinkMillis += dealDurationMs + initialArrangementTime;
        }

        int score = view.viewerCumulativeScore();
        int limit = view.eliminationThreshold();
        if (limit > 0 && score >= limit * 0.75) {
            thinkMillis += ThreadLocalRandom.current().nextLong(1500, 3000);
        }

        return thinkMillis;
    }
}
