package com.rummy.engine.bot;

import com.rummy.engine.model.Card;
import com.rummy.engine.model.CardInstance;
import com.rummy.engine.model.Rank;
import com.rummy.engine.model.Suit;
import com.rummy.engine.rules.CardGroup;
import com.rummy.engine.rules.GroupType;

import java.util.*;

/**
 * Exact unseen-deck card counting, 1-draw analytical expectation (expectimax over remaining copies),
 * and per-opponent danger/heatmap inference derived strictly from public table events.
 */
final class BotInference {

    private static final int SUIT_COUNT = Suit.values().length;
    private static final int RANK_COUNT = Rank.values().length;

    private BotInference() {}

    /**
     * Exact remaining copy counts of each suit/rank and jokers outside {@code hand} and {@code discardHistory}.
     */
    static final class UnseenDeck {
        private final int[][] copies = new int[SUIT_COUNT][RANK_COUNT];
        private final int remainingPrintedJokers;
        private final int remainingWildJokers;
        private final int totalUnseenCards;
        private final Card cutJoker;

        private UnseenDeck(
                List<CardInstance> hand,
                List<CardInstance> discardHistory,
                Collection<Card> extraKnownCards,
                Card cutJoker,
                int deckCount,
                int printedJokersPerDeck
        ) {
            this.cutJoker = cutJoker;
            int decks = Math.max(1, deckCount);
            int pjTotal = decks * Math.max(1, printedJokersPerDeck);

            for (int s = 0; s < SUIT_COUNT; s++) {
                Arrays.fill(copies[s], decks);
            }
            int pjSeen = 0;

            pjSeen += markSeen(hand, pjTotal);
            pjSeen += markSeen(discardHistory, pjTotal);
            pjSeen += markSeenCards(extraKnownCards, pjTotal - pjSeen);
            // The face-up cut wild joker card lies pinned beneath the closed deck for the entire deal.
            if (cutJoker != null) {
                pjSeen += markSingleCard(cutJoker, pjTotal - pjSeen);
            }

            this.remainingPrintedJokers = Math.max(0, pjTotal - pjSeen);
            int wildRankLeft = 0;
            if (cutJoker != null && !cutJoker.isPrintedJoker()) {
                int wr = cutJoker.rank().ordinal();
                for (int s = 0; s < SUIT_COUNT; s++) {
                    wildRankLeft += copies[s][wr];
                }
            }
            this.remainingWildJokers = this.remainingPrintedJokers + wildRankLeft;

            int sum = this.remainingPrintedJokers;
            for (int s = 0; s < SUIT_COUNT; s++) {
                for (int r = 0; r < RANK_COUNT; r++) {
                    sum += copies[s][r];
                }
            }
            this.totalUnseenCards = Math.max(1, sum);
        }

        private int markSeen(List<CardInstance> list, int pjCap) {
            if (list == null || list.isEmpty()) {
                return 0;
            }
            int pj = 0;
            for (CardInstance ci : list) {
                if (ci == null) continue;
                if (ci.isPrintedJoker()) {
                    if (pj < pjCap) pj++;
                } else {
                    Card c = ci.getCard();
                    int s = c.suit().ordinal();
                    int r = c.rank().ordinal();
                    if (copies[s][r] > 0) {
                        copies[s][r]--;
                    }
                }
            }
            return pj;
        }

        private int markSeenCards(Collection<Card> list, int pjRemaining) {
            if (list == null || list.isEmpty()) {
                return 0;
            }
            int pj = 0;
            for (Card c : list) {
                if (c == null) continue;
                pj += markSingleCard(c, pjRemaining - pj);
            }
            return pj;
        }

        private int markSingleCard(Card c, int pjRemaining) {
            if (c.isPrintedJoker()) {
                return pjRemaining > 0 ? 1 : 0;
            }
            int s = c.suit().ordinal();
            int r = c.rank().ordinal();
            if (copies[s][r] > 0) {
                copies[s][r]--;
            }
            return 0;
        }

        static UnseenDeck from(
                List<CardInstance> hand,
                List<CardInstance> discardHistory,
                Card cutJoker,
                int deckCount,
                int printedJokersPerDeck
        ) {
            return new UnseenDeck(hand, discardHistory, List.of(), cutJoker, deckCount, printedJokersPerDeck);
        }

        static UnseenDeck from(
                List<CardInstance> hand,
                List<CardInstance> discardHistory,
                Collection<Card> extraKnownCards,
                Card cutJoker,
                int deckCount,
                int printedJokersPerDeck
        ) {
            return new UnseenDeck(hand, discardHistory, extraKnownCards, cutJoker, deckCount, printedJokersPerDeck);
        }

        int unseenCopies(Suit suit, Rank rank) {
            if (suit == null || rank == null) return 0;
            return copies[suit.ordinal()][rank.ordinal()];
        }

        double weightedLiveOuts(Suit suit, Rank rank) {
            int count = unseenCopies(suit, rank);
            if (count <= 0) return 0.0;
            if (cutJoker != null && !cutJoker.isPrintedJoker() && rank == cutJoker.rank()) {
                return count * 0.55;
            }
            return count;
        }

        int remainingWildJokers() {
            return remainingWildJokers;
        }

        int totalUnseenCards() {
            return totalUnseenCards;
        }
    }

    /**
     * Computes a negative cost adjustment (bonus) reflecting the exact probability that the very next
     * unseen draw turns unmelded cards in {@code freeCards} into completed melds or a winning hand.
     */
    static double oneDrawExpectationBonus(
            HandSolver.Solution sol,
            List<CardInstance> freeCards,
            UnseenDeck deck,
            Card cutJoker
    ) {
        return oneDrawExpectationBonus(sol, freeCards, List.of(), deck, cutJoker);
    }

    static double oneDrawExpectationBonus(
            HandSolver.Solution sol,
            List<CardInstance> freeCards,
            List<CardGroup> groups,
            UnseenDeck deck,
            Card cutJoker
    ) {
        if (sol == null || deck == null) {
            return 0.0;
        }
        // 1-card leftover (e.g. 4 valid melds + 1 extra card): ANY card extending a meld or ANY joker wins immediately!
        if (sol.hasPure() && sol.hasTwoSequences() && sol.unmeldedCount() == 1 && groups != null && !groups.isEmpty()) {
            double extOuts = countMeldExtensionOuts(groups, deck, cutJoker);
            double jokerOuts = deck.remainingWildJokers() * 0.85;
            double finishOuts = extOuts + jokerOuts;
            if (finishOuts <= 0.5) {
                return 8.0;
            }
            return -Math.min(14.0, finishOuts * 1.45);
        }
        double pureWeight = !sol.hasPure() ? 2.4 : (!sol.hasTwoSequences() ? 1.7 : 1.15);
        double secondaryWeight = sol.hasPure() ? 0.95 : 0.35;
        boolean oneAway = sol.hasPure() && sol.hasTwoSequences() && sol.unmeldedCount() <= 2;
        return computeExpectationBonus(
                freeCards, deck, cutJoker, false, sol.hasPure(), pureWeight, secondaryWeight, oneAway, 35.0);
    }

    private static double countMeldExtensionOuts(List<CardGroup> groups, UnseenDeck deck, Card cutJoker) {
        boolean[][] counted = new boolean[SUIT_COUNT][RANK_COUNT];
        for (CardGroup group : groups) {
            if (group == null || group.size() < 3) continue;
            GroupType type = HandEvaluator.classifyCandidateGroup(group, cutJoker);
            if (type == GroupType.PURE_SEQUENCE || type == GroupType.IMPURE_SEQUENCE) {
                markSequenceExtensionOuts(group, cutJoker, counted);
            } else if (type == GroupType.SET && group.size() == 3) {
                markSetExtensionOuts(group, cutJoker, counted);
            }
        }
        double outs = 0.0;
        for (int s = 0; s < SUIT_COUNT; s++) {
            Suit suit = Suit.values()[s];
            for (int r = 0; r < RANK_COUNT; r++) {
                if (counted[s][r]) {
                    outs += deck.weightedLiveOuts(suit, Rank.values()[r]);
                }
            }
        }
        return outs;
    }

    private static void markSequenceExtensionOuts(CardGroup group, Card cutJoker, boolean[][] counted) {
        List<CardInstance> cards = group.getCards();
        boolean isPure = HandEvaluator.classifyCandidateGroup(group, cutJoker) == GroupType.PURE_SEQUENCE;
        List<Card> naturals = new ArrayList<>();
        int jokerCount = 0;
        for (CardInstance ci : cards) {
            if (!isPure && (ci.isPrintedJoker() || ci.getCard().isWildJoker(cutJoker))) {
                jokerCount++;
            } else if (!ci.isPrintedJoker()) {
                naturals.add(ci.getCard());
            }
        }
        if (naturals.isEmpty()) return;
        Suit suit = naturals.get(0).suit();
        if (suit == null) return;

        // Try both Ace-low and Ace-high interpretations; mark immediate adjacent ends if valid span fits.
        for (boolean aceHigh : new boolean[] {false, true}) {
            int minOrd = Integer.MAX_VALUE;
            int maxOrd = Integer.MIN_VALUE;
            Set<Integer> distinct = new HashSet<>();
            boolean dup = false;
            for (Card c : naturals) {
                int ord = aceHigh ? c.rank().getAceHighOrder() : c.rank().getOrder();
                if (!distinct.add(ord)) {
                    dup = true;
                    break;
                }
                minOrd = Math.min(minOrd, ord);
                maxOrd = Math.max(maxOrd, ord);
            }
            if (dup) continue;
            int span = maxOrd - minOrd + 1;
            int gaps = span - naturals.size();
            if (gaps <= jokerCount && span <= 13) {
                int slack = Math.max(0, jokerCount - gaps);
                int lowBound = Math.max(1, minOrd - 1 - slack);
                int highBound = Math.min(aceHigh ? 14 : 13, maxOrd + 1 + slack);
                for (int ord = lowBound; ord <= highBound; ord++) {
                    if (distinct.contains(ord)) continue;
                    Rank r = rankForAceOrder(ord);
                    if (r != null) {
                        counted[suit.ordinal()][r.ordinal()] = true;
                    }
                }
            }
        }
    }

    private static void markSetExtensionOuts(CardGroup group, Card cutJoker, boolean[][] counted) {
        Rank rank = null;
        boolean[] seenSuit = new boolean[SUIT_COUNT];
        for (CardInstance ci : group.getCards()) {
            if (ci.isPrintedJoker() || ci.getCard().isWildJoker(cutJoker)) continue;
            rank = ci.getCard().rank();
            seenSuit[ci.getCard().suit().ordinal()] = true;
        }
        if (rank == null) return;
        for (int s = 0; s < SUIT_COUNT; s++) {
            if (!seenSuit[s]) {
                counted[s][rank.ordinal()] = true;
            }
        }
    }

    /**
     * Variant of {@link #oneDrawExpectationBonus} for 21-Card Rummy, counting Tunnela pair outs as
     * pure outs, scaling probabilities to 3 decks, and detecting dead 1-away traps after 3 pures.
     */
    static double oneDrawExpectationBonus21(
            TwentyOneCardBotSolver.Evaluation eval,
            List<CardInstance> freeCards,
            UnseenDeck deck,
            Card cutJoker
    ) {
        if (eval == null) {
            return 0.0;
        }
        boolean hasThreePures = eval.pureCount() >= 3;
        double pureWeight = hasThreePures ? 1.25 : 2.4;
        double secondaryWeight = hasThreePures ? 0.95 : 0.25;
        boolean oneAway = hasThreePures && eval.unmeldedCount() <= 2;
        return computeExpectationBonus(
                freeCards, deck, cutJoker, true, hasThreePures, pureWeight, secondaryWeight, oneAway, 45.0);
    }

    static double oneDrawExpectationBonus21(
            TwentyOneCardBotSolver.Evaluation eval,
            List<CardInstance> freeCards,
            List<CardGroup> groups,
            UnseenDeck deck,
            Card cutJoker
    ) {
        if (eval == null || deck == null) {
            return 0.0;
        }
        if (eval.pureCount() >= 3 && eval.unmeldedCount() == 1 && groups != null && !groups.isEmpty()) {
            double extOuts = countMeldExtensionOuts(groups, deck, cutJoker);
            double jokerOuts = deck.remainingWildJokers() * 0.85;
            double finishOuts = extOuts + jokerOuts;
            if (finishOuts <= 0.5) {
                return 8.0;
            }
            return -Math.min(14.0, finishOuts * 1.45);
        }
        return oneDrawExpectationBonus21(eval, freeCards, deck, cutJoker);
    }

    private static double computeExpectationBonus(
            List<CardInstance> freeCards,
            UnseenDeck deck,
            Card cutJoker,
            boolean includeTunnela,
            boolean countJokerOuts,
            double pureWeight,
            double secondaryWeight,
            boolean isOneAway,
            double probScaleNumerator
    ) {
        if (freeCards == null || freeCards.size() < 2 || deck == null) {
            return 0.0;
        }

        boolean[][] pureOut = new boolean[SUIT_COUNT][RANK_COUNT];
        boolean[][] meldOut = new boolean[SUIT_COUNT][RANK_COUNT];
        boolean hasConnectablePairForJoker = false;

        int m = freeCards.size();
        for (int i = 0; i < m; i++) {
            CardInstance aInst = freeCards.get(i);
            if (aInst.isPrintedJoker()) continue;
            boolean aWild = aInst.getCard().isWildJoker(cutJoker);
            // Allow non-printed wild-rank cards to pair naturally in their own suit when building a pure sequence.
            if (aWild && countJokerOuts) continue;
            Card a = aInst.getCard();

            for (int j = i + 1; j < m; j++) {
                CardInstance bInst = freeCards.get(j);
                if (bInst.isPrintedJoker()) continue;
                boolean bWild = bInst.getCard().isWildJoker(cutJoker);
                if (bWild && countJokerOuts) continue;
                Card b = bInst.getCard();

                if (a.suit() == b.suit()) {
                    int dLow = Math.abs(a.rank().getOrder() - b.rank().getOrder());
                    int dHigh = Math.abs(a.rank().getAceHighOrder() - b.rank().getAceHighOrder());
                    int d = Math.min(dLow, dHigh);

                    if (d == 0 && includeTunnela) {
                        markPureOut(pureOut, a.suit(), a.rank());
                    } else if (d == 1) {
                        if (!aWild && !bWild) {
                            hasConnectablePairForJoker = true;
                        }
                        boolean useAceHigh = dHigh == 1 && dLow > 1;
                        int minOrd = useAceHigh
                                ? Math.min(a.rank().getAceHighOrder(), b.rank().getAceHighOrder())
                                : Math.min(a.rank().getOrder(), b.rank().getOrder());
                        int maxOrd = useAceHigh
                                ? Math.max(a.rank().getAceHighOrder(), b.rank().getAceHighOrder())
                                : Math.max(a.rank().getOrder(), b.rank().getOrder());
                        markPureOut(pureOut, a.suit(), rankForAceOrder(minOrd - 1));
                        markPureOut(pureOut, a.suit(), rankForAceOrder(maxOrd + 1));
                    } else if (d == 2) {
                        if (!aWild && !bWild) {
                            hasConnectablePairForJoker = true;
                        }
                        Rank gap;
                        if (dHigh == 2 && (a.rank() == Rank.ACE || b.rank() == Rank.ACE)) {
                            gap = Rank.KING;
                        } else {
                            int minOrder = Math.min(a.rank().getOrder(), b.rank().getOrder());
                            gap = (minOrder >= 1 && minOrder <= 11) ? Rank.values()[minOrder] : null;
                        }
                        markPureOut(pureOut, a.suit(), gap);
                    }
                } else if (!aWild && !bWild && a.rank() == b.rank()) {
                    hasConnectablePairForJoker = true;
                    for (Suit s : Suit.values()) {
                        if (s != a.suit() && s != b.suit()) {
                            meldOut[s.ordinal()][a.rank().ordinal()] = true;
                        }
                    }
                }
            }
        }

        double pureExpected = 0.0;
        double secondaryExpected = 0.0;
        for (int s = 0; s < SUIT_COUNT; s++) {
            Suit suit = Suit.values()[s];
            for (int r = 0; r < RANK_COUNT; r++) {
                Rank rank = Rank.values()[r];
                if (pureOut[s][r]) {
                    pureExpected += deck.weightedLiveOuts(suit, rank);
                } else if (meldOut[s][r]) {
                    secondaryExpected += deck.weightedLiveOuts(suit, rank);
                }
            }
        }

        double totalOuts = pureExpected + secondaryExpected;
        double jokerOuts = (countJokerOuts && hasConnectablePairForJoker) ? deck.remainingWildJokers() * 0.75 : 0.0;

        double weightedValue = pureExpected * pureWeight + (secondaryExpected + jokerOuts) * secondaryWeight;

        // One-away live trap detector: unmelded <= 2 with 0 live outs should lose the fake 1-away illusion
        if (isOneAway) {
            double finishOuts = totalOuts + jokerOuts;
            if (finishOuts <= 0.5) {
                return 8.0; // Dead 1-away trap penalty!
            }
            weightedValue += Math.min(10.0, finishOuts * 1.4);
        }

        double expectedProbScale = probScaleNumerator / deck.totalUnseenCards();
        return -Math.min(14.0, weightedValue * expectedProbScale);
    }

    /**
     * Gentle safe-discard tiebreaker favoring cards whose adjacent same-suit neighbors and other-suit
     * twins are mostly dead (already visible in hand, discards, cutJoker, or opponent-held picks).
     * Returns 0.0 (wide-open middle card) up to ~1.5 (completely dead card).
     */
    static double neighborhoodSafetyBonus(CardInstance candidate, UnseenDeck deck, Card cutJoker) {
        if (candidate == null || candidate.isPrintedJoker() || deck == null || candidate.getCard().isWildJoker(cutJoker)) {
            return 0.0;
        }
        Card c = candidate.getCard();
        Suit s = c.suit();
        Rank r = c.rank();
        double liveNeighbors = 0.0;

        for (int ord : new int[] {r.getOrder() - 1, r.getOrder() + 1}) {
            Rank nr = rankForAceOrder(ord);
            if (nr != null) liveNeighbors += deck.unseenCopies(s, nr);
        }
        if (r == Rank.ACE) liveNeighbors += deck.unseenCopies(s, Rank.KING);
        if (r == Rank.KING) liveNeighbors += deck.unseenCopies(s, Rank.ACE);
        for (int ord : new int[] {r.getOrder() - 2, r.getOrder() + 2}) {
            Rank nr = rankForAceOrder(ord);
            if (nr != null) liveNeighbors += 0.5 * deck.unseenCopies(s, nr);
        }
        for (Suit os : Suit.values()) {
            if (os != s) liveNeighbors += 0.65 * deck.unseenCopies(os, r);
        }
        return Math.max(0.0, 1.5 - liveNeighbors * 0.14);
    }

    /**
     * Computes opponent-weighted danger including cluster extension signals.
     * In Rummy only the immediate next clockwise player can pick a discarded card,
     * so callers targeting downstream defense can pass {@code ignoreNonNext = true}.
     */
    static int heatmapDanger(
            CardInstance candidate,
            Map<String, Set<Card>> picksByPlayer,
            String nextPlayerId
    ) {
        return heatmapDanger(candidate, picksByPlayer, nextPlayerId, false);
    }

    static int heatmapDanger(
            CardInstance candidate,
            Map<String, Set<Card>> picksByPlayer,
            String nextPlayerId,
            boolean ignoreNonNext
    ) {
        if (candidate == null || candidate.isPrintedJoker() || picksByPlayer == null || picksByPlayer.isEmpty()) {
            return 0;
        }
        Card card = candidate.getCard();
        int maxDanger = 0;

        for (Map.Entry<String, Set<Card>> entry : picksByPlayer.entrySet()) {
            String oppId = entry.getKey();
            Set<Card> picks = entry.getValue();
            if (picks == null || picks.isEmpty()) continue;

            boolean isNext = nextPlayerId != null && nextPlayerId.equals(oppId);
            if (ignoreNonNext && !isNext) continue;
            double baseMult = isNext ? 2.5 : 0.85;

            int suitNearCount = 0;
            int localDanger = 0;
            for (Card pick : picks) {
                if (pick == null || pick.isPrintedJoker()) continue;
                if (card.suit() == pick.suit()) {
                    int d = Math.min(
                            Math.abs(card.rank().getOrder() - pick.rank().getOrder()),
                            Math.abs(card.rank().getAceHighOrder() - pick.rank().getAceHighOrder())
                    );
                    if (d == 1) {
                        suitNearCount++;
                        localDanger = Math.max(localDanger, 40);
                    } else if (d == 2) {
                        suitNearCount++;
                        localDanger = Math.max(localDanger, 20);
                    } else if (d == 3) {
                        suitNearCount++;
                    }
                } else if (card.rank() == pick.rank()) {
                    localDanger = Math.max(localDanger, 25);
                }
            }
            // Active sequence cluster in same suit amplifies meld-extension danger
            if (suitNearCount >= 2 && localDanger > 0) {
                localDanger = (int) Math.round(localDanger * 1.2);
            }
            maxDanger = Math.max(maxDanger, (int) Math.round(localDanger * baseMult));
        }
        return maxDanger;
    }

    static int heatmapDangerRecency(
            CardInstance candidate,
            Map<String, Set<Card>> picksByPlayer,
            Map<String, Map<Card, Integer>> pickSeqByPlayer,
            int currentSeq,
            String nextPlayerId,
            boolean ignoreNonNext
    ) {
        if (candidate == null || candidate.isPrintedJoker() || picksByPlayer == null || picksByPlayer.isEmpty()) {
            return 0;
        }
        Card card = candidate.getCard();
        int maxDanger = 0;

        for (Map.Entry<String, Set<Card>> entry : picksByPlayer.entrySet()) {
            String oppId = entry.getKey();
            Set<Card> picks = entry.getValue();
            if (picks == null || picks.isEmpty()) continue;

            boolean isNext = nextPlayerId != null && nextPlayerId.equals(oppId);
            if (ignoreNonNext && !isNext) continue;
            double baseMult = isNext ? 2.5 : 0.85;
            Map<Card, Integer> seqs = pickSeqByPlayer != null ? pickSeqByPlayer.getOrDefault(oppId, Map.of()) : Map.of();

            int suitNearCount = 0;
            int localDanger = 0;
            for (Card pick : picks) {
                if (pick == null || pick.isPrintedJoker()) continue;
                int age = Math.max(0, currentSeq - seqs.getOrDefault(pick, currentSeq));
                double recMult = age <= 4 ? 1.35 : (age >= 12 ? 0.70 : 1.0);
                if (card.suit() == pick.suit()) {
                    int d = Math.min(
                            Math.abs(card.rank().getOrder() - pick.rank().getOrder()),
                            Math.abs(card.rank().getAceHighOrder() - pick.rank().getAceHighOrder())
                    );
                    if (d == 1) {
                        suitNearCount++;
                        localDanger = Math.max(localDanger, (int) Math.round(40 * recMult));
                    } else if (d == 2) {
                        suitNearCount++;
                        localDanger = Math.max(localDanger, (int) Math.round(20 * recMult));
                    } else if (d == 3) {
                        suitNearCount++;
                    }
                } else if (card.rank() == pick.rank()) {
                    localDanger = Math.max(localDanger, (int) Math.round(25 * recMult));
                }
            }
            if (suitNearCount >= 2 && localDanger > 0) {
                localDanger = (int) Math.round(localDanger * 1.2);
            }
            maxDanger = Math.max(maxDanger, (int) Math.round(localDanger * baseMult));
        }
        return maxDanger;
    }

    /**
     * Checks whether any opponent threw a low/medium card (&lt;= 5 pts) on turn 5+, signalling a near-show hand.
     */
    static boolean hasLateLowDiscardSignal(Map<String, List<Card>> discardsByPlayer, int currentTurn, Card cutJoker) {
        if (currentTurn < 5 || discardsByPlayer == null || discardsByPlayer.isEmpty()) {
            return false;
        }
        for (List<Card> list : discardsByPlayer.values()) {
            if (list == null || list.size() < 4) continue;
            for (int i = 3; i < list.size(); i++) {
                Card c = list.get(i);
                if (c != null && !c.isPrintedJoker() && !c.isWildJoker(cutJoker) && c.points(cutJoker) <= 5) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void markPureOut(boolean[][] pureOut, Suit s, Rank r) {
        if (s != null && r != null) {
            pureOut[s.ordinal()][r.ordinal()] = true;
        }
    }

    private static Rank rankForAceOrder(int order) {
        if (order == 14) return Rank.ACE;
        if (order < 1 || order > 13) return null;
        return Rank.values()[order - 1];
    }
}
