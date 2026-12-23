package com.rummy.gameservice.actor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rummy.engine.EngineResult;
import com.rummy.engine.GameEngine;
import com.rummy.engine.command.*;
import com.rummy.engine.model.*;
import com.rummy.engine.rules.DealsRummyRules;
import com.rummy.engine.rules.PointsRummyRules;
import com.rummy.engine.rules.Pool101Rules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TableActorTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private ScheduledExecutorService scheduler;
    private TableActor tableActor;

    @BeforeEach
    void setUp() {
        scheduler = Executors.newSingleThreadScheduledExecutor();
        Deck deck = Deck.createStandard13CardDeck();
        GameState initialState = new GameState("G_TEST", "T_TEST", "POINTS_13", "1.0.0", List.of(), deck);
        tableActor = new TableActor("T_TEST", initialState, new PointsRummyRules(), new GameEngine(() -> 0L, 0), objectMapper, scheduler);
    }

    @AfterEach
    void tearDown() {
        tableActor.destroy();
        scheduler.shutdownNow();
    }

    @Test
    @DisplayName("TableActor should sequentially process Join, Ready, Start, and broadcast to registered sessions")
    void testTableActorWorkflow() throws Exception {
        WebSocketSession sessionAlice = mock(WebSocketSession.class);
        when(sessionAlice.isOpen()).thenReturn(true);

        WebSocketSession sessionBob = mock(WebSocketSession.class);
        when(sessionBob.isOpen()).thenReturn(true);

        Instant now = Instant.now();

        // 1. Join Alice & Bob
        tableActor.processCommand(new JoinCommand("c1", "G_TEST", "ALICE", "Alice", 0, false, now), "req-1");
        tableActor.processCommand(new JoinCommand("c2", "G_TEST", "BOB", "Bob", 1, false, now), "req-2");

        tableActor.registerSession("ALICE", sessionAlice);
        tableActor.registerSession("BOB", sessionBob);

        // 2. Ready up
        tableActor.processCommand(new ReadyCommand("c3", "G_TEST", "ALICE", now), "req-3");
        tableActor.processCommand(new ReadyCommand("c4", "G_TEST", "BOB", now), "req-4");

        // 3. Start Game
        EngineResult startResult = tableActor.processCommand(new StartGameCommand("c5", "G_TEST", "ALICE", now), "req-5");

        assertThat(startResult.isSuccess()).isTrue();
        assertThat(tableActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);

        // Verify that messages were sent to Alice and Bob sessions
        ArgumentCaptor<TextMessage> msgCaptor = ArgumentCaptor.forClass(TextMessage.class);
        verify(sessionAlice, atLeastOnce()).sendMessage(msgCaptor.capture());
        verify(sessionBob, atLeastOnce()).sendMessage(any(TextMessage.class));

        List<TextMessage> sentToAlice = msgCaptor.getAllValues();
        assertThat(sentToAlice).isNotEmpty();

        // At least one message should be GAME_VIEW and another GAME_EVENT
        boolean hasGameView = sentToAlice.stream().anyMatch(m -> m.getPayload().contains("GAME_VIEW"));
        boolean hasGameEvent = sentToAlice.stream().anyMatch(m -> m.getPayload().contains("GAME_EVENT"));

        assertThat(hasGameView).isTrue();
        assertThat(hasGameEvent).isTrue();
    }

    @Test
    @DisplayName("Points: a player who leaves mid-hand is settled at the drop penalty, not 0")
    void leaverIsSettledAtDropPenalty() {
        Instant now = Instant.now();
        for (int i = 1; i <= 3; i++) {
            tableActor.processCommand(new JoinCommand("j" + i, "G_TEST", "P" + i, "Player " + i, i - 1, false, now), "join-" + i);
            tableActor.processCommand(new ReadyCommand("r" + i, "G_TEST", "P" + i, now), "ready-" + i);
        }
        tableActor.processCommand(new StartGameCommand("s", "G_TEST", "P1", now), "start");
        String current = tableActor.getState().getTurnState().getCurrentPlayerId();
        List<String> waiting = tableActor.getState().getPlayers().stream()
                .map(PlayerState::getPlayerId).filter(id -> !id.equals(current)).toList();
        String leaver = waiting.get(0);

        tableActor.handleVoluntaryLeave(leaver, "leave");
        assertThat(tableActor.getState().requirePlayer(leaver).getStatus()).isEqualTo(PlayerStatus.DROPPED);

        EngineResult end = tableActor.processCommand(new DropCommand("d", "G_TEST", waiting.get(1), now, true), "drop");
        com.rummy.engine.event.GameFinishedEvent finished = end.events().stream()
                .filter(com.rummy.engine.event.GameFinishedEvent.class::isInstance)
                .map(com.rummy.engine.event.GameFinishedEvent.class::cast)
                .findFirst().orElseThrow();

        assertThat(finished.finalScores()).containsEntry(leaver, 20);
        assertThat(tableActor.getState().requirePlayer(leaver).getStatus()).isEqualTo(PlayerStatus.ELIMINATED);
    }

    @Test
    @DisplayName("Pool Rummy: Deal finish under threshold records deal history and does not eliminate player")
    void testPoolRummyMultiDealAndElimination() {
        Deck deck = Deck.createMultiPackDeck(2, 1, new java.security.SecureRandom());
        GameState poolState = new GameState("G_POOL", "T_POOL", "POOL_101", "1.0.0", List.of(), deck);
        TableActor poolActor = new TableActor("T_POOL", poolState, new com.rummy.engine.rules.Pool101Rules(), new GameEngine(() -> 0L, 0), objectMapper, scheduler);

        Instant now = Instant.now();
        poolActor.processCommand(new JoinCommand("c1", "G_POOL", "P1", "Player 1", 0, false, now), "req-1");
        poolActor.processCommand(new JoinCommand("c2", "G_POOL", "P2", "Player 2", 1, false, now), "req-2");
        poolActor.processCommand(new JoinCommand("c2b", "G_POOL", "P3", "Player 3", 2, false, now), "req-2b");
        poolActor.processCommand(new ReadyCommand("c3", "G_POOL", "P1", now), "req-3");
        poolActor.processCommand(new ReadyCommand("c4", "G_POOL", "P2", now), "req-4");
        poolActor.processCommand(new ReadyCommand("c4b", "G_POOL", "P3", now), "req-4b");
        poolActor.processCommand(new StartGameCommand("c5", "G_POOL", "P1", now), "req-5");

        assertThat(poolActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);

        // 3-player Pool: Player 2 and Player 3 drop in Deal 1 (first drop = 20 pts each)
        TurnTestSupport.dropOnTurn(poolActor, "c6", "P2");
        TurnTestSupport.dropOnTurn(poolActor, "c7", "P3");

        // Deal 1 is COMPLETED because P2 & P3 dropped, both have score 20 < 101, so none is ELIMINATED
        assertThat(poolActor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(poolActor.getState().getPlayer("P2").orElseThrow().getCumulativeScore()).isEqualTo(20);
        assertThat(poolActor.getState().getPlayer("P2").orElseThrow().getStatus()).isEqualTo(PlayerStatus.DROPPED);
        assertThat(poolActor.getDealHistory()).hasSize(1);
        assertThat(poolActor.getDealHistory().get(0).dealNumber()).isEqualTo(1);
        assertThat(poolActor.getDealHistory().get(0).winnerPlayerId()).isEqualTo("P1");

        // Test Re-join: If player P2 is eliminated with 105 points while max active score is P3 with 20 points
        PlayerState p2 = poolActor.getState().getPlayer("P2").orElseThrow();
        p2.setCumulativeScore(105);
        p2.markEliminated();

        // Attempt rejoin for P2: max active is P3 with 20 points (<= 79)
        boolean rejoinded = poolActor.handleRejoin("P2", "req-rejoin");
        assertThat(rejoinded).isTrue();
        assertThat(p2.getStatus()).isEqualTo(PlayerStatus.READY);
        assertThat(p2.getCumulativeScore()).isEqualTo(21); // 20 + 1 = 21

        poolActor.destroy();
    }

    @Test
    @DisplayName("Pool Rummy: Rejoin is rejected when tournament has already concluded")
    void testPoolRummyRejoinRejectedWhenMatchFinished() {
        Deck deck = Deck.createStandard13CardDeck();
        GameState poolState = new GameState("G_POOL_END", "T_POOL_END", "POOL_101", "1.0.0", List.of(), deck);
        TableActor poolActor = new TableActor("T_POOL_END", poolState, new com.rummy.engine.rules.Pool101Rules(), new GameEngine(() -> 0L, 0), objectMapper, scheduler);

        Instant now = Instant.now();
        poolActor.processCommand(new JoinCommand("c1", "G_POOL_END", "P1", "Player 1", 0, false, now), "req-1");
        poolActor.processCommand(new JoinCommand("c2", "G_POOL_END", "P2", "Player 2", 1, false, now), "req-2");
        poolActor.processCommand(new ReadyCommand("c3", "G_POOL_END", "P1", now), "req-3");
        poolActor.processCommand(new ReadyCommand("c4", "G_POOL_END", "P2", now), "req-4");
        poolActor.processCommand(new StartGameCommand("c5", "G_POOL_END", "P1", now), "req-5");

        // 2-player Pool disallows manual drop; losing deal with 40 pts -> P2 eliminated (105+40=145 >= 101) -> P1 wins
        PlayerState p2 = poolActor.getState().getPlayer("P2").orElseThrow();
        p2.setCumulativeScore(105);
        assertThat(TurnTestSupport.dropOnTurn(poolActor, "c6-manual", "P2").isSuccess()).isFalse();
        TurnTestSupport.loseDealWithFortyPoints(poolActor, "P2");

        // Since P2 has 105 + 40 = 145 >= 101, P2 is eliminated. Sole survivor P1 is crowned winner!
        assertThat(poolActor.getTournamentWinnerId()).isEqualTo("P1");

        // Attempting to rejoin after tournament completed must fail
        boolean rejoinAttempt = poolActor.handleRejoin("P2", "req-late-rejoin");
        assertThat(rejoinAttempt).isFalse();

        poolActor.destroy();
    }

    @Test
    @DisplayName("Deals Rummy: 3-player allows manual drop & chip transfer across deals; 2-player Tie-Breaker uses auto-drop")
    void testDealsRummyMultiDealChipsAndProgression() {
        Deck deck = Deck.createMultiPackDeck(2, 1, new java.security.SecureRandom());
        GameState dealsState = new GameState("G_DEALS", "T_DEALS", "DEALS_2", "1.0.0", List.of(), deck);
        TableActor dealsActor = new TableActor("T_DEALS", dealsState, new DealsRummyRules(2), new GameEngine(() -> 0L, 0), objectMapper, scheduler);

        Instant now = Instant.now();
        dealsActor.processCommand(new JoinCommand("c1", "G_DEALS", "P1", "Player 1", 0, false, now), "req-1");
        dealsActor.processCommand(new JoinCommand("c2", "G_DEALS", "P2", "Player 2", 1, false, now), "req-2");
        dealsActor.processCommand(new JoinCommand("c3", "G_DEALS", "P3", "Player 3", 2, false, now), "req-3");
        dealsActor.processCommand(new ReadyCommand("c4", "G_DEALS", "P1", now), "req-4");
        dealsActor.processCommand(new ReadyCommand("c5", "G_DEALS", "P2", now), "req-5");
        dealsActor.processCommand(new ReadyCommand("c6", "G_DEALS", "P3", now), "req-6");

        // Start Deal 1 (3 contenders -> manual drop IS allowed, matching 3-to-6 player Junglee Rummy)
        dealsActor.processCommand(new StartGameCommand("c7", "G_DEALS", "P1", now), "req-7");
        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(dealsActor.getState().getDealNumber()).isEqualTo(1);

        // Initial chips: 2 deals * 80 = 160 chips per player
        PlayerState p1 = dealsActor.getState().getPlayer("P1").orElseThrow();
        PlayerState p2 = dealsActor.getState().getPlayer("P2").orElseThrow();
        PlayerState p3 = dealsActor.getState().getPlayer("P3").orElseThrow();
        assertThat(p1.getChipBalance()).isEqualTo(160);
        assertThat(p2.getChipBalance()).isEqualTo(160);
        assertThat(p3.getChipBalance()).isEqualTo(160);

        // P2 and P3 drop in Deal 1 (first drop = 20 pts each -> P1 gains 40 -> 200)
        assertThat(TurnTestSupport.dropOnTurn(dealsActor, "d1-p2", "P2").isSuccess()).isTrue();
        assertThat(TurnTestSupport.dropOnTurn(dealsActor, "d1-p3", "P3").isSuccess()).isTrue();

        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(p2.getChipBalance()).isEqualTo(140);
        assertThat(p3.getChipBalance()).isEqualTo(140);
        assertThat(p1.getChipBalance()).isEqualTo(200);
        assertThat(dealsActor.getDealHistory()).hasSize(1);
        assertThat(dealsActor.getDealHistory().get(0).dealNumber()).isEqualTo(1);
        assertThat(dealsActor.getDealHistory().get(0).winnerPlayerId()).isEqualTo("P1");
        assertThat(dealsActor.getTournamentWinnerId()).isNull();

        // Start Deal 2
        dealsActor.startNextDeal();
        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(dealsActor.getState().getDealNumber()).isEqualTo(2);

        // Chip balances are preserved across deals
        assertThat(p1.getChipBalance()).isEqualTo(200);
        assertThat(p2.getChipBalance()).isEqualTo(140);
        assertThat(p3.getChipBalance()).isEqualTo(140);

        // P1 drops (20), P3 drops (20) -> P2 wins 40 -> P1=180, P2=180 (tied at top!), P3=120
        assertThat(TurnTestSupport.dropOnTurn(dealsActor, "d2-p1", "P1").isSuccess()).isTrue();
        assertThat(TurnTestSupport.dropOnTurn(dealsActor, "d2-p3", "P3").isSuccess()).isTrue();

        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(p1.getChipBalance()).isEqualTo(180);
        assertThat(p2.getChipBalance()).isEqualTo(180);
        assertThat(p3.getChipBalance()).isEqualTo(120);
        assertThat(dealsActor.getDealHistory()).hasSize(2);

        // Sudden-Death Tie-Breaker Deal 3 between P1 and P2 only (P3 eliminated)
        assertThat(dealsActor.getEffectiveTotalDeals()).isEqualTo(3);
        assertThat(dealsActor.getTournamentWinnerId()).isNull();

        dealsActor.startNextDeal();
        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(dealsActor.getState().getDealNumber()).isEqualTo(3);

        // 2-player Tie-Breaker disallows manual drop; settling Deal 3 with 40 pts
        assertThat(TurnTestSupport.dropOnTurn(dealsActor, "d3-manual-blocked", "P2").isSuccess()).isFalse();
        TurnTestSupport.loseDealWithFortyPoints(dealsActor, "P2");
        assertThat(dealsActor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(p1.getChipBalance()).isEqualTo(220);
        assertThat(p2.getChipBalance()).isEqualTo(140);
        assertThat(dealsActor.getTournamentWinnerId()).isEqualTo("P1");

        dealsActor.destroy();
    }

    @Test
    @DisplayName("Deals Rummy: 2-player blocks manual drop and clamps auto-drop chip underflow at zero")
    void testDealsTieBreakerAndUnderflowProtection() {
        Deck deck = Deck.createStandard13CardDeck();
        GameState dealsState = new GameState("G_TIE", "T_TIE", "DEALS_2", "1.0.0", List.of(), deck);
        TableActor actor = new TableActor("T_TIE", dealsState, new DealsRummyRules(2), new GameEngine(() -> 0L, 0), objectMapper, scheduler);

        Instant now = Instant.now();
        actor.processCommand(new JoinCommand("c1", "G_TIE", "P1", "Player 1", 0, false, now), "r1");
        actor.processCommand(new JoinCommand("c2", "G_TIE", "P2", "Player 2", 1, false, now), "r2");
        actor.processCommand(new ReadyCommand("c3", "G_TIE", "P1", now), "r3");
        actor.processCommand(new ReadyCommand("c4", "G_TIE", "P2", now), "r4");
        actor.processCommand(new StartGameCommand("c5", "G_TIE", "P1", now), "r5");

        PlayerState p1 = actor.getState().getPlayer("P1").orElseThrow();
        PlayerState p2 = actor.getState().getPlayer("P2").orElseThrow();

        // 2-player Deals Rummy disallows manual drop
        assertThat(com.rummy.engine.model.PlayerGameView.from(actor.getState(), "P2").manualDropAllowed()).isFalse();
        assertThat(TurnTestSupport.dropOnTurn(actor, "manual-blocked", "P2").isSuccess()).isFalse();

        // Artificial test setup: P2 has only 10 chips left, P1 has 160 chips
        p2.setChipBalance(10);
        // P2 loses 40 pts -> because P2 only has 10 chips, chips lost must clamp at 10!
        TurnTestSupport.loseDealWithFortyPoints(actor, "P2");

        assertThat(p2.getChipBalance()).isEqualTo(0); // Clamped, not -30
        assertThat(p1.getChipBalance()).isEqualTo(170); // Gained 10 chips (conserved)
        assertThat(p2.getCumulativeScore()).isEqualTo(40);

        actor.destroy();
    }

    @Test
    @DisplayName("Points: when last human drops and leaves, bots wind down immediately and refund unlost stake")
    void abandonedBotsWindDownSettlesHumanRefundImmediately() {
        com.rummy.gameservice.wallet.WalletService wallet = new com.rummy.gameservice.wallet.WalletService();
        wallet.credit("H1", java.math.BigDecimal.valueOf(1000), "DEPOSIT", "DEP_H1", null, "seed", null);
        wallet.debit("H1", java.math.BigDecimal.valueOf(80), "GAME_ENTRY_STAKE", "STAKE_H1", "G_WD", "entry", null);

        Deck deck = Deck.createStandard13CardDeck();
        GameState ptsState = new GameState("G_WD", "T_WD", "POINTS_13", "1.0.0", List.of(), deck);
        TableActor actor = new TableActor("T_WD", ptsState, new PointsRummyRules(), new GameEngine(() -> 0L, 0),
                objectMapper, scheduler, null, null, null, wallet);
        actor.setSettlements(com.rummy.gameservice.wallet.SettlementService.inline(wallet));
        actor.setStakeTier(80);

        Instant now = Instant.now();
        actor.processCommand(new JoinCommand("j1", "G_WD", "H1", "Human", 0, false, now), "j1");
        actor.registerBot("BOT_1", "Bot 1", com.rummy.engine.bot.BotDifficulty.MEDIUM);
        actor.registerBot("BOT_2", "Bot 2", com.rummy.engine.bot.BotDifficulty.MEDIUM);
        actor.processCommand(new JoinCommand("j2", "G_WD", "BOT_1", "Bot 1", 1, true, now), "j2");
        actor.processCommand(new JoinCommand("j3", "G_WD", "BOT_2", "Bot 2", 2, true, now), "j3");
        actor.processCommand(new ReadyCommand("r1", "G_WD", "H1", now), "r1");
        actor.processCommand(new ReadyCommand("r2", "G_WD", "BOT_1", now), "r2");
        actor.processCommand(new ReadyCommand("r3", "G_WD", "BOT_2", now), "r3");
        actor.processCommand(new StartGameCommand("s", "G_WD", "H1", now), "s");

        // Human first-drops (20 pts = ₹20 loss -> ₹60 refund due) then leaves immediately
        TurnTestSupport.dropOnTurn(actor, "d1", "H1");
        actor.handleVoluntaryLeave("H1", "leave-wd");

        assertThat(actor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(wallet.getOrCreateWallet("H1").getBalance()).isEqualByComparingTo(java.math.BigDecimal.valueOf(980));

        actor.destroy();
    }

    @Test
    @DisplayName("Points: dropped human clicking Start fast-finishes bots-only table to COMPLETED score window")
    void startAfterDropFastFinishesBotsOnlyHand() {
        com.rummy.gameservice.wallet.WalletService wallet = new com.rummy.gameservice.wallet.WalletService();
        wallet.credit("H1", java.math.BigDecimal.valueOf(1000), "DEPOSIT", "DEP_H1_FAST", null, "seed", null);
        wallet.debit("H1", java.math.BigDecimal.valueOf(80), "GAME_ENTRY_STAKE", "STAKE_H1_FAST", "G_FAST", "entry", null);

        Deck deck = Deck.createStandard13CardDeck();
        GameState ptsState = new GameState("G_FAST", "T_FAST", "POINTS_13", "1.0.0", List.of(), deck);
        TableActor actor = new TableActor("T_FAST", ptsState, new PointsRummyRules(), new GameEngine(() -> 0L, 0),
                objectMapper, scheduler, null, null, null, wallet);
        actor.setSettlements(com.rummy.gameservice.wallet.SettlementService.inline(wallet));
        actor.setStakeTier(80);

        Instant now = Instant.now();
        actor.processCommand(new JoinCommand("j1", "G_FAST", "H1", "Human", 0, false, now), "j1");
        actor.registerBot("BOT_1", "Bot 1", com.rummy.engine.bot.BotDifficulty.MEDIUM);
        actor.registerBot("BOT_2", "Bot 2", com.rummy.engine.bot.BotDifficulty.MEDIUM);
        actor.processCommand(new JoinCommand("j2", "G_FAST", "BOT_1", "Bot 1", 1, true, now), "j2");
        actor.processCommand(new JoinCommand("j3", "G_FAST", "BOT_2", "Bot 2", 2, true, now), "j3");
        actor.processCommand(new ReadyCommand("r1", "G_FAST", "H1", now), "r1");
        actor.processCommand(new ReadyCommand("r2", "G_FAST", "BOT_1", now), "r2");
        actor.processCommand(new ReadyCommand("r3", "G_FAST", "BOT_2", now), "r3");
        actor.processCommand(new StartGameCommand("s", "G_FAST", "H1", now), "s");

        TurnTestSupport.dropOnTurn(actor, "d1", "H1");
        actor.handleStartAfterDrop("H1", "start-drop-1");

        assertThat(actor.getState().getStatus()).isEqualTo(GameStatus.COMPLETED);
        assertThat(actor.getState().getPlayer("H1").orElseThrow().getStatus()).isEqualTo(PlayerStatus.DROPPED);
        assertThat(wallet.getOrCreateWallet("H1").getBalance()).isEqualByComparingTo(java.math.BigDecimal.valueOf(980));

        actor.destroy();
    }

    @Test
    @DisplayName("6P Points (1 Human + 5 Bots): after human drops, bots-only wind-down arms fast 1-2 turn drops")
    void botsOnlyWindDownArmsFastDropThresholdInSixPlayerMatch() {
        Deck deck = Deck.createStandard13CardDeck();
        GameState ptsState = new GameState("G_WD6", "T_WD6", "POINTS_13", "1.0.0", List.of(), deck);
        TableActor actor = new TableActor("T_WD6", ptsState, new PointsRummyRules(), new GameEngine(() -> 0L, 0),
                objectMapper, scheduler);

        Instant now = Instant.now();
        actor.processCommand(new JoinCommand("j0", "G_WD6", "H1", "Human", 0, false, now), "j0");
        for (int i = 1; i <= 5; i++) {
            String bid = "BOT_" + i;
            actor.registerBot(bid, "Bot " + i, com.rummy.engine.bot.BotDifficulty.HARD);
            actor.processCommand(new JoinCommand("j" + i, "G_WD6", bid, "Bot " + i, i, true, now), "j" + i);
            actor.processCommand(new ReadyCommand("r" + i, "G_WD6", bid, now), "r" + i);
        }
        actor.processCommand(new ReadyCommand("r0", "G_WD6", "H1", now), "r0");
        actor.processCommand(new StartGameCommand("s", "G_WD6", "H1", now), "s");

        TurnTestSupport.dropOnTurn(actor, "d1", "H1");
        TableSnapshot snap = actor.captureSnapshot().orElseThrow();
        assertThat(snap.windDown()).isNotNull();
        assertThat(snap.windDown().active()).isTrue();
        assertThat(snap.windDown().turnsUntilNextDrop()).isBetween(1, 4);

        actor.destroy();
    }

    @Test
    @DisplayName("Points: dropped human clicking Start does not terminate when another human is still active")
    void startAfterDropWaitsWhenActiveHumanRemains() {
        Deck deck = Deck.createStandard13CardDeck();
        GameState ptsState = new GameState("G_MH", "T_MH", "POINTS_13", "1.0.0", List.of(), deck);
        TableActor actor = new TableActor("T_MH", ptsState, new PointsRummyRules(), new GameEngine(() -> 0L, 0), objectMapper, scheduler);

        Instant now = Instant.now();
        actor.processCommand(new JoinCommand("j1", "G_MH", "H1", "Human 1", 0, false, now), "j1");
        actor.processCommand(new JoinCommand("j2", "G_MH", "H2", "Human 2", 1, false, now), "j2");
        actor.registerBot("BOT_1", "Bot 1", com.rummy.engine.bot.BotDifficulty.EASY);
        actor.processCommand(new JoinCommand("j3", "G_MH", "BOT_1", "Bot 1", 2, true, now), "j3");
        actor.processCommand(new ReadyCommand("r1", "G_MH", "H1", now), "r1");
        actor.processCommand(new ReadyCommand("r2", "G_MH", "H2", now), "r2");
        actor.processCommand(new ReadyCommand("r3", "G_MH", "BOT_1", now), "r3");
        actor.processCommand(new StartGameCommand("s", "G_MH", "H1", now), "s");

        TurnTestSupport.dropOnTurn(actor, "d1", "H1");
        actor.handleStartAfterDrop("H1", "start-drop-2");

        assertThat(actor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(actor.getState().getPlayer("H2").orElseThrow().getStatus()).isEqualTo(PlayerStatus.ACTIVE);

        actor.destroy();
    }

    @Test
    @DisplayName("WAITING_FOR_PLAYERS includes remaining lobby countdown in PlayerGameView until deal starts")
    void waitingLobbyIncludesRemainingWaitSeconds() throws Exception {
        WebSocketSession sessionH1 = mock(WebSocketSession.class);
        when(sessionH1.isOpen()).thenReturn(true);

        Instant now = Instant.now();
        tableActor.setExpectedPlayers(2);
        tableActor.armDealHold(now.plusSeconds(15));
        tableActor.processCommand(new JoinCommand("j1", "G_TEST", "ALICE", "Alice", 0, false, now), "req-wait-1");
        tableActor.registerSession("ALICE", sessionH1);
        tableActor.seatOneWaitingBot(0);

        ArgumentCaptor<TextMessage> frames = ArgumentCaptor.forClass(TextMessage.class);
        verify(sessionH1, timeout(2000).atLeast(2)).sendMessage(frames.capture());

        String firstWaitingView = frames.getAllValues().stream()
                .map(TextMessage::getPayload)
                .filter(p -> p.contains("\"GAME_VIEW\"") && p.contains("\"WAITING_FOR_PLAYERS\""))
                .reduce((a, b) -> b)
                .orElseThrow();
        var waitNode = objectMapper.readTree(firstWaitingView).get("payload").get("waitSecondsRemaining");
        assertThat(waitNode).isNotNull();
        assertThat(waitNode.isNull()).isFalse();
        assertThat(waitNode.asInt()).isBetween(13, 15);

        int beforeDealCount = frames.getAllValues().size();
        tableActor.closeSeatingAndDeal();
        assertThat(tableActor.getState().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);

        List<TextMessage> afterDealFrames = List.of();
        String liveView = null;
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            ArgumentCaptor<TextMessage> postFrames = ArgumentCaptor.forClass(TextMessage.class);
            verify(sessionH1, atLeast(0)).sendMessage(postFrames.capture());
            List<TextMessage> captured = postFrames.getAllValues();
            if (captured.size() > beforeDealCount) {
                afterDealFrames = captured.subList(beforeDealCount, captured.size());
                liveView = afterDealFrames.stream()
                        .map(TextMessage::getPayload)
                        .filter(p -> p.contains("\"GAME_VIEW\"") && p.contains("\"IN_PROGRESS\""))
                        .reduce((a, b) -> b)
                        .orElse(null);
                if (liveView != null) {
                    break;
                }
            }
            Thread.sleep(20);
        }
        assertThat(liveView).isNotNull();

        for (TextMessage msg : afterDealFrames) {
            String p = msg.getPayload();
            if (p.contains("\"GAME_VIEW\"") && p.contains("\"WAITING_FOR_PLAYERS\"")) {
                var readyWait = objectMapper.readTree(p).get("payload").get("waitSecondsRemaining");
                assertThat(readyWait.isNull()).isFalse();
                assertThat(readyWait.asInt()).isBetween(1, 15);
            }
        }

        assertThat(objectMapper.readTree(liveView).get("payload").get("waitSecondsRemaining").isNull()).isTrue();
    }

    @Test
    @DisplayName("TableActor passes full Pool threshold and Deals totalDeals context into bot views")
    void botViewsReceivePoolThresholdAndDealsTotalDeals() {
        Instant now = Instant.now();

        GameState poolState = new GameState("G_POOL_BOT", "T_POOL_BOT", "POOL_101", "1.0.0", List.of(), Deck.createStandard13CardDeck());
        TableActor poolActor = new TableActor("T_POOL_BOT", poolState, new Pool101Rules(),
                new GameEngine(() -> 0L, 0), objectMapper, scheduler);
        try {
            poolActor.registerBot("BOT_1", "Vikram", com.rummy.engine.bot.BotDifficulty.HARD);
            poolActor.processCommand(new JoinCommand("j1", "G_POOL_BOT", "BOT_1", "Vikram", 0, true, now), "r1");
            poolActor.processCommand(new JoinCommand("j2", "G_POOL_BOT", "H1", "Human", 1, false, now), "r2");
            poolActor.processCommand(new JoinCommand("j3", "G_POOL_BOT", "H2", "Human2", 2, false, now), "r3");
            poolActor.processCommand(new ReadyCommand("rd1", "G_POOL_BOT", "BOT_1", now), "r4");
            poolActor.processCommand(new ReadyCommand("rd2", "G_POOL_BOT", "H1", now), "r5");
            poolActor.processCommand(new ReadyCommand("rd3", "G_POOL_BOT", "H2", now), "r6");
            poolActor.processCommand(new StartGameCommand("st1", "G_POOL_BOT", "BOT_1", now), "r7");

            PlayerGameView poolBotView = poolActor.botViewFor("BOT_1");
            assertThat(poolBotView.eliminationThreshold()).isEqualTo(101);
            assertThat(poolBotView.manualDropAllowed()).isTrue();
        } finally {
            poolActor.destroy();
        }

        GameState dealsState = new GameState("G_DEALS_BOT", "T_DEALS_BOT", "DEALS_2", "1.0.0", List.of(), Deck.createStandard13CardDeck());
        TableActor dealsActor = new TableActor("T_DEALS_BOT", dealsState, new DealsRummyRules("DEALS_2", 2),
                new GameEngine(() -> 0L, 0), objectMapper, scheduler);
        try {
            dealsActor.registerBot("BOT_1", "Vikram", com.rummy.engine.bot.BotDifficulty.HARD);
            dealsActor.processCommand(new JoinCommand("j1", "G_DEALS_BOT", "BOT_1", "Vikram", 0, true, now), "r1");
            dealsActor.processCommand(new JoinCommand("j2", "G_DEALS_BOT", "H1", "Human", 1, false, now), "r2");
            dealsActor.processCommand(new JoinCommand("j3", "G_DEALS_BOT", "H2", "Human2", 2, false, now), "r3");
            dealsActor.processCommand(new ReadyCommand("rd1", "G_DEALS_BOT", "BOT_1", now), "r4");
            dealsActor.processCommand(new ReadyCommand("rd2", "G_DEALS_BOT", "H1", now), "r5");
            dealsActor.processCommand(new ReadyCommand("rd3", "G_DEALS_BOT", "H2", now), "r6");
            dealsActor.processCommand(new StartGameCommand("st1", "G_DEALS_BOT", "BOT_1", now), "r7");

            PlayerGameView dealsBotView = dealsActor.botViewFor("BOT_1");
            assertThat(dealsBotView.totalDeals()).isEqualTo(2);
            assertThat(dealsBotView.manualDropAllowed()).isTrue();
        } finally {
            dealsActor.destroy();
        }
    }

    @Test
    @DisplayName("Closed-deck CardDrawnEvent hides drawnCard from opponents over WebSocket while open-pile draws stay visible")
    void closedDeckDrawRedactedForOpponentsOverWebSocket() throws Exception {
        java.util.List<com.fasterxml.jackson.databind.JsonNode> aliceFrames = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.List<com.fasterxml.jackson.databind.JsonNode> bobFrames = new java.util.concurrent.CopyOnWriteArrayList<>();
        WebSocketSession aliceSession = recordingSession(aliceFrames);
        WebSocketSession bobSession = recordingSession(bobFrames);

        Instant now = Instant.now();
        tableActor.processCommand(new JoinCommand("j1", "G_TEST", "ALICE", "Alice", 0, false, now), "r1");
        tableActor.processCommand(new JoinCommand("j2", "G_TEST", "BOB", "Bob", 1, false, now), "r2");
        tableActor.registerSession("ALICE", aliceSession);
        tableActor.registerSession("BOB", bobSession);
        tableActor.processCommand(new ReadyCommand("rd1", "G_TEST", "ALICE", now), "r3");
        tableActor.processCommand(new ReadyCommand("rd2", "G_TEST", "BOB", now), "r4");
        tableActor.processCommand(new StartGameCommand("st1", "G_TEST", "ALICE", now), "r5");

        String firstPlayer = tableActor.getState().getTurnState().getCurrentPlayerId();
        String otherPlayer = "ALICE".equals(firstPlayer) ? "BOB" : "ALICE";
        java.util.List<com.fasterxml.jackson.databind.JsonNode> firstFrames = "ALICE".equals(firstPlayer) ? aliceFrames : bobFrames;
        java.util.List<com.fasterxml.jackson.databind.JsonNode> otherFrames = "ALICE".equals(firstPlayer) ? bobFrames : aliceFrames;

        // First player draws from CLOSED_DECK -> drawer sees drawnCard, opponent gets drawnCard = null
        tableActor.processCommand(new DrawCommand("dr1", "G_TEST", firstPlayer, DrawSource.CLOSED_DECK, now), "req-draw-closed");

        com.fasterxml.jackson.databind.JsonNode drawerClosedEvt = awaitGameEvent(firstFrames, "req-draw-closed");
        assertThat(drawerClosedEvt.path("payload").path("source").asText()).isEqualTo("CLOSED_DECK");
        assertThat(drawerClosedEvt.path("payload").path("drawnCard").isObject()).isTrue();

        com.fasterxml.jackson.databind.JsonNode opponentClosedEvt = awaitGameEvent(otherFrames, "req-draw-closed");
        assertThat(opponentClosedEvt.path("payload").path("source").asText()).isEqualTo("CLOSED_DECK");
        assertThat(opponentClosedEvt.path("payload").path("newHandSize").asInt()).isEqualTo(14);
        assertThat(opponentClosedEvt.path("payload").path("drawnCard").isNull()).isTrue();

        // First player discards a non-joker card, then second player draws it from DISCARD_PILE -> public open draw remains visible
        Card cut = tableActor.getState().getCutJoker() != null ? tableActor.getState().getCutJoker().getCard() : null;
        CardInstance toDiscard = tableActor.getState().requirePlayer(firstPlayer).getHandSnapshot().stream()
                .filter(c -> !c.isPrintedJoker() && (cut == null || !c.getCard().isWildJoker(cut)))
                .findFirst().orElseThrow();
        tableActor.processCommand(new DiscardCommand("dc1", "G_TEST", firstPlayer, toDiscard.getInstanceId(), now), "req-disc");
        tableActor.processCommand(new DrawCommand("dr2", "G_TEST", otherPlayer, DrawSource.DISCARD_PILE, now), "req-draw-open");

        com.fasterxml.jackson.databind.JsonNode openEvtForFirst = awaitGameEvent(firstFrames, "req-draw-open");
        assertThat(openEvtForFirst.path("payload").path("source").asText()).isEqualTo("DISCARD_PILE");
        assertThat(openEvtForFirst.path("payload").path("drawnCard").path("instanceId").asText()).isEqualTo(toDiscard.getInstanceId());
    }

    private WebSocketSession recordingSession(java.util.List<com.fasterxml.jackson.databind.JsonNode> frames) throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.isOpen()).thenReturn(true);
        java.util.Map<String, Object> attrs = new java.util.concurrent.ConcurrentHashMap<>();
        when(session.getAttributes()).thenReturn(attrs);
        org.mockito.Mockito.doAnswer(inv -> {
            TextMessage msg = inv.getArgument(0);
            frames.add(objectMapper.readTree(msg.getPayload()));
            return null;
        }).when(session).sendMessage(any(TextMessage.class));
        return session;
    }

    private static com.fasterxml.jackson.databind.JsonNode awaitGameEvent(
            java.util.List<com.fasterxml.jackson.databind.JsonNode> frames,
            String requestId
    ) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2500L;
        while (System.currentTimeMillis() < deadline) {
            for (com.fasterxml.jackson.databind.JsonNode n : frames) {
                if ("GAME_EVENT".equals(n.path("type").asText())
                        && requestId.equals(n.path("requestId").asText())) {
                    return n;
                }
            }
            Thread.sleep(10L);
        }
        throw new AssertionError("Timed out waiting for GAME_EVENT with requestId=" + requestId + "; captured=" + frames);
    }
}
