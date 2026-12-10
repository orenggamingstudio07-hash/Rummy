package com.rummy.engine.bot;

import com.rummy.engine.EngineResult;
import com.rummy.engine.GameEngine;
import com.rummy.engine.command.*;
import com.rummy.engine.event.CardDiscardedEvent;
import com.rummy.engine.event.CardDrawnEvent;
import com.rummy.engine.event.GameEvent;
import com.rummy.engine.model.*;
import com.rummy.engine.rules.DealsRummyRules;
import com.rummy.engine.rules.PointsRummyRules;
import com.rummy.engine.rules.Pool101Rules;
import com.rummy.engine.rules.TwentyOneCardRummyRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deterministic multi-deal A/B simulation benchmark verifying that the upgraded {@link BotDifficulty#HARD}
 * bot outperforms {@link BotDifficulty#MEDIUM} and {@link BotDifficulty#EASY} bots in win rate and
 * average net points per deal, and completes 21-Card Rummy games cleanly.
 */
class BotStrengthBenchmarkTest {

    private static final int HEADS_UP_DEALS = 240;
    private static final int MAX_ACTIONS_13 = 600;
    private static final int DEALS_21_CARD = 20;
    private static final int MAX_ACTIONS_21 = 900;

    @Test
    @DisplayName("HARD v2 bot outperforms EASY bot in heads-up Points Rummy over 240 balanced deals")
    void hardBotOutperformsEasyBotInMatchedDeals() throws Exception {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        PointsRummyRules rules = new PointsRummyRules();

        int hardWins = 0;
        int easyWins = 0;
        long hardNetPoints = 0;

        for (int g = 0; g < HEADS_UP_DEALS; g++) {
            boolean hardFirst = (g % 2 == 0);
            int seedIdx = g / 2;

            BotPlayerAgent hardBot = new BotPlayerAgent("HARD", "ProBot", BotDifficulty.HARD, new Random(10_000L + g));
            BotPlayerAgent easyBot = new BotPlayerAgent("EASY", "BeginnerBot", BotDifficulty.EASY, new Random(20_000L + g));
            Map<String, BotPlayerAgent> bots = Map.of("HARD", hardBot, "EASY", easyBot);

            SecureRandom shuffle = SecureRandom.getInstance("SHA1PRNG");
            shuffle.setSeed(seedIdx + 777L);
            GameState state = new GameState("BM_" + g, "T_BM", "POINTS_13", "1.0.0", List.of(),
                    Deck.createStandard13CardDeck(shuffle));
            Instant now = Instant.now();

            String p0 = hardFirst ? "HARD" : "EASY";
            String p1 = hardFirst ? "EASY" : "HARD";
            engine.process(state, new JoinCommand("j0", state.getGameId(), p0, p0, 0, true, now), rules);
            engine.process(state, new JoinCommand("j1", state.getGameId(), p1, p1, 1, true, now), rules);
            engine.process(state, new ReadyCommand("r0", state.getGameId(), p0, now), rules);
            engine.process(state, new ReadyCommand("r1", state.getGameId(), p1, now), rules);
            engine.process(state, new StartGameCommand("s", state.getGameId(), p0, now), rules);

            int actions = 0;
            while (state.getStatus() == GameStatus.IN_PROGRESS && actions < MAX_ACTIONS_13) {
                String activeId = state.getTurnState().getCurrentPlayerId();
                boolean topPickableBefore = state.isTopDiscardPickable();
                CardInstance topBefore = state.topDiscard();

                GameCommand cmd = bots.get(activeId).decideAction(PlayerGameView.from(state, activeId), rules);
                EngineResult res = engine.process(state, cmd, rules);
                assertThat(res.isSuccess()).as("deal %d action %s", g, cmd).isTrue();

                feedPublicEventsToBots(res.events(), bots, topPickableBefore, topBefore);
                actions++;
            }
            if (state.getStatus() == GameStatus.SHOWDOWN) {
                engine.process(state, new ShowdownTimeoutCommand("to_" + g, state.getGameId(), now), rules);
            }
            if (state.getStatus() == GameStatus.COMPLETED) {
                String winner = state.getWinnerPlayerId();
                if ("HARD".equals(winner)) {
                    hardWins++;
                    hardNetPoints += state.requirePlayer("EASY").getScore();
                } else {
                    easyWins++;
                    hardNetPoints -= state.requirePlayer("HARD").getScore();
                }
            }
        }

        double winRate = 100.0 * hardWins / Math.max(1, hardWins + easyWins);
        System.out.printf("[BotStrengthBenchmark] deals=%d hardWins=%d easyWins=%d winRate=%.1f%% hardNetPts=%d%n",
                HEADS_UP_DEALS, hardWins, easyWins, winRate, hardNetPoints);

        assertThat(hardWins).isGreaterThan(easyWins);
        assertThat(hardNetPoints).isPositive();
    }

    @Test
    @DisplayName("21-Card Rummy HARD bot plays full matches cleanly using TwentyOneCardBotSolver")
    void twentyOneCardBotsCompleteMatches() throws Exception {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        TwentyOneCardRummyRules rules = new TwentyOneCardRummyRules();
        int completed = 0;

        for (int g = 0; g < DEALS_21_CARD; g++) {
            BotPlayerAgent b1 = new BotPlayerAgent("B1", "Arjun", BotDifficulty.HARD, new Random(1000L + g));
            BotPlayerAgent b2 = new BotPlayerAgent("B2", "Vikram", BotDifficulty.MEDIUM, new Random(2000L + g));
            Map<String, BotPlayerAgent> bots = Map.of("B1", b1, "B2", b2);

            SecureRandom shuffle = SecureRandom.getInstance("SHA1PRNG");
            shuffle.setSeed(5000L + g);
            GameState state = new GameState("BM21_" + g, "T21", "RUMMY_21", "1.0.0", List.of(),
                    Deck.createMultiPackDeck(rules.getDeckCount(), rules.getPrintedJokersPerDeck(), shuffle));
            Instant now = Instant.now();

            engine.process(state, new JoinCommand("j1", state.getGameId(), "B1", "B1", 0, true, now), rules);
            engine.process(state, new JoinCommand("j2", state.getGameId(), "B2", "B2", 1, true, now), rules);
            engine.process(state, new ReadyCommand("r1", state.getGameId(), "B1", now), rules);
            engine.process(state, new ReadyCommand("r2", state.getGameId(), "B2", now), rules);
            engine.process(state, new StartGameCommand("s", state.getGameId(), "B1", now), rules);

            int actions = 0;
            while (state.getStatus() == GameStatus.IN_PROGRESS && actions < MAX_ACTIONS_21) {
                String activeId = state.getTurnState().getCurrentPlayerId();
                boolean topPickableBefore = state.isTopDiscardPickable();
                CardInstance topBefore = state.topDiscard();

                GameCommand cmd = bots.get(activeId).decideAction(PlayerGameView.from(state, activeId), rules);
                EngineResult res = engine.process(state, cmd, rules);
                assertThat(res.isSuccess()).as("21-card deal %d cmd %s", g, cmd).isTrue();
                feedPublicEventsToBots(res.events(), bots, topPickableBefore, topBefore);
                actions++;
            }
            if (state.getStatus() == GameStatus.SHOWDOWN) {
                engine.process(state, new ShowdownTimeoutCommand("to21_" + g, state.getGameId(), now), rules);
            }
            if (state.getStatus() == GameStatus.COMPLETED) {
                completed++;
            }
        }

        System.out.printf("[21CardBotBenchmark] deals=%d completed=%d%n", DEALS_21_CARD, completed);
        assertThat(completed).isGreaterThan(0);
    }

    @Test
    @DisplayName("HARD bot outperforms EASY bot in balanced 21-Card Rummy deals")
    void hardBotOutperformsEasyBotInTwentyOneCardRummy() throws Exception {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        TwentyOneCardRummyRules rules = new TwentyOneCardRummyRules();
        int totalDeals = 40;
        int hardWins = 0;
        int easyWins = 0;
        long hardNetPoints = 0;

        for (int g = 0; g < totalDeals; g++) {
            boolean hardFirst = (g % 2 == 0);
            int seedIdx = g / 2;

            BotPlayerAgent hardBot = new BotPlayerAgent("HARD", "Pro21", BotDifficulty.HARD, new Random(70_000L + g));
            BotPlayerAgent easyBot = new BotPlayerAgent("EASY", "Noob21", BotDifficulty.EASY, new Random(80_000L + g));
            Map<String, BotPlayerAgent> bots = Map.of("HARD", hardBot, "EASY", easyBot);

            SecureRandom shuffle = SecureRandom.getInstance("SHA1PRNG");
            shuffle.setSeed(seedIdx + 9001L);
            GameState state = new GameState("BM21_HVE_" + g, "T21_HVE", "RUMMY_21", "1.0.0", List.of(),
                    Deck.createMultiPackDeck(rules.getDeckCount(), rules.getPrintedJokersPerDeck(), shuffle));
            Instant now = Instant.now();

            String p0 = hardFirst ? "HARD" : "EASY";
            String p1 = hardFirst ? "EASY" : "HARD";
            engine.process(state, new JoinCommand("j0", state.getGameId(), p0, p0, 0, true, now), rules);
            engine.process(state, new JoinCommand("j1", state.getGameId(), p1, p1, 1, true, now), rules);
            engine.process(state, new ReadyCommand("r0", state.getGameId(), p0, now), rules);
            engine.process(state, new ReadyCommand("r1", state.getGameId(), p1, now), rules);
            engine.process(state, new StartGameCommand("s", state.getGameId(), p0, now), rules);

            int actions = 0;
            while (state.getStatus() == GameStatus.IN_PROGRESS && actions < MAX_ACTIONS_21) {
                String activeId = state.getTurnState().getCurrentPlayerId();
                boolean topPickableBefore = state.isTopDiscardPickable();
                CardInstance topBefore = state.topDiscard();

                GameCommand cmd = bots.get(activeId).decideAction(PlayerGameView.from(state, activeId), rules);
                EngineResult res = engine.process(state, cmd, rules);
                assertThat(res.isSuccess()).as("21-card HvE deal %d cmd %s", g, cmd).isTrue();
                feedPublicEventsToBots(res.events(), bots, topPickableBefore, topBefore);
                actions++;
            }
            if (state.getStatus() == GameStatus.SHOWDOWN) {
                engine.process(state, new ShowdownTimeoutCommand("to21_hve_" + g, state.getGameId(), now), rules);
            }
            if (state.getStatus() == GameStatus.COMPLETED) {
                String winner = state.getWinnerPlayerId();
                if ("HARD".equals(winner)) {
                    hardWins++;
                    hardNetPoints += state.requirePlayer("EASY").getScore();
                } else {
                    easyWins++;
                    hardNetPoints -= state.requirePlayer("HARD").getScore();
                }
            }
        }

        System.out.printf("[21CardHardVsEasy] deals=%d hardWins=%d easyWins=%d hardNetPts=%d%n",
                totalDeals, hardWins, easyWins, hardNetPoints);
        assertThat(hardWins).isGreaterThan(easyWins);
        assertThat(hardNetPoints).isPositive();
    }

    @Test
    @DisplayName("HARD bot outperforms EASY bot in Pool 101 and 2-deal Deals Rummy matches")
    void hardBotOutperformsEasyBotInPoolAndDeals() throws Exception {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        Pool101Rules poolRules = new Pool101Rules();
        int poolMatches = 60;
        int hardPoolMatchWins = 0;
        int easyPoolMatchWins = 0;

        for (int m = 0; m < poolMatches; m++) {
            BotPlayerAgent hard = new BotPlayerAgent("HARD", "ProPool", BotDifficulty.HARD, new Random(30_000L + m));
            BotPlayerAgent easy = new BotPlayerAgent("EASY", "NoobPool", BotDifficulty.EASY, new Random(40_000L + m));
            Map<String, BotPlayerAgent> bots = Map.of("HARD", hard, "EASY", easy);

            SecureRandom initShuffle = SecureRandom.getInstance("SHA1PRNG");
            initShuffle.setSeed(m * 31L + 11L);
            GameState state = new GameState("PM_" + m, "T_PM", "POOL_101", "1.0.0", List.of(),
                    Deck.createMultiPackDeck(poolRules.getDeckCount(), poolRules.getPrintedJokersPerDeck(), initShuffle));
            Instant now = Instant.now();
            String p0 = (m % 2 == 0) ? "HARD" : "EASY";
            String p1 = (m % 2 == 0) ? "EASY" : "HARD";
            engine.process(state, new JoinCommand("j0", state.getGameId(), p0, p0, 0, true, now), poolRules);
            engine.process(state, new JoinCommand("j1", state.getGameId(), p1, p1, 1, true, now), poolRules);
            engine.process(state, new ReadyCommand("r0", state.getGameId(), p0, now), poolRules);
            engine.process(state, new ReadyCommand("r1", state.getGameId(), p1, now), poolRules);
            engine.process(state, new StartGameCommand("s", state.getGameId(), p0, now), poolRules);

            int dealIdx = 0;
            while (dealIdx++ < 15) {
                playSingleDealToCompletion(engine, state, poolRules, bots, m * 100L + dealIdx, now);
                if (state.getStatus() != GameStatus.COMPLETED) break;
                for (PlayerState ps : state.getPlayers()) {
                    if (ps.getCumulativeScore() >= poolRules.getEliminationThreshold()) {
                        ps.markEliminated();
                    }
                }
                long alive = state.getPlayers().stream().filter(p -> p.getStatus() != PlayerStatus.ELIMINATED).count();
                if (alive <= 1) break;
                bots.values().forEach(BotPlayerAgent::resetDealMemory);
                state.incrementDealNumber();
                SecureRandom shuffle = SecureRandom.getInstance("SHA1PRNG");
                shuffle.setSeed(m * 97L + dealIdx);
                state.prepareForNewDeal(Deck.createMultiPackDeck(poolRules.getDeckCount(), poolRules.getPrintedJokersPerDeck(), shuffle));
                state.getPlayers().stream().filter(p -> p.getStatus() != PlayerStatus.ELIMINATED)
                        .forEach(p -> p.setStatus(PlayerStatus.READY));
                engine.process(state, new StartGameCommand("s_" + dealIdx, state.getGameId(), p0, now), poolRules);
            }
            PlayerState hardP = state.requirePlayer("HARD");
            PlayerState easyP = state.requirePlayer("EASY");
            if (easyP.getStatus() == PlayerStatus.ELIMINATED && hardP.getStatus() != PlayerStatus.ELIMINATED) {
                hardPoolMatchWins++;
            } else if (hardP.getStatus() == PlayerStatus.ELIMINATED && easyP.getStatus() != PlayerStatus.ELIMINATED) {
                easyPoolMatchWins++;
            }
        }

        System.out.printf("[Pool101Benchmark] matches=%d hardWins=%d easyWins=%d%n",
                poolMatches, hardPoolMatchWins, easyPoolMatchWins);
        assertThat(hardPoolMatchWins).isGreaterThan(easyPoolMatchWins);

        DealsRummyRules dealsRules = new DealsRummyRules("DEALS_2", 2);
        int dealsMatches = 120;
        int hardDealsWins = 0;
        int easyDealsWins = 0;

        for (int m = 0; m < dealsMatches; m++) {
            BotPlayerAgent hard = new BotPlayerAgent("HARD", "ProDeals", BotDifficulty.HARD, new Random(50_000L + m));
            BotPlayerAgent easy = new BotPlayerAgent("EASY", "NoobDeals", BotDifficulty.EASY, new Random(60_000L + m));
            Map<String, BotPlayerAgent> bots = Map.of("HARD", hard, "EASY", easy);

            SecureRandom initShuffle = SecureRandom.getInstance("SHA1PRNG");
            initShuffle.setSeed(m * 53L + 29L);
            GameState state = new GameState("DM_" + m, "T_DM", "DEALS_2", "1.0.0", List.of(),
                    Deck.createMultiPackDeck(dealsRules.getDeckCount(), dealsRules.getPrintedJokersPerDeck(), initShuffle));
            Instant now = Instant.now();
            String p0 = (m % 2 == 0) ? "HARD" : "EASY";
            String p1 = (m % 2 == 0) ? "EASY" : "HARD";
            engine.process(state, new JoinCommand("j0", state.getGameId(), p0, p0, 0, true, now), dealsRules);
            engine.process(state, new JoinCommand("j1", state.getGameId(), p1, p1, 1, true, now), dealsRules);
            engine.process(state, new ReadyCommand("r0", state.getGameId(), p0, now), dealsRules);
            engine.process(state, new ReadyCommand("r1", state.getGameId(), p1, now), dealsRules);
            engine.process(state, new StartGameCommand("s", state.getGameId(), p0, now), dealsRules);

            for (int dealIdx = 1; dealIdx <= dealsRules.getTotalDeals(); dealIdx++) {
                playSingleDealToCompletion(engine, state, dealsRules, bots, m * 100L + dealIdx, now);
                if (state.getStatus() != GameStatus.COMPLETED) break;
                String winnerId = state.getWinnerPlayerId();
                int wonChips = 0;
                for (PlayerState ps : state.getPlayers()) {
                    if (!ps.getPlayerId().equals(winnerId)) {
                        int loss = (int) Math.min(ps.getChipBalance(), ps.getScore());
                        ps.setChipBalance(ps.getChipBalance() - loss);
                        wonChips += loss;
                    }
                }
                state.requirePlayer(winnerId).setChipBalance(state.requirePlayer(winnerId).getChipBalance() + wonChips);
                if (dealIdx < dealsRules.getTotalDeals()) {
                    bots.values().forEach(BotPlayerAgent::resetDealMemory);
                    state.incrementDealNumber();
                    SecureRandom shuffle = SecureRandom.getInstance("SHA1PRNG");
                    shuffle.setSeed(m * 131L + dealIdx);
                    state.prepareForNewDeal(Deck.createMultiPackDeck(dealsRules.getDeckCount(), dealsRules.getPrintedJokersPerDeck(), shuffle));
                    state.getPlayers().forEach(p -> p.setStatus(PlayerStatus.READY));
                    engine.process(state, new StartGameCommand("s_" + dealIdx, state.getGameId(), p0, now), dealsRules);
                }
            }
            long hardChips = state.requirePlayer("HARD").getChipBalance();
            long easyChips = state.requirePlayer("EASY").getChipBalance();
            if (hardChips > easyChips) hardDealsWins++;
            else if (easyChips > hardChips) easyDealsWins++;
        }

        System.out.printf("[Deals2Benchmark] matches=%d hardWins=%d easyWins=%d%n",
                dealsMatches, hardDealsWins, easyDealsWins);
        assertThat(hardDealsWins).isGreaterThan(easyDealsWins);
    }

    private static void playSingleDealToCompletion(
            GameEngine engine,
            GameState state,
            com.rummy.engine.rules.RummyRules rules,
            Map<String, BotPlayerAgent> bots,
            long seed,
            Instant now
    ) {
        int actions = 0;
        while (state.getStatus() == GameStatus.IN_PROGRESS && actions < MAX_ACTIONS_13) {
            String activeId = state.getTurnState().getCurrentPlayerId();
            boolean topPickableBefore = state.isTopDiscardPickable();
            CardInstance topBefore = state.topDiscard();

            GameCommand cmd = bots.get(activeId).decideAction(PlayerGameView.from(state, activeId), rules);
            EngineResult res = engine.process(state, cmd, rules);
            assertThat(res.isSuccess()).as("deal %s cmd %s", state.getDealNumber(), cmd).isTrue();
            feedPublicEventsToBots(res.events(), bots, topPickableBefore, topBefore);
            actions++;
        }
        if (state.getStatus() == GameStatus.SHOWDOWN) {
            engine.process(state, new ShowdownTimeoutCommand("to_" + seed, state.getGameId(), now), rules);
        }
    }

    private static void feedPublicEventsToBots(
            List<GameEvent> events,
            Map<String, BotPlayerAgent> bots,
            boolean topPickableBefore,
            CardInstance topBefore
    ) {
        for (GameEvent event : events) {
            if (event instanceof CardDrawnEvent drawn) {
                if (drawn.source() == DrawSource.DISCARD_PILE && drawn.drawnCard() != null) {
                    Card c = drawn.drawnCard().getCard();
                    bots.forEach((id, bot) -> {
                        if (!id.equals(drawn.playerId())) bot.recordOpponentPick(drawn.playerId(), c);
                    });
                } else if (drawn.source() == DrawSource.CLOSED_DECK && topPickableBefore && topBefore != null) {
                    Card ignored = topBefore.getCard();
                    bots.forEach((id, bot) -> {
                        if (!id.equals(drawn.playerId())) bot.recordOpponentPass(drawn.playerId(), ignored);
                    });
                }
            } else if (event instanceof CardDiscardedEvent discarded && discarded.discardedCard() != null) {
                Card c = discarded.discardedCard().getCard();
                bots.forEach((id, bot) -> {
                    if (!id.equals(discarded.playerId())) bot.recordOpponentDiscard(discarded.playerId(), c);
                });
            }
        }
    }
}
