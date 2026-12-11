package com.rummy.engine.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free RNG fairness & distribution telemetry for auditing shuffled Rummy deals.
 */
public final class RngAuditMetrics {

    private static final RngAuditMetrics GLOBAL = new RngAuditMetrics();

    private final LongAdder totalDeals = new LongAdder();
    private final LongAdder totalRecycleShuffles = new LongAdder();
    private final AtomicLongArray cutJokerRankCounts = new AtomicLongArray(Rank.values().length);
    private final LongAdder cutJokerPrintedCount = new LongAdder();
    private final LongAdder dealtCardsTotal = new LongAdder();
    private final LongAdder dealtPrintedJokersTotal = new LongAdder();
    private final LongAdder dealtAdjacentPairs = new LongAdder();
    private final LongAdder dealtAdjacentSameRankPairs = new LongAdder();
    private final LongAdder dealtAdjacentConsecutiveSuitedPairs = new LongAdder();

    public static RngAuditMetrics global() {
        return GLOBAL;
    }

    public void recordDeal(CardInstance cutJoker, List<List<CardInstance>> dealtHands) {
        totalDeals.increment();
        if (cutJoker != null) {
            if (cutJoker.isPrintedJoker()) {
                cutJokerPrintedCount.increment();
            } else {
                cutJokerRankCounts.incrementAndGet(cutJoker.getCard().rank().ordinal());
            }
        }
        if (dealtHands != null) {
            for (List<CardInstance> hand : dealtHands) {
                if (hand == null) {
                    continue;
                }
                for (int i = 0; i < hand.size(); i++) {
                    CardInstance curr = hand.get(i);
                    dealtCardsTotal.increment();
                    if (curr.isPrintedJoker()) {
                        dealtPrintedJokersTotal.increment();
                    }
                    if (i > 0) {
                        dealtAdjacentPairs.increment();
                        CardInstance prev = hand.get(i - 1);
                        if (!curr.isPrintedJoker() && !prev.isPrintedJoker()) {
                            if (curr.getCard().rank() == prev.getCard().rank()) {
                                dealtAdjacentSameRankPairs.increment();
                            }
                            if (curr.getCard().suit() == prev.getCard().suit()
                                    && Math.abs(curr.getCard().rank().getOrder() - prev.getCard().rank().getOrder()) == 1) {
                                dealtAdjacentConsecutiveSuitedPairs.increment();
                            }
                        }
                    }
                }
            }
        }
    }

    public void recordRecycleShuffle() {
        totalRecycleShuffles.increment();
    }

    /** Computes Pearson chi-square statistic across the 13 standard cut-joker ranks (df = 12). */
    public double cutJokerRankChiSquare() {
        long totalStandard = 0L;
        int numRanks = Rank.values().length;
        for (int i = 0; i < numRanks; i++) {
            totalStandard += cutJokerRankCounts.get(i);
        }
        if (totalStandard == 0L) {
            return 0.0;
        }
        double expected = (double) totalStandard / numRanks;
        double chiSq = 0.0;
        for (int i = 0; i < numRanks; i++) {
            double diff = cutJokerRankCounts.get(i) - expected;
            chiSq += (diff * diff) / expected;
        }
        return Math.round(chiSq * 100.0) / 100.0;
    }

    public AuditSnapshot snapshot() {
        Map<String, Long> dist = new LinkedHashMap<>();
        Rank[] ranks = Rank.values();
        for (int i = 0; i < ranks.length; i++) {
            dist.put(ranks[i].getSymbol(), cutJokerRankCounts.get(i));
        }
        long pairs = dealtAdjacentPairs.sum();
        double sameRankRate = pairs > 0 ? (double) dealtAdjacentSameRankPairs.sum() / pairs : 0.0;
        double consecSuitedRate = pairs > 0 ? (double) dealtAdjacentConsecutiveSuitedPairs.sum() / pairs : 0.0;
        return new AuditSnapshot(
                CryptoRandom.algorithmName(),
                totalDeals.sum(),
                totalRecycleShuffles.sum(),
                cutJokerPrintedCount.sum(),
                dist,
                cutJokerRankChiSquare(),
                dealtCardsTotal.sum(),
                dealtPrintedJokersTotal.sum(),
                Math.round(sameRankRate * 10_000.0) / 10_000.0,
                Math.round(consecSuitedRate * 10_000.0) / 10_000.0
        );
    }

    public record AuditSnapshot(
            String rngAlgorithm,
            long totalDealsShuffled,
            long totalRecycleShuffles,
            long cutJokerPrintedCount,
            Map<String, Long> cutJokerRankDistribution,
            double cutJokerRankChiSquare,
            long dealtCardsTotal,
            long dealtPrintedJokersTotal,
            double adjacentSameRankPairRate,
            double adjacentConsecutiveSuitedPairRate
    ) {}
}
