package com.rummy.engine.bot;

import com.rummy.engine.model.Card;
import com.rummy.engine.model.CardInstance;
import com.rummy.engine.model.Rank;
import com.rummy.engine.model.Suit;
import com.rummy.engine.rules.CardGroup;
import com.rummy.engine.rules.GroupType;
import com.rummy.engine.rules.RummyRules;
import com.rummy.engine.rules.TwentyOneCardRummyRules;

import java.util.*;

/**
 * Dedicated bitmask branch-and-bound solver for 21-Card Indian Rummy (up to 31 cards, 3 decks).
 * Prioritizes reaching the required 3 Pure Sequences / Tunnelas first, then minimizes deadwood
 * using {@link TwentyOneCardRummyRules} scoring (where non-pure melds only exempt points once
 * 3 pure sequences are present).
 */
final class TwentyOneCardBotSolver {

    private static final int MISSING_PURE_WEIGHT = 35;
    private static final int MAX_PURE_DFS_NODES = 650;
    private static final int MAX_OTHER_DFS_NODES = 500;
    private static final int MAX_DECLARE_PHASE2_CHECKS = 400;

    record Evaluation(
            int cost,
            int freeMask,
            int unmeldedCount,
            int pureCount,
            int usedMask,
            List<CardGroup> melds
    ) {}

    private record MeldCandidate(
            int mask,
            GroupType type,
            int cardCount,
            int totalPoints,
            CardGroup group
    ) {}

    /**
     * Secondary meld template decoupling natural cards ({@code naturalMask}) from specific joker
     * slots ({@code jokersNeeded}), so multi-joker 21-card hands can pair any free jokers cleanly.
     */
    private record SecondaryTemplate(
            int naturalMask,
            int jokersNeeded,
            GroupType type,
            int cardCount,
            int naturalPoints
    ) {}

    private final List<CardInstance> cards;
    private final Card cutJoker;
    private final int fullMask;
    private final int allJokersMask;
    private final int[] cardPoints;
    private final List<Integer> jokerIndices;
    private final List<MeldCandidate> pureCandidates;
    private final List<SecondaryTemplate> secondaryTemplates;

    TwentyOneCardBotSolver(List<CardInstance> hand, Card cutJoker) {
        this.cards = List.copyOf(hand);
        if (cards.size() > 30) {
            throw new IllegalArgumentException("TwentyOneCardBotSolver supports at most 30 cards");
        }
        this.cutJoker = cutJoker;
        int n = cards.size();
        this.fullMask = (1 << n) - 1;
        this.cardPoints = new int[n];
        List<Integer> jIndices = new ArrayList<>();
        int jMask = 0;
        for (int i = 0; i < n; i++) {
            CardInstance ci = cards.get(i);
            cardPoints[i] = ci.getCard().points(cutJoker);
            if (ci.isPrintedJoker() || ci.getCard().isWildJoker(cutJoker)) {
                jIndices.add(i);
                jMask |= (1 << i);
            }
        }
        this.jokerIndices = List.copyOf(jIndices);
        this.allJokersMask = jMask;

        List<MeldCandidate> pure = new ArrayList<>();
        List<SecondaryTemplate> secondary = new ArrayList<>();
        buildCandidates(pure, secondary);
        this.pureCandidates = pure;
        this.secondaryTemplates = secondary;
    }

    int fullMask() {
        return fullMask;
    }

    int without(int index) {
        return fullMask & ~(1 << index);
    }

    int pureCandidateCount() {
        return pureCandidates.size();
    }

    /**
     * Evaluates {@code without(index)} reusing {@code baseline} in O(1) whenever card {@code index}
     * is already unmelded in {@code baseline}, falling back to re-search only for melded cards.
     */
    Evaluation evaluateWithout(int index, Evaluation baseline) {
        int bit = 1 << index;
        if ((baseline.usedMask() & bit) == 0) {
            int nextFree = baseline.freeMask() & ~bit;
            return new Evaluation(
                    Math.max(0, baseline.cost() - cardPoints[index]),
                    nextFree,
                    Integer.bitCount(nextFree),
                    baseline.pureCount(),
                    baseline.usedMask(),
                    baseline.melds()
            );
        }
        return evaluate(without(index));
    }

    List<CardInstance> cardsInMask(int subMask) {
        List<CardInstance> out = new ArrayList<>(Integer.bitCount(subMask));
        for (int m = subMask; m != 0; m &= m - 1) {
            out.add(cards.get(Integer.numberOfTrailingZeros(m)));
        }
        return out;
    }

    Evaluation evaluate(int subMask) {
        // 1. Collect applicable pure candidates inside subMask
        List<MeldCandidate> purePool = new ArrayList<>();
        for (MeldCandidate cand : pureCandidates) {
            if ((cand.mask() & ~subMask) == 0) {
                purePool.add(cand);
            }
        }

        // 2. Pre-filter secondary templates to naturals & jokers present in subMask
        int subNaturals = subMask & ~allJokersMask;
        int subJokersAvailable = Integer.bitCount(subMask & allJokersMask);
        List<SecondaryTemplate> secPool = new ArrayList<>();
        int secNatUnionMask = 0;
        for (SecondaryTemplate tmpl : secondaryTemplates) {
            if ((tmpl.naturalMask() & ~subNaturals) == 0 && tmpl.jokersNeeded() <= subJokersAvailable) {
                secPool.add(tmpl);
                if (tmpl.naturalMask() != 0) {
                    secNatUnionMask |= tmpl.naturalMask();
                }
            }
        }

        // 3. Find top pure-sequence / tunnela bases maximizing min(3, pureCount), plus a basis that preserves secondary sets/impures
        List<int[]> topBases = new ArrayList<>();
        findBestPureBases(purePool, secNatUnionMask, topBases);
        if (topBases.isEmpty()) {
            topBases.add(new int[] {0, 0}); // mask, pureCount
        }

        int bestCost = Integer.MAX_VALUE;
        int bestUsedMask = 0;
        int bestPureCount = 0;
        List<CardGroup> bestMelds = List.of();

        for (int[] base : topBases) {
            int pureUsedMask = base[0];
            int pureCount = base[1];
            int remainingMask = subMask & ~pureUsedMask;
            int remainingNaturals = remainingMask & ~allJokersMask;
            int remainingJokerMask = remainingMask & allJokersMask;

            BestSecondary sec = findBestSecondary(secPool, remainingNaturals, Integer.bitCount(remainingJokerMask));
            MaterializedSecondary realized = materializeSecondary(sec.picked(), remainingJokerMask);
            int totalUsedMask = pureUsedMask | realized.usedMask();
            int freeMask = subMask & ~totalUsedMask;
            int freeCount = Integer.bitCount(freeMask);

            int nonPureMeldedNaturalPts = sec.naturalPoints();
            int unmeldedPts = sumMaskPoints(freeMask);

            // Mirror TwentyOneCardRummyRules scoring: until 3 pure sequences exist, sets/impures still count as risk
            int losingPenaltyEstimate = pureCount >= 3
                    ? unmeldedPts
                    : unmeldedPts + (int) Math.round(nonPureMeldedNaturalPts * 0.65);

            int pureGapPenalty = Math.max(0, 3 - pureCount) * MISSING_PURE_WEIGHT;
            int effectiveCost = pureGapPenalty + losingPenaltyEstimate;

            if (effectiveCost < bestCost
                    || (effectiveCost == bestCost && freeCount < Integer.bitCount(subMask & ~bestUsedMask))) {
                bestCost = effectiveCost;
                bestUsedMask = totalUsedMask;
                bestPureCount = pureCount;
                bestMelds = combineMelds(purePool, pureUsedMask, realized.groups());
            }
        }

        int freeMask = subMask & ~bestUsedMask;
        return new Evaluation(bestCost, freeMask, Integer.bitCount(freeMask), bestPureCount, bestUsedMask, bestMelds);
    }

    Optional<List<CardGroup>> findDeclaration(int subMask, RummyRules rules) {
        List<MeldCandidate> purePool = new ArrayList<>();
        for (MeldCandidate c : pureCandidates) {
            if ((c.mask() & ~subMask) == 0) {
                purePool.add(c);
            }
        }
        if (purePool.size() < 3) {
            return Optional.empty();
        }
        // Prefer minimal 3-card pures first so multi-card runs can also split into 2+ pures
        purePool.sort(Comparator.comparingInt(MeldCandidate::cardCount)
                .thenComparingInt(MeldCandidate::totalPoints).reversed());

        int subNaturals = subMask & ~allJokersMask;
        int subJokersAvailable = Integer.bitCount(subMask & allJokersMask);
        List<SecondaryTemplate> secPool = new ArrayList<>();
        for (SecondaryTemplate t : secondaryTemplates) {
            if (t.naturalMask() != 0 && (t.naturalMask() & ~subNaturals) == 0 && t.jokersNeeded() <= subJokersAvailable) {
                secPool.add(t);
            }
        }

        int n = cards.size();
        @SuppressWarnings("unchecked")
        List<SecondaryTemplate>[] secByBit = new List[n];
        for (int i = 0; i < n; i++) {
            secByBit[i] = new ArrayList<>();
        }
        for (SecondaryTemplate t : secPool) {
            for (int m = t.naturalMask(); m != 0; m &= m - 1) {
                secByBit[Integer.numberOfTrailingZeros(m)].add(t);
            }
        }

        List<MeldCandidate> chosenPures = new ArrayList<>();
        int[] checksRemaining = new int[] {MAX_DECLARE_PHASE2_CHECKS};
        List<CardGroup> answer = searchDeclarationPures(
                purePool, 0, subMask, 0, 0, chosenPures, secByBit, rules, checksRemaining);
        return Optional.ofNullable(answer);
    }

    private List<CardGroup> searchDeclarationPures(
            List<MeldCandidate> purePool,
            int idx,
            int subMask,
            int pureUsedMask,
            int pureCount,
            List<MeldCandidate> chosenPures,
            List<SecondaryTemplate>[] secByBit,
            RummyRules rules,
            int[] checksRemaining
    ) {
        if (checksRemaining[0] <= 0) {
            return null;
        }
        if (pureCount >= 3) {
            checksRemaining[0]--;
            int remMask = subMask & ~pureUsedMask;
            int remNaturals = remMask & ~allJokersMask;
            int remJokerMask = remMask & allJokersMask;
            List<SecondaryTemplate> chosenSec = new ArrayList<>();
            int[] stepBudget = new int[] {1200};
            if (searchSecondaryCover(secByBit, remNaturals, Integer.bitCount(remJokerMask), chosenSec, stepBudget)) {
                List<CardGroup> assembled = buildDeclarationGroups(chosenPures, chosenSec, remJokerMask);
                if (assembled != null && rules.validateDeclaration(assembled, cutJoker).isValid()) {
                    return assembled;
                }
            }
        }
        if (pureCount + (purePool.size() - idx) < 3) {
            return null;
        }
        for (int i = idx; i < purePool.size() && checksRemaining[0] > 0; i++) {
            MeldCandidate cand = purePool.get(i);
            if ((pureUsedMask & cand.mask()) != 0) {
                continue;
            }
            chosenPures.add(cand);
            List<CardGroup> found = searchDeclarationPures(
                    purePool, i + 1, subMask, pureUsedMask | cand.mask(), pureCount + 1,
                    chosenPures, secByBit, rules, checksRemaining);
            if (found != null) {
                return found;
            }
            chosenPures.remove(chosenPures.size() - 1);
        }
        return null;
    }

    private boolean searchSecondaryCover(
            List<SecondaryTemplate>[] secByBit,
            int remNaturals,
            int remJokers,
            List<SecondaryTemplate> chosenSec,
            int[] stepBudget
    ) {
        if (stepBudget[0]-- <= 0) {
            return false;
        }
        if (remNaturals == 0) {
            // Leftover jokers can form an all-joker set (>=3) or be folded into existing impures/3-sets
            return remJokers == 0 || remJokers >= 3 || !chosenSec.isEmpty();
        }
        int low = Integer.numberOfTrailingZeros(remNaturals);
        for (SecondaryTemplate tmpl : secByBit[low]) {
            if ((tmpl.naturalMask() & remNaturals) != tmpl.naturalMask() || tmpl.jokersNeeded() > remJokers) {
                continue;
            }
            chosenSec.add(tmpl);
            if (searchSecondaryCover(
                    secByBit,
                    remNaturals ^ tmpl.naturalMask(),
                    remJokers - tmpl.jokersNeeded(),
                    chosenSec,
                    stepBudget)) {
                return true;
            }
            chosenSec.remove(chosenSec.size() - 1);
        }
        return false;
    }

    private List<CardGroup> buildDeclarationGroups(
            List<MeldCandidate> chosenPures,
            List<SecondaryTemplate> chosenSec,
            int remJokerMask
    ) {
        MaterializedSecondary realized = materializeSecondary(chosenSec, remJokerMask);
        List<CardGroup> groups = new ArrayList<>(chosenPures.size() + realized.groups().size() + 1);
        for (MeldCandidate p : chosenPures) {
            groups.add(p.group());
        }
        groups.addAll(realized.groups());

        int leftoverJokerMask = remJokerMask & ~realized.usedMask();
        if (leftoverJokerMask != 0) {
            List<CardInstance> extras = cardsInMask(leftoverJokerMask);
            if (extras.size() >= 3) {
                groups.add(CardGroup.of(extras));
            } else {
                // Fold 1-2 leftover jokers into an existing impure sequence or 3-card set if valid;
                // rules.validateDeclaration also accepts absorbed dangling jokers cleanly.
                groups.add(CardGroup.of(extras));
            }
        }
        return groups;
    }

    private void findBestPureBases(List<MeldCandidate> purePool, int secNatUnionMask, List<int[]> outTopBases) {
        if (purePool.isEmpty()) {
            return;
        }
        int[] bestGreedyScore = new int[] {-1};
        int[] bestGreedyMask = new int[] {0};
        int[] bestGreedyPure = new int[] {0};
        int[] bestPreserveScore = new int[] {Integer.MIN_VALUE};
        int[] bestPreserveMask = new int[] {0};
        int[] bestPreservePure = new int[] {0};
        int[] secondMask = new int[] {0};
        int[] secondPure = new int[] {0};
        int[] secondScore = new int[] {-1};
        int[] nodes = new int[] {0};

        dfsPure(purePool, 0, 0, 0, 0, secNatUnionMask, nodes,
                bestGreedyScore, bestGreedyMask, bestGreedyPure,
                bestPreserveScore, bestPreserveMask, bestPreservePure,
                secondScore, secondMask, secondPure);
        if (bestGreedyMask[0] != 0) {
            outTopBases.add(new int[] {bestGreedyMask[0], bestGreedyPure[0]});
        }
        if (bestPreserveMask[0] != 0 && bestPreserveMask[0] != bestGreedyMask[0]) {
            outTopBases.add(new int[] {bestPreserveMask[0], bestPreservePure[0]});
        }
        if (secondMask[0] != 0 && secondMask[0] != bestGreedyMask[0] && secondMask[0] != bestPreserveMask[0]) {
            outTopBases.add(new int[] {secondMask[0], secondPure[0]});
        }
    }

    private void dfsPure(
            List<MeldCandidate> purePool,
            int idx,
            int usedMask,
            int pureCount,
            int savedPts,
            int secNatUnionMask,
            int[] nodes,
            int[] bestGreedyScore,
            int[] bestGreedyMask,
            int[] bestGreedyPure,
            int[] bestPreserveScore,
            int[] bestPreserveMask,
            int[] bestPreservePure,
            int[] secondScore,
            int[] secondMask,
            int[] secondPure
    ) {
        if (nodes[0]++ > MAX_PURE_DFS_NODES) {
            return;
        }
        int basePriority = Math.min(3, pureCount) * 1000 + Math.min(5, pureCount) * 50;
        int greedyScore = basePriority + savedPts;
        if (greedyScore > bestGreedyScore[0]) {
            if (bestGreedyMask[0] != 0) {
                secondScore[0] = bestGreedyScore[0];
                secondMask[0] = bestGreedyMask[0];
                secondPure[0] = bestGreedyPure[0];
            }
            bestGreedyScore[0] = greedyScore;
            bestGreedyMask[0] = usedMask;
            bestGreedyPure[0] = pureCount;
        } else if (usedMask != bestGreedyMask[0] && greedyScore > secondScore[0]) {
            secondScore[0] = greedyScore;
            secondMask[0] = usedMask;
            secondPure[0] = pureCount;
        }

        // Preserve cards that also participate in secondary sets/impures, while still extending free pure runs
        int secConflictCost = 0;
        for (int m = usedMask & secNatUnionMask; m != 0; m &= m - 1) {
            secConflictCost += cardPoints[Integer.numberOfTrailingZeros(m)] * 4;
        }
        int preserveScore = basePriority - secConflictCost + savedPts;
        if (usedMask != 0 && preserveScore > bestPreserveScore[0]) {
            bestPreserveScore[0] = preserveScore;
            bestPreserveMask[0] = usedMask;
            bestPreservePure[0] = pureCount;
        }

        for (int i = idx; i < purePool.size(); i++) {
            MeldCandidate cand = purePool.get(i);
            if ((usedMask & cand.mask()) != 0) continue;
            dfsPure(
                    purePool,
                    i + 1,
                    usedMask | cand.mask(),
                    pureCount + 1,
                    savedPts + cand.totalPoints(),
                    secNatUnionMask,
                    nodes,
                    bestGreedyScore,
                    bestGreedyMask,
                    bestGreedyPure,
                    bestPreserveScore,
                    bestPreserveMask,
                    bestPreservePure,
                    secondScore,
                    secondMask,
                    secondPure
            );
        }
    }

    private record BestSecondary(int naturalMask, int naturalPoints, List<SecondaryTemplate> picked) {}

    private record MaterializedSecondary(int usedMask, List<CardGroup> groups) {}

    private MaterializedSecondary materializeSecondary(List<SecondaryTemplate> picked, int remainingJokerMask) {
        if (picked.isEmpty()) {
            return new MaterializedSecondary(0, List.of());
        }
        List<CardGroup> groups = new ArrayList<>(picked.size());
        int usedMask = 0;
        int remJokers = remainingJokerMask;

        for (SecondaryTemplate tmpl : picked) {
            List<CardInstance> members = cardsInMask(tmpl.naturalMask());
            usedMask |= tmpl.naturalMask();
            for (int j = 0; j < tmpl.jokersNeeded() && remJokers != 0; j++) {
                int jBit = Integer.lowestOneBit(remJokers);
                remJokers ^= jBit;
                usedMask |= jBit;
                members.add(cards.get(Integer.numberOfTrailingZeros(jBit)));
            }
            groups.add(CardGroup.of(members));
        }
        return new MaterializedSecondary(usedMask, groups);
    }

    private BestSecondary findBestSecondary(
            List<SecondaryTemplate> secPool,
            int remainingNaturalMask,
            int availableJokers
    ) {
        if (secPool.isEmpty() || (remainingNaturalMask == 0 && availableJokers < 3)) {
            return new BestSecondary(0, 0, List.of());
        }
        List<SecondaryTemplate> filtered = new ArrayList<>();
        for (SecondaryTemplate t : secPool) {
            if ((t.naturalMask() & ~remainingNaturalMask) == 0 && t.jokersNeeded() <= availableJokers) {
                filtered.add(t);
            }
        }
        if (filtered.isEmpty()) {
            return new BestSecondary(0, 0, List.of());
        }

        int[] bestScore = new int[] {0};
        int[] bestNatMask = new int[] {0};
        int[] bestPts = new int[] {0};
        List<SecondaryTemplate> bestPicked = new ArrayList<>();
        List<SecondaryTemplate> current = new ArrayList<>();
        int[] nodes = new int[] {0};

        dfsSecondary(filtered, 0, 0, 0, 0, 0, availableJokers, current, nodes, bestScore, bestNatMask, bestPts, bestPicked);
        return new BestSecondary(bestNatMask[0], bestPts[0], bestPicked);
    }

    private void dfsSecondary(
            List<SecondaryTemplate> pool,
            int idx,
            int usedNaturals,
            int usedJokers,
            int ptsSaved,
            int cardsUsed,
            int jokerBudget,
            List<SecondaryTemplate> current,
            int[] nodes,
            int[] bestScore,
            int[] bestNatMask,
            int[] bestPts,
            List<SecondaryTemplate> bestPicked
    ) {
        if (nodes[0]++ > MAX_OTHER_DFS_NODES) {
            return;
        }
        // Prefer saving maximum natural points & cards while spending minimal jokers per meld
        int score = ptsSaved * 8 + cardsUsed * 5 - usedJokers * 3;
        if (score > bestScore[0]) {
            bestScore[0] = score;
            bestNatMask[0] = usedNaturals;
            bestPts[0] = ptsSaved;
            bestPicked.clear();
            bestPicked.addAll(current);
        }
        for (int i = idx; i < pool.size(); i++) {
            SecondaryTemplate tmpl = pool.get(i);
            if ((usedNaturals & tmpl.naturalMask()) != 0 || usedJokers + tmpl.jokersNeeded() > jokerBudget) {
                continue;
            }
            current.add(tmpl);
            dfsSecondary(
                    pool,
                    i + 1,
                    usedNaturals | tmpl.naturalMask(),
                    usedJokers + tmpl.jokersNeeded(),
                    ptsSaved + tmpl.naturalPoints(),
                    cardsUsed + tmpl.cardCount(),
                    jokerBudget,
                    current,
                    nodes,
                    bestScore,
                    bestNatMask,
                    bestPts,
                    bestPicked
            );
            current.remove(current.size() - 1);
        }
    }

    private List<CardGroup> combineMelds(List<MeldCandidate> purePool, int pureUsedMask, List<CardGroup> secGroups) {
        List<CardGroup> result = new ArrayList<>();
        int covered = 0;
        for (MeldCandidate p : purePool) {
            if ((p.mask() & pureUsedMask) == p.mask() && (covered & p.mask()) == 0) {
                result.add(p.group());
                covered |= p.mask();
                if (covered == pureUsedMask) break;
            }
        }
        result.addAll(secGroups);
        return result;
    }

    private int sumMaskPoints(int mask) {
        int pts = 0;
        for (int m = mask; m != 0; m &= m - 1) {
            pts += cardPoints[Integer.numberOfTrailingZeros(m)];
        }
        return pts;
    }

    private void buildCandidates(List<MeldCandidate> pureOut, List<SecondaryTemplate> secondaryOut) {
        Set<Integer> seenPureMasks = new HashSet<>();
        Set<Long> seenSecKeys = new HashSet<>();
        int n = cards.size();

        // 1. Tunnelas (3 identical suited cards or 3 printed jokers)
        Map<String, List<Integer>> identicalBuckets = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            CardInstance c = cards.get(i);
            String key = c.isPrintedJoker() ? "PJ" : (c.getCard().suit().name() + ":" + c.getCard().rank().name());
            identicalBuckets.computeIfAbsent(key, k -> new ArrayList<>()).add(i);
        }
        for (List<Integer> list : identicalBuckets.values()) {
            if (list.size() >= 3) {
                int mask = (1 << list.get(0)) | (1 << list.get(1)) | (1 << list.get(2));
                tryAddPureCandidate(mask, seenPureMasks, pureOut);
            }
        }

        // 2. Pure sequences & Impure sequence templates per suit
        for (Suit suit : Suit.values()) {
            Map<Integer, List<Integer>> byOrder = new HashMap<>();
            List<Integer> naturalEntries = new ArrayList<>();

            for (int i = 0; i < n; i++) {
                CardInstance c = cards.get(i);
                if (c.isPrintedJoker() || c.getCard().suit() != suit) continue;
                int lowOrder = c.getCard().rank().getOrder();
                int highOrder = c.getCard().rank().getAceHighOrder();
                byOrder.computeIfAbsent(lowOrder, k -> new ArrayList<>()).add(i);
                if (highOrder != lowOrder) {
                    byOrder.computeIfAbsent(highOrder, k -> new ArrayList<>()).add(i);
                }
                if (!c.getCard().isWildJoker(cutJoker)) {
                    naturalEntries.add(i);
                }
            }

            // Pure runs len 3..5 (can include a suit wild joker when natural in run)
            for (int start = 1; start <= 12; start++) {
                for (int len = 3; len <= 5 && start + len - 1 <= 14; len++) {
                    List<List<Integer>> buckets = new ArrayList<>(len);
                    boolean valid = true;
                    for (int r = start; r < start + len; r++) {
                        List<Integer> b = byOrder.get(r);
                        if (b == null || b.isEmpty()) {
                            valid = false;
                            break;
                        }
                        buckets.add(b);
                    }
                    if (valid) {
                        addRunCombos(buckets, 0, 0, seenPureMasks, pureOut);
                    }
                }
            }

            // Impure sequence templates decoupled from specific joker indices
            if (!jokerIndices.isEmpty()) {
                for (int a = 0; a < naturalEntries.size(); a++) {
                    int ia = naturalEntries.get(a);
                    for (int b = a + 1; b < naturalEntries.size(); b++) {
                        int ib = naturalEntries.get(b);
                        int span = minAceAwareSpan(cards.get(ia), cards.get(ib));
                        if (span < 2 || span > 5) continue;
                        int needJokers = Math.max(1, span - 2);
                        int mask2 = (1 << ia) | (1 << ib);
                        tryAddSecondaryTemplate(mask2, needJokers, seenSecKeys, secondaryOut);
                        if (span <= 3 && needJokers == 1 && jokerIndices.size() >= 2) {
                            tryAddSecondaryTemplate(mask2, 2, seenSecKeys, secondaryOut);
                        }
                    }
                }
                // 3 naturals + 1 joker impure run (4-card)
                for (int a = 0; a < naturalEntries.size(); a++) {
                    int ia = naturalEntries.get(a);
                    for (int b = a + 1; b < naturalEntries.size(); b++) {
                        int ib = naturalEntries.get(b);
                        if (cards.get(ia).getRank() == cards.get(ib).getRank()) continue;
                        for (int c = b + 1; c < naturalEntries.size(); c++) {
                            int ic = naturalEntries.get(c);
                            if (minAceAwareSpan3(cards.get(ia), cards.get(ib), cards.get(ic)) <= 4) {
                                int mask3 = (1 << ia) | (1 << ib) | (1 << ic);
                                tryAddSecondaryTemplate(mask3, 1, seenSecKeys, secondaryOut);
                            }
                        }
                    }
                }
                if (jokerIndices.size() >= 2) {
                    for (int ia : naturalEntries) {
                        tryAddSecondaryTemplate(1 << ia, 2, seenSecKeys, secondaryOut);
                    }
                }
            }
        }

        // 3. Sets (distinct suits of same rank + 0..2 jokers, including 3+1 and 1+2)
        Map<Rank, Map<Suit, Integer>> byRankSuit = new EnumMap<>(Rank.class);
        for (int i = 0; i < n; i++) {
            CardInstance c = cards.get(i);
            if (c.isPrintedJoker() || c.getCard().isWildJoker(cutJoker)) continue;
            byRankSuit.computeIfAbsent(c.getCard().rank(), k -> new EnumMap<>(Suit.class))
                    .putIfAbsent(c.getCard().suit(), i);
        }
        for (Map<Suit, Integer> suitMap : byRankSuit.values()) {
            List<Integer> suitIdx = new ArrayList<>(suitMap.values());
            int m = suitIdx.size();
            if (m >= 4) {
                int mask4 = (1 << suitIdx.get(0)) | (1 << suitIdx.get(1)) | (1 << suitIdx.get(2)) | (1 << suitIdx.get(3));
                tryAddSecondaryTemplate(mask4, 0, seenSecKeys, secondaryOut);
            }
            if (m >= 3) {
                for (int a = 0; a < m; a++) {
                    for (int b = a + 1; b < m; b++) {
                        for (int c = b + 1; c < m; c++) {
                            int mask3 = (1 << suitIdx.get(a)) | (1 << suitIdx.get(b)) | (1 << suitIdx.get(c));
                            tryAddSecondaryTemplate(mask3, 0, seenSecKeys, secondaryOut);
                            if (!jokerIndices.isEmpty()) {
                                tryAddSecondaryTemplate(mask3, 1, seenSecKeys, secondaryOut);
                            }
                        }
                    }
                }
            }
            if (m >= 2 && !jokerIndices.isEmpty()) {
                for (int a = 0; a < m; a++) {
                    for (int b = a + 1; b < m; b++) {
                        int mask2 = (1 << suitIdx.get(a)) | (1 << suitIdx.get(b));
                        tryAddSecondaryTemplate(mask2, 1, seenSecKeys, secondaryOut);
                    }
                }
            }
        }

        // All-joker secondary melds (for mixed/leftover jokers when >= 3 free jokers exist)
        if (jokerIndices.size() >= 3) {
            secondaryOut.add(new SecondaryTemplate(0, 3, GroupType.SET, 3, 0));
        }
        if (jokerIndices.size() >= 4) {
            secondaryOut.add(new SecondaryTemplate(0, 4, GroupType.SET, 4, 0));
        }

        pureOut.sort((a, b) -> {
            int cmp = Integer.compare(b.totalPoints(), a.totalPoints());
            return cmp != 0 ? cmp : Integer.compare(b.cardCount(), a.cardCount());
        });
        secondaryOut.sort((a, b) -> {
            int cmp = Integer.compare(b.naturalPoints(), a.naturalPoints());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(b.cardCount(), a.cardCount());
            return cmp != 0 ? cmp : Integer.compare(a.jokersNeeded(), b.jokersNeeded());
        });
    }

    private static int minAceAwareSpan(CardInstance a, CardInstance b) {
        int spanLow = Math.abs(a.getRank().getOrder() - b.getRank().getOrder()) + 1;
        int spanHigh = Math.abs(a.getRank().getAceHighOrder() - b.getRank().getAceHighOrder()) + 1;
        return Math.min(spanLow, spanHigh);
    }

    private static int minAceAwareSpan3(CardInstance a, CardInstance b, CardInstance c) {
        int o1 = a.getRank().getOrder(), o2 = b.getRank().getOrder(), o3 = c.getRank().getOrder();
        int lowSpan = (o1 != o2 && o1 != o3 && o2 != o3)
                ? Math.max(o1, Math.max(o2, o3)) - Math.min(o1, Math.min(o2, o3)) + 1
                : Integer.MAX_VALUE;
        int h1 = a.getRank().getAceHighOrder(), h2 = b.getRank().getAceHighOrder(), h3 = c.getRank().getAceHighOrder();
        int highSpan = (h1 != h2 && h1 != h3 && h2 != h3)
                ? Math.max(h1, Math.max(h2, h3)) - Math.min(h1, Math.min(h2, h3)) + 1
                : Integer.MAX_VALUE;
        return Math.min(lowSpan, highSpan);
    }

    private void addRunCombos(
            List<List<Integer>> buckets,
            int pos,
            int mask,
            Set<Integer> seenMasks,
            List<MeldCandidate> pureOut
    ) {
        if (pos == buckets.size()) {
            tryAddPureCandidate(mask, seenMasks, pureOut);
            return;
        }
        List<Integer> opts = buckets.get(pos);
        int limit = Math.min(opts.size(), 2);
        for (int i = 0; i < limit; i++) {
            int idx = opts.get(i);
            if ((mask & (1 << idx)) == 0) {
                addRunCombos(buckets, pos + 1, mask | (1 << idx), seenMasks, pureOut);
            }
        }
    }

    private void tryAddPureCandidate(
            int mask,
            Set<Integer> seenMasks,
            List<MeldCandidate> pureOut
    ) {
        if (!seenMasks.add(mask)) {
            return;
        }
        List<CardInstance> members = cardsInMask(mask);
        CardGroup group = CardGroup.of(members);
        GroupType type = TwentyOneCardRummyRules.classifyGroup(group, cutJoker);
        if (type == GroupType.PURE_SEQUENCE) {
            pureOut.add(new MeldCandidate(mask, type, members.size(), sumMaskPoints(mask), group));
        }
    }

    private void tryAddSecondaryTemplate(
            int naturalMask,
            int jokersNeeded,
            Set<Long> seenKeys,
            List<SecondaryTemplate> secondaryOut
    ) {
        if (jokersNeeded < 0 || jokersNeeded > jokerIndices.size()) {
            return;
        }
        long key = (((long) naturalMask) << 4) | (jokersNeeded & 0xF);
        if (!seenKeys.add(key)) {
            return;
        }
        List<CardInstance> members = cardsInMask(naturalMask);
        int naturalPts = sumMaskPoints(naturalMask);
        for (int j = 0; j < jokersNeeded; j++) {
            members.add(cards.get(jokerIndices.get(j)));
        }
        GroupType type = TwentyOneCardRummyRules.classifyGroup(CardGroup.of(members), cutJoker);
        if (type == GroupType.IMPURE_SEQUENCE || type == GroupType.SET) {
            secondaryOut.add(new SecondaryTemplate(naturalMask, jokersNeeded, type, members.size(), naturalPts));
        }
    }
}
