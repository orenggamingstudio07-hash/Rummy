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
        this.difficulty = difficulty != null ? difficulty : BotDifficulty.MEDIUM;
        this.random = random;
        this.opponentPicks = ConcurrentHashMap.newKeySet();
        this.opponentPicksByPlayer = new ConcurrentHashMap<>();
        this.opponentDiscardsByPlayer = new ConcurrentHashMap<>();
        this.opponentPassedByPlayer = new ConcurrentHashMap<>();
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
                opponentPicksByPlayer.computeIfAbsent(opponentPlayerId,
                        k -> ConcurrentHashMap.newKeySet()).add(card);
            }
        }
    }

    /**
     * Records a card an opponent threw away in chronological order.
     */
    public void recordOpponentDiscard(String opponentPlayerId, Card card) {
        if (opponentPlayerId != null && card != null && !card.isPrintedJoker()) {
            opponentDiscardsByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> new CopyOnWriteArrayList<>()).add(card);
        }
    }

    /**
     * Records a pickable open discard card that an opponent explicitly passed over (drew from closed deck instead).
     */
    public void recordOpponentPass(String opponentPlayerId, Card ignoredOpenCard) {
        if (opponentPlayerId != null && ignoredOpenCard != null && !ignoredOpenCard.isPrintedJoker()) {
            opponentPassedByPlayer.computeIfAbsent(opponentPlayerId,
                    k -> ConcurrentHashMap.newKeySet()).add(ignoredOpenCard);
        }
    }

    /** Resets the memory of opponent table actions at the start of each new deal. */
    public void resetDealMemory() {
        opponentPicks.clear();
        opponentPicksByPlayer.clear();
        opponentDiscardsByPlayer.clear();
        opponentPassedByPlayer.clear();
        botTurnCountInDeal = 0;
        lastHandState = "";
        cachedDeadwood = null;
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
                long chipLead = dealsChipLead(view);
                if (HandEvaluator.shouldTakeDealsProtectiveDrop(view.hand(), cutCard, rules,
                        chipLead, view.dealNumber(), view.totalDeals(), contenderCount)) {
                    return new DropCommand(cmdId, view.gameId(), playerId, now);
                }
            }

            boolean opponentInBustZone = isAnyActiveOpponentInPoolBustZone(view);
            if (manualDropAllowed && view.hasTakenFirstTurn() && difficulty != BotDifficulty.EASY && !shouldHoldInDeals(view, rules)
                    && !opponentInBustZone) {
                if (HandEvaluator.shouldTakeMiddleDrop(view.hand(), cutCard, rules, view.viewerCumulativeScore(),
                        view.eliminationThreshold(), botTurnCountInDeal, activeOpponents)
                        && random.nextDouble() >= DROP_HESITATION) {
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
                            && BotInference.heatmapDanger(topDiscard, opponentPicksByPlayer, nextPlayerId) >= 80;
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
                                rushKnockout)) {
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
            boolean rushKnockout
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
        RiskProfile risk = computeRiskProfile(view, rules, cutCard);
        int printedPerDeck = rules != null ? rules.getPrintedJokersPerDeck() : 1;
        BotInference.UnseenDeck unseenDeck = BotInference.UnseenDeck.from(
                hand, view.discardHistory(), cutCard, deckCount, printedPerDeck);

        CardInstance best = null;
        double bestCost = Double.MAX_VALUE;
        for (int i = 0; i < hand.size(); i++) {
            CardInstance c = hand.get(i);
            if (c.getInstanceId().equals(forbiddenCardId) || c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)) {
                continue;
            }
            HandSolver.Solution sol = solver.solve(solver.without(i));
            List<CardInstance> freeOnly = solver.cardsInMask(sol.freeMask());
            List<CardInstance> connectorPool = new ArrayList<>(freeOnly.size() + 1);
            connectorPool.addAll(freeOnly);
            connectorPool.add(c);

            int connScore = HandEvaluator.calculateConnectorScore(
                    c, connectorPool, hand, cutCard, view.discardHistory(), deckCount, false);
            // Before forming a pure sequence, strongly protect consecutive suited run pairs over deadwood points
            if (!sol.hasPure() && connScore >= 10) {
                connScore += 10;
            }
            double rolloutBonus = difficulty == BotDifficulty.HARD
                    ? BotInference.oneDrawExpectationBonus(sol, freeOnly, unseenDeck, cutCard)
                    : 0.0;
            double oneAwayBonus = (sol.hasPure() && sol.hasTwoSequences() && sol.unmeldedCount() <= 2 && rolloutBonus <= 0.0)
                    ? -8.0
                    : 0.0;
            double dangerAdj = dangerAdjustment(c, nextPlayerId, risk.dangerWeight);
            double extraHighCardShed = risk.extraPointsWeight * c.getCard().points(cutCard);

            double totalCost = sol.cost() + connScore + dangerAdj + oneAwayBonus + rolloutBonus - extraHighCardShed;
            if (totalCost < bestCost) {
                bestCost = totalCost;
                best = c;
            }
        }
        return best;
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
        RiskProfile risk = computeRiskProfile(view, rules, cutCard);
        int printedPerDeck = rules != null ? rules.getPrintedJokersPerDeck() : 2;
        BotInference.UnseenDeck unseenDeck = BotInference.UnseenDeck.from(
                hand, view.discardHistory(), cutCard, deckCount, printedPerDeck);

        CardInstance best = null;
        double bestCost = Double.MAX_VALUE;
        for (int i = 0; i < hand.size(); i++) {
            CardInstance c = hand.get(i);
            if (c.getInstanceId().equals(forbiddenCardId) || c.isPrintedJoker() || c.getCard().isWildJoker(cutCard)) {
                continue;
            }
            TwentyOneCardBotSolver.Evaluation eval = solver21.evaluateWithout(i, baseline);
            List<CardInstance> freeOnly = solver21.cardsInMask(eval.freeMask());
            List<CardInstance> connectorPool = new ArrayList<>(freeOnly.size() + 1);
            connectorPool.addAll(freeOnly);
            connectorPool.add(c);

            int connScore = HandEvaluator.calculateConnectorScore(
                    c, connectorPool, hand, cutCard, view.discardHistory(), deckCount, true);
            if (eval.pureCount() < 3 && connScore >= 10) {
                connScore += 8;
            }
            double rolloutBonus = difficulty == BotDifficulty.HARD
                    ? BotInference.oneDrawExpectationBonus21(eval, freeOnly, unseenDeck, cutCard)
                    : 0.0;
            double oneAwayBonus = (eval.pureCount() >= 3 && eval.unmeldedCount() <= 2 && rolloutBonus <= 0.0) ? -14.0 : 0.0;
            double dangerAdj = dangerAdjustment(c, nextPlayerId, risk.dangerWeight);
            double extraHighCardShed = risk.extraPointsWeight * c.getCard().points(cutCard);

            double totalCost = eval.cost() + connScore + dangerAdj + oneAwayBonus + rolloutBonus - extraHighCardShed;
            if (totalCost < bestCost) {
                bestCost = totalCost;
                best = c;
            }
        }
        return best;
    }

    private record RiskProfile(double dangerWeight, double extraPointsWeight) {}

    private RiskProfile computeRiskProfile(PlayerGameView view, RummyRules rules, Card cutCard) {
        double dangerWeight = 0.30;
        double extraPointsWeight = 0.0;

        int limit = view.eliminationThreshold();
        int score = view.viewerCumulativeScore();
        boolean opponentWarmingUp = opponentPicksByPlayer.values().stream().anyMatch(s -> s.size() >= 2);
        boolean lateLowDiscard = BotInference.hasLateLowDiscardSignal(opponentDiscardsByPlayer, botTurnCountInDeal, cutCard);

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
                dangerWeight = 0.42;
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
            dangerWeight += 0.14;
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
                // Gentle safety bias: guard danger moderately and trim unmelded bricks without breaking winning hands
                dangerWeight = Math.max(dangerWeight, lead > 20 ? 0.38 : 0.34);
                extraPointsWeight = Math.max(extraPointsWeight, lead <= 60 ? 0.25 : 0.16);
            }
        }
        return new RiskProfile(dangerWeight, extraPointsWeight);
    }

    private boolean isScoreMitigationUrgent(PlayerGameView view, Card cutCard) {
        boolean heavyOpenPicks = opponentPicksByPlayer.values().stream().anyMatch(s -> s.size() >= 3);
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
        boolean passed = nextPlayerPassedCard(c.getCard(), opponentPassedByPlayer.get(nextPlayerId));
        boolean rejected = nextPlayerRejected(c.getCard(), opponentDiscardsByPlayer.get(nextPlayerId));
        // Tiny tiebreaker (-0.25) so same-tier deadwood prefers rejected cards without overruling real point differences
        if (passed) {
            return rejected ? -5.25 : -5.0;
        }
        return rejected ? -0.25 : 0.0;
    }

    private int dangerScore(CardInstance c, String nextPlayerId) {
        int danger = !opponentPicksByPlayer.isEmpty() && nextPlayerId != null
                ? BotInference.heatmapDanger(c, opponentPicksByPlayer, nextPlayerId)
                : HandEvaluator.calculateOpponentDangerScore(c, opponentPicks);
        if (danger > 0 && nextPlayerId != null) {
            if (nextPlayerRejected(c.getCard(), opponentDiscardsByPlayer.get(nextPlayerId))) {
                danger /= 2;
            }
            if (nextPlayerPassedCard(c.getCard(), opponentPassedByPlayer.get(nextPlayerId))) {
                danger /= 2;
            }
        }
        return danger;
    }

    private static boolean nextPlayerPassedCard(Card card, Set<Card> passedCards) {
        if (passedCards == null || passedCards.isEmpty()) {
            return false;
        }
        return passedCards.contains(card);
    }

    private static boolean nextPlayerRejected(Card card, Collection<Card> discards) {
        if (discards == null) {
            return false;
        }
        for (Card d : discards) {
            if (d.rank() == card.rank()) {
                return true;
            }
            if (d.suit() == card.suit()) {
                int gapLow = Math.abs(d.rank().getOrder() - card.rank().getOrder());
                int gapHigh = Math.abs(d.rank().getAceHighOrder() - card.rank().getAceHighOrder());
                if (Math.min(gapLow, gapHigh) <= 1) {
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
