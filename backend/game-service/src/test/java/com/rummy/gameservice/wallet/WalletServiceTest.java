package com.rummy.gameservice.wallet;

import com.rummy.gameservice.persistence.document.WalletAccountDocument;
import com.rummy.gameservice.persistence.document.WalletTransactionDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WalletService & Double-Entry Ledger Tests")
class WalletServiceTest {

    private WalletService walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletService();
    }

    /** Gives a test player ₹1000 to play with. */
    private void fund(String playerId) {
        walletService.credit(playerId, BigDecimal.valueOf(1000), "TEST_FUNDING", "FUND_" + playerId, null, "Test funding", null);
    }

    @Test
    @DisplayName("A new wallet starts empty, in INR: no free money")
    void testInitialWalletCreation() {
        WalletAccountDocument wallet = walletService.getOrCreateWallet("USR_ALICE");
        assertThat(wallet.getPlayerId()).isEqualTo("USR_ALICE");
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(wallet.getCurrency()).isEqualTo("INR");
    }

    @Test
    @DisplayName("Credit and debit modify balance and produce immutable ledger transactions")
    void testCreditAndDebit() {
        String playerId = "USR_BOB";
        fund(playerId);

        WalletTransactionDocument creditTx = walletService.credit(
                playerId, BigDecimal.valueOf(500), "GAME_WIN", "TX_CREDIT_01", null, "Win", null
        );
        assertThat(creditTx.getBalanceBefore()).isEqualByComparingTo(BigDecimal.valueOf(1000));
        assertThat(creditTx.getBalanceAfter()).isEqualByComparingTo(BigDecimal.valueOf(1500));

        WalletTransactionDocument debitTx = walletService.debit(
                playerId, BigDecimal.valueOf(300), "GAME_ENTRY", "TX_DEBIT_01", "G100", "Game entry", null
        );
        assertThat(debitTx.getBalanceBefore()).isEqualByComparingTo(BigDecimal.valueOf(1500));
        assertThat(debitTx.getBalanceAfter()).isEqualByComparingTo(BigDecimal.valueOf(1200));

        List<WalletTransactionDocument> history = walletService.getTransactions(playerId);
        assertThat(history).hasSize(3);
    }

    @Test
    @DisplayName("Idempotency: Duplicate transaction keys return existing transaction without double credit/debit")
    void testIdempotencyProtection() {
        String playerId = "USR_CHARLIE";
        fund(playerId);

        walletService.credit(playerId, BigDecimal.valueOf(200), "GAME_WIN", "IDEMPOTENT_KEY_123", null, "Test", null);
        assertThat(walletService.getOrCreateWallet(playerId).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1200));

        WalletTransactionDocument duplicate = walletService.credit(
                playerId, BigDecimal.valueOf(200), "GAME_WIN", "IDEMPOTENT_KEY_123", null, "Test", null
        );
        assertThat(duplicate.getBalanceAfter()).isEqualByComparingTo(BigDecimal.valueOf(1200));
        assertThat(walletService.getOrCreateWallet(playerId).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1200));
    }

    @Test
    @DisplayName("Debit fails when balance is insufficient")
    void testInsufficientBalanceDebitFails() {
        String playerId = "USR_DAVE";
        assertThatThrownBy(() -> walletService.debit(playerId, BigDecimal.valueOf(5000), "GAME_ENTRY", "TX_FAIL", null, "Overdraw", null))
                .isInstanceOf(InsufficientBalanceException.class)
                .hasMessageContaining("Insufficient balance");
    }

    @Test
    @DisplayName("Points Rummy: Loser pays only for lost points (cap 80), unlost stake refunded, 15% platform rake to treasury")
    void testPointsRummySettlementWithRakeAndRefund() {
        String winner = "USR_PW_WIN";
        String loser = "USR_PW_LOSE";
        fund(winner);
        fund(loser);

        BigDecimal stakeTier = BigDecimal.valueOf(100);

        walletService.debit(winner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_1_" + winner, "MATCH_1", "Entry", null);
        walletService.debit(loser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_1_" + loser, "MATCH_1", "Entry", null);

        // Loser dropped at 40 points penalty (out of 80 max) -> loss is 50.00, refund is 50.00
        GameSettlementResult result = walletService.settleMatch(
                "MATCH_1", "TBL_1", "POINTS_13", stakeTier, winner,
                java.util.Map.of(winner, 0, loser, 40),
                List.of(winner, loser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(50.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(7.50)); // 15% of 50
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(42.50));   // 50 - 7.50

        // Loser had 900 + 50.00 refund = 950.00 (Net loss: -50.00)
        assertThat(walletService.getOrCreateWallet(loser).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(950.00));

        // Winner had 900 + 100 (stake return) + 42.50 (net prize) = 1042.50 (Net win: +42.50)
        assertThat(walletService.getOrCreateWallet(winner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1042.50));

        assertThat(walletService.getPlatformTreasuryBalance()).isEqualByComparingTo(BigDecimal.valueOf(7.50));
    }

    @Test
    @DisplayName("Pool Rummy: Fixed entry fee, total pot 200, 15% rake (30), winner takes 170")
    void testPoolRummySettlementWith15PercentRake() {
        String winner = "USR_POOL_W";
        String loser = "USR_POOL_L";
        fund(winner);
        fund(loser);

        BigDecimal stakeTier = BigDecimal.valueOf(100);

        walletService.debit(winner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_2_" + winner, "MATCH_2", "Entry", null);
        walletService.debit(loser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_2_" + loser, "MATCH_2", "Entry", null);

        GameSettlementResult result = walletService.settleMatch(
                "MATCH_2", "TBL_2", "POOL_101", stakeTier, winner,
                java.util.Map.of(winner, 0, loser, 80),
                List.of(winner, loser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(200.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(30.00)); // 15% of 200
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(170.00));

        // Winner had 900 + 170 = 1070
        assertThat(walletService.getOrCreateWallet(winner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1070.00));
    }

    @Test
    @DisplayName("Pool Rummy with Rejoin: Rejoin fees are added to gross pot, increasing prize and rake")
    void testPoolRummySettlementWithRejoinFee() {
        String winner = "USR_POOL_W2";
        String loser = "USR_POOL_L2";
        String rejoiner = "USR_POOL_RJ";
        fund(winner);
        fund(loser);
        fund(rejoiner);

        BigDecimal stakeTier = BigDecimal.valueOf(100);

        walletService.debit(winner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_3_" + winner, "MATCH_3", "Entry", null);
        walletService.debit(loser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_3_" + loser, "MATCH_3", "Entry", null);
        walletService.debit(rejoiner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_MATCH_3_" + rejoiner, "MATCH_3", "Entry", null);
        walletService.debit(rejoiner, stakeTier, "REJOIN_FEE", "REJOIN_MATCH_3_" + rejoiner, "MATCH_3", "Rejoin", null);

        // Gross pot = 100 + 100 + (100 + 100) = 400; rake 60; net prize 340
        GameSettlementResult result = walletService.settleMatch(
                "MATCH_3", "TBL_3", "POOL_101", stakeTier, winner,
                java.util.Map.of(winner, 0, loser, 80, rejoiner, 60),
                List.of(winner, loser, rejoiner),
                java.util.Map.of(rejoiner, 1)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(400.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(60.00));
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(340.00));

        assertThat(result.playerDetails().get(rejoiner).lossAmount()).isEqualByComparingTo(BigDecimal.valueOf(200.00));
        assertThat(result.playerDetails().get(rejoiner).netWalletDelta()).isEqualByComparingTo(BigDecimal.valueOf(-200.00));

        // Winner wallet: 1000 - 100 + 340 = 1240
        assertThat(walletService.getOrCreateWallet(winner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1240.00));
    }

    @Test
    @DisplayName("Pool split: each sharing player is paid their share; the eliminated player pays the entry")
    void testPoolSplitSettlement() {
        List<String> players = List.of("USR_SP_A", "USR_SP_B", "USR_SP_C", "USR_SP_D");
        BigDecimal stake = BigDecimal.valueOf(25);
        for (String p : players) {
            fund(p);
            walletService.debit(p, stake, "GAME_ENTRY_STAKE", "STAKE_SPLIT_" + p, "MATCH_SPLIT", "Entry", null);
        }
        java.util.LinkedHashMap<String, Integer> drops = new java.util.LinkedHashMap<>();
        drops.put("USR_SP_A", 5);
        drops.put("USR_SP_B", 4);
        drops.put("USR_SP_C", 4);

        // Gross 100, rake 15, prize 85: A gets one extra drop (25) + 20, B and C get 20 each
        GameSettlementResult result = walletService.settleMatch(
                "MATCH_SPLIT", "TBL_SPLIT", "POOL_101", stake, "USR_SP_A",
                java.util.Map.of("USR_SP_A", 0, "USR_SP_B", 20, "USR_SP_C", 20, "USR_SP_D", 120),
                players, java.util.Map.of(), drops);

        assertThat(result.netWinnerPrize()).isEqualByComparingTo("85.00");
        assertThat(result.splitPayouts()).containsOnlyKeys("USR_SP_A", "USR_SP_B", "USR_SP_C");
        assertThat(result.splitPayouts().get("USR_SP_A")).isEqualByComparingTo("45.00");
        assertThat(result.splitPayouts().get("USR_SP_B")).isEqualByComparingTo("20.00");
        assertThat(walletService.getOrCreateWallet("USR_SP_A").getBalance()).isEqualByComparingTo("1020.00");
        assertThat(walletService.getOrCreateWallet("USR_SP_B").getBalance()).isEqualByComparingTo("995.00");
        assertThat(walletService.getOrCreateWallet("USR_SP_D").getBalance()).isEqualByComparingTo("975.00");
        assertThat(result.playerDetails().get("USR_SP_D").isWinner()).isFalse();
        assertThat(walletService.getPlatformTreasuryBalance()).isEqualByComparingTo("15.00");
    }

    @Test
    @DisplayName("21-Card Rummy: 120-pt cap, First Drop 30 pts, 75% stake refund, 15% platform rake")
    void testTwentyOneCardRummySettlement() {
        String winner = "USR_21_WIN";
        String loser = "USR_21_LOSE";
        fund(winner);
        fund(loser);

        BigDecimal stakeTier = BigDecimal.valueOf(120);

        walletService.debit(winner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_21_" + winner, "M21", "Entry", null);
        walletService.debit(loser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_21_" + loser, "M21", "Entry", null);

        // Loser First Drop = 30 pts (out of 120) -> loss is 30.00, refund is 90.00
        GameSettlementResult result = walletService.settleMatch(
                "M21", "TBL_21", "RUMMY_21", stakeTier, winner,
                java.util.Map.of(winner, 0, loser, 30),
                List.of(winner, loser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(30.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(4.50)); // 15% of 30
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(25.50));

        assertThat(walletService.getOrCreateWallet(loser).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(970.00));
        assertThat(walletService.getOrCreateWallet(winner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1025.50));
    }

    @Test
    @DisplayName("Concurrent debits never overdraw the wallet")
    void testConcurrentDebitsDoNotOverdraw() throws Exception {
        String playerId = "USR_RACE";
        fund(playerId);

        int threads = 50;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(16);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger succeeded = new java.util.concurrent.atomic.AtomicInteger();
        List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String key = "RACE_" + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    walletService.debit(playerId, BigDecimal.valueOf(100), "GAME_ENTRY", key, null, "race", null);
                    succeeded.incrementAndGet();
                } catch (InsufficientBalanceException ignored) {
                }
                return null;
            }));
        }
        start.countDown();
        for (java.util.concurrent.Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(10);
        assertThat(walletService.getOrCreateWallet(playerId).getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("Deals Rummy: Fixed entry fee tournament, 15% platform rake, winner takes net pool")
    void testDealsRummySettlement() {
        String winner = "USR_DEALS_W";
        String loser = "USR_DEALS_L";
        fund(winner);
        fund(loser);

        BigDecimal stakeTier = BigDecimal.valueOf(50);

        walletService.debit(winner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_DEALS_" + winner, "MDEALS", "Entry", null);
        walletService.debit(loser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_DEALS_" + loser, "MDEALS", "Entry", null);

        GameSettlementResult result = walletService.settleMatch(
                "MDEALS", "TBL_DEALS", "DEALS_RUMMY", stakeTier, winner,
                java.util.Map.of(winner, 0, loser, 80),
                List.of(winner, loser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(100.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(15.00)); // 15% of 100
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(85.00));

        // Winner had 950 + 85 = 1035
        assertThat(walletService.getOrCreateWallet(winner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1035.00));
    }

    @Test
    @DisplayName("Points Rummy with Bot Winner: Treasury gets Rake (15%) + Net Bot Win (85%) = exact human loss (no ghost stake)")
    void testBotWinnerPointsRummySettlement() {
        String botWinner = "BOT_ALICE";
        String humanLoser = "USR_HUMAN_L";
        fund(humanLoser);

        BigDecimal stakeTier = BigDecimal.valueOf(100);
        walletService.debit(humanLoser, stakeTier, "GAME_ENTRY_STAKE", "STAKE_BOT_M1_" + humanLoser, "MATCH_BOT_1", "Entry", null);

        // Human loser has penalty 40 pts -> loss 50.00, refund 50.00
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        GameSettlementResult result = walletService.settleMatch(
                "MATCH_BOT_1", "TBL_BOT_1", "POINTS_13", stakeTier, botWinner,
                java.util.Map.of(botWinner, 0, humanLoser, 40),
                List.of(botWinner, humanLoser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(50.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(7.50));
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(42.50));

        // Human loser receives 50.00 refund (1000 - 100 + 50 = 950)
        assertThat(walletService.getOrCreateWallet(humanLoser).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(950.00));

        // Platform Treasury received exactly 7.50 (rake) + 42.50 (bot house win) = 50.00 total
        BigDecimal finalTreasury = walletService.getPlatformTreasuryBalance();
        assertThat(finalTreasury.subtract(initialTreasury)).isEqualByComparingTo(BigDecimal.valueOf(50.00));
    }

    @Test
    @DisplayName("Points Rummy with Human Winner: Treasury pays exact net loss (42.50), NO phantom rake credited to treasury")
    void testHumanWinnerAgainstBotPointsRummySettlement() {
        String humanWinner = "USR_HUMAN_W";
        String botLoser = "BOT_BOB";
        fund(humanWinner);

        BigDecimal stakeTier = BigDecimal.valueOf(100);
        walletService.debit(humanWinner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_BOT_M2_" + humanWinner, "MATCH_BOT_2", "Entry", null);

        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        // Bot loser has penalty 40 pts -> loss 50.00
        GameSettlementResult result = walletService.settleMatch(
                "MATCH_BOT_2", "TBL_BOT_2", "POINTS_13", stakeTier, humanWinner,
                java.util.Map.of(humanWinner, 0, botLoser, 40),
                List.of(humanWinner, botLoser)
        );

        assertThat(result).isNotNull();
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(50.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(7.50));
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(42.50));

        // Human winner receives 100 (stake refund) + 42.50 (prize) = 142.50 (balance: 900 + 142.50 = 1042.50, net gain +42.50)
        assertThat(walletService.getOrCreateWallet(humanWinner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1042.50));

        // Platform Treasury debited exactly 42.50 (net house loss), NO phantom rake is credited -> net delta = -42.50
        BigDecimal finalTreasury = walletService.getPlatformTreasuryBalance();
        assertThat(finalTreasury.subtract(initialTreasury)).isEqualByComparingTo(BigDecimal.valueOf(-42.50));

        // Ledger verify: BOT_HOUSE_LOSS transaction exists, but NO phantom RAKE transaction in treasury
        assertThat(walletService.hasTransaction("BOT_LOSS_MATCH_BOT_2")).isTrue();
        assertThat(walletService.hasTransaction("RAKE_MATCH_BOT_2")).isFalse();
    }

    @Test
    @DisplayName("Pool Rummy with Human Winner: Treasury pays exact net prize shortfall (70.00), NO phantom rake credited to treasury")
    void testHumanWinnerAgainstBotPoolRummySettlement() {
        String humanWinner = "USR_HUMAN_POOL_W";
        String botLoser = "BOT_CHARLIE";
        fund(humanWinner);

        BigDecimal stakeTier = BigDecimal.valueOf(100);
        walletService.debit(humanWinner, stakeTier, "GAME_ENTRY_STAKE", "STAKE_POOL_M1_" + humanWinner, "MATCH_POOL_BOT_1", "Entry", null);

        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        GameSettlementResult result = walletService.settleMatch(
                "MATCH_POOL_BOT_1", "TBL_POOL_1", "POOL_101", stakeTier, humanWinner,
                java.util.Map.of(humanWinner, 0, botLoser, 80),
                List.of(humanWinner, botLoser)
        );

        assertThat(result).isNotNull();
        // 2 players * 100 = 200 gross pot
        assertThat(result.totalGrossPot()).isEqualByComparingTo(BigDecimal.valueOf(200.00));
        assertThat(result.platformRakeAmount()).isEqualByComparingTo(BigDecimal.valueOf(30.00));
        assertThat(result.netWinnerPrize()).isEqualByComparingTo(BigDecimal.valueOf(170.00));

        // Human winner receives 170.00 net prize (balance: 900 + 170 = 1070.00, net gain +70.00)
        assertThat(walletService.getOrCreateWallet(humanWinner).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1070.00));

        // Treasury debited 70.00 (net house loss), NO phantom rake credited -> net delta = -70.00
        BigDecimal finalTreasury = walletService.getPlatformTreasuryBalance();
        assertThat(finalTreasury.subtract(initialTreasury)).isEqualByComparingTo(BigDecimal.valueOf(-70.00));

        assertThat(walletService.hasTransaction("BOT_LOSS_MATCH_POOL_BOT_1")).isTrue();
        assertThat(walletService.hasTransaction("RAKE_MATCH_POOL_BOT_1")).isFalse();
    }

    @Test
    @DisplayName("6P Points Rummy (1 Real First Drop + 5 Bots, Bot Winner): Treasury gets exact Rs. 20 real cash (no phantom bot profit)")
    void testPoints6P1HumanFirstDrop5BotsNoPhantomProfit() {
        String human = "USR_H1";
        List<String> players = List.of(human, "BOT_1", "BOT_2", "BOT_3", "BOT_4", "BOT_5");
        fund(human);

        BigDecimal stakeTier = BigDecimal.valueOf(80);
        walletService.debit(human, stakeTier, "GAME_ENTRY_STAKE", "STAKE_6P1_" + human, "MATCH_6P_DROP", "Entry", null);
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        // Human takes first drop (20 pts = Rs. 20 loss, Rs. 60 refund). 4 losing bots lose virtual Rs. 200.
        GameSettlementResult result = walletService.settleMatch(
                "MATCH_6P_DROP", "TBL_6P", "POINTS_13", stakeTier, "BOT_1",
                java.util.Map.of(human, 20, "BOT_1", 0, "BOT_2", 40, "BOT_3", 50, "BOT_4", 50, "BOT_5", 60),
                players
        );

        assertThat(result).isNotNull();
        // Human refunded Rs. 60 -> final balance 1000 - 80 + 60 = 980
        assertThat(walletService.getOrCreateWallet(human).getBalance()).isEqualByComparingTo("980.00");
        // Treasury delta MUST be exactly Rs. 20.00 (Rs. 3.00 rake + Rs. 17.00 bot win), NOT Rs. 220.00!
        assertThat(walletService.getPlatformTreasuryBalance().subtract(initialTreasury)).isEqualByComparingTo("20.00");
        List<WalletTransactionDocument> txs = walletService.getTransactions(WalletService.PLATFORM_TREASURY);
        BigDecimal rake = txs.stream().filter(t -> "RAKE_MATCH_6P_DROP".equals(t.getIdempotencyKey()))
                .map(WalletTransactionDocument::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal botWin = txs.stream().filter(t -> "BOT_WIN_MATCH_6P_DROP".equals(t.getIdempotencyKey()))
                .map(WalletTransactionDocument::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(rake).isEqualByComparingTo("3.00");
        assertThat(botWin).isEqualByComparingTo("17.00");
    }

    @Test
    @DisplayName("6P Points Rummy (2 Humans + 4 Bots, Bot Winner): Treasury gets exact sum of real human losses only")
    void testPoints6P2Humans4BotsBotWinnerRealCashOnly() {
        String h1 = "USR_H2A";
        String h2 = "USR_H2B";
        List<String> players = List.of(h1, h2, "BOT_A", "BOT_B", "BOT_C", "BOT_D");
        fund(h1);
        fund(h2);

        BigDecimal stakeTier = BigDecimal.valueOf(80);
        walletService.debit(h1, stakeTier, "GAME_ENTRY_STAKE", "STAKE_6P2_" + h1, "MATCH_6P_2H", "Entry", null);
        walletService.debit(h2, stakeTier, "GAME_ENTRY_STAKE", "STAKE_6P2_" + h2, "MATCH_6P_2H", "Entry", null);
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        // Real losses: 20 + 50 = Rs. 70. Virtual bot losses: 40 + 50 + 60 = Rs. 150.
        walletService.settleMatch(
                "MATCH_6P_2H", "TBL_6P2", "POINTS_13", stakeTier, "BOT_A",
                java.util.Map.of(h1, 20, h2, 50, "BOT_A", 0, "BOT_B", 40, "BOT_C", 50, "BOT_D", 60),
                players
        );

        assertThat(walletService.getOrCreateWallet(h1).getBalance()).isEqualByComparingTo("980.00");
        assertThat(walletService.getOrCreateWallet(h2).getBalance()).isEqualByComparingTo("950.00");
        assertThat(walletService.getPlatformTreasuryBalance().subtract(initialTreasury)).isEqualByComparingTo("70.00");
    }

    @Test
    @DisplayName("6P Pool Rummy (1 Human + 5 Bots, Bot Winner): Treasury gets exact Rs. 100 entry fee only")
    void testPool6P1Human5BotsBotWinnerNoPhantomProfit() {
        String human = "USR_HP6";
        List<String> players = List.of(human, "BOT_P1", "BOT_P2", "BOT_P3", "BOT_P4", "BOT_P5");
        fund(human);

        BigDecimal stakeTier = BigDecimal.valueOf(100);
        walletService.debit(human, stakeTier, "GAME_ENTRY_STAKE", "STAKE_P6_" + human, "MATCH_POOL_6P", "Entry", null);
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        walletService.settleMatch(
                "MATCH_POOL_6P", "TBL_P6", "POOL_101", stakeTier, "BOT_P1",
                java.util.Map.of(human, 105, "BOT_P1", 0, "BOT_P2", 110, "BOT_P3", 120, "BOT_P4", 115, "BOT_P5", 102),
                players
        );

        assertThat(walletService.getPlatformTreasuryBalance().subtract(initialTreasury)).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("All-bot match credits zero phantom rake and zero bot house win to Treasury")
    void testAllBotsZeroTreasuryProfit() {
        List<String> players = List.of("BOT_Z1", "BOT_Z2", "BOT_Z3", "BOT_Z4", "BOT_Z5", "BOT_Z6");
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        walletService.settleMatch(
                "MATCH_ALL_BOTS", "TBL_Z", "POINTS_13", BigDecimal.valueOf(80), "BOT_Z1",
                java.util.Map.of("BOT_Z1", 0, "BOT_Z2", 40, "BOT_Z3", 60, "BOT_Z4", 80, "BOT_Z5", 80, "BOT_Z6", 50),
                players
        );

        assertThat(walletService.getPlatformTreasuryBalance()).isEqualByComparingTo(initialTreasury);
        assertThat(walletService.hasTransaction("RAKE_MATCH_ALL_BOTS")).isFalse();
        assertThat(walletService.hasTransaction("BOT_WIN_MATCH_ALL_BOTS")).isFalse();
    }

    @Test
    @DisplayName("6P Pool (2 Humans + 4 Bots, Human Winner): Treasury debits exact Rs. 310 net shortfall (subtracts winner entry)")
    void testPool6P2Humans4BotsHumanWinnerExactLoss() {
        String h1 = "USR_MP_H1";
        String h2 = "USR_MP_H2";
        List<String> players = List.of(h1, h2, "BOT_M1", "BOT_M2", "BOT_M3", "BOT_M4");
        fund(h1);
        fund(h2);

        BigDecimal stake = BigDecimal.valueOf(100);
        walletService.debit(h1, stake, "GAME_ENTRY_STAKE", "STAKE_MP_" + h1, "MATCH_MP_POOL", "Entry", null);
        walletService.debit(h2, stake, "GAME_ENTRY_STAKE", "STAKE_MP_" + h2, "MATCH_MP_POOL", "Entry", null);
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        // Gross pot 600, rake 90, net prize 510. Humans paid 200 total -> true net house loss = 510 - 200 = 310!
        walletService.settleMatch(
                "MATCH_MP_POOL", "TBL_MP", "POOL_101", stake, h1,
                java.util.Map.of(h1, 0, h2, 110, "BOT_M1", 105, "BOT_M2", 120, "BOT_M3", 102, "BOT_M4", 115),
                players
        );

        assertThat(walletService.getOrCreateWallet(h1).getBalance()).isEqualByComparingTo("1410.00");
        assertThat(walletService.getOrCreateWallet(h2).getBalance()).isEqualByComparingTo("900.00");
        assertThat(walletService.getPlatformTreasuryBalance().subtract(initialTreasury)).isEqualByComparingTo("-310.00");
        assertThat(walletService.hasTransaction("RAKE_MATCH_MP_POOL")).isFalse();
    }

    @Test
    @DisplayName("6P Pool (5 Humans + 1 Bot, Human Winner): Treasury debits exact Rs. 10 shortfall (500 paid vs 510 prize)")
    void testPool6P5Humans1BotHumanWinnerExactLoss() {
        List<String> humans = List.of("UH_1", "UH_2", "UH_3", "UH_4", "UH_5");
        List<String> players = List.of("UH_1", "UH_2", "UH_3", "UH_4", "UH_5", "BOT_SOLO");
        BigDecimal stake = BigDecimal.valueOf(100);
        for (String h : humans) {
            fund(h);
            walletService.debit(h, stake, "GAME_ENTRY_STAKE", "STAKE_5H_" + h, "MATCH_5H_POOL", "Entry", null);
        }
        BigDecimal initialTreasury = walletService.getPlatformTreasuryBalance();

        // Gross pot 600, rake 90, net prize 510. Humans paid 500 -> true house shortfall = 10.00 (was 110.00 before fix!)
        walletService.settleMatch(
                "MATCH_5H_POOL", "TBL_5H", "POOL_101", stake, "UH_1",
                java.util.Map.of("UH_1", 0, "UH_2", 105, "UH_3", 110, "UH_4", 108, "UH_5", 102, "BOT_SOLO", 115),
                players
        );

        assertThat(walletService.getOrCreateWallet("UH_1").getBalance()).isEqualByComparingTo("1410.00");
        assertThat(walletService.getPlatformTreasuryBalance().subtract(initialTreasury)).isEqualByComparingTo("-10.00");
        assertThat(walletService.hasTransaction("RAKE_MATCH_5H_POOL")).isFalse();
    }

    @Test
    @DisplayName("Segregated Wallets: Deposit, Winnings, and Bonus balances with withdrawal restrictions")
    void testSegregatedWalletBalances() {
        String playerId = "USR_SEGREGATED";
        WalletAccountDocument wallet = walletService.getOrCreateWallet(playerId);

        // 1. Initial credit as Deposit
        walletService.credit(playerId, BigDecimal.valueOf(500), "DEPOSIT", "DEP_1", null, "Deposit", null);
        wallet = walletService.getOrCreateWallet(playerId);
        assertThat(wallet.getDepositBalance()).isEqualByComparingTo(BigDecimal.valueOf(500));
        assertThat(wallet.getWinningsBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(wallet.getBonusBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(500));

        // 2. In B2B model, withdrawals from player balance are handled by operator cashier
        walletService.debit(playerId, BigDecimal.valueOf(100), "WITHDRAWAL", "WTH_1", null, "Cashout", null);
        wallet = walletService.getOrCreateWallet(playerId);
        assertThat(wallet.getDepositBalance()).isEqualByComparingTo(BigDecimal.valueOf(400));
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(400));

        // 3. Add Promotional Bonus and Game Win
        walletService.credit(playerId, BigDecimal.valueOf(50), "PROMOTIONAL_CREDIT", "BONUS_1", null, "Promo", null);
        walletService.credit(playerId, BigDecimal.valueOf(200), "GAME_WIN", "WIN_1", null, "Game Win", null);
        wallet = walletService.getOrCreateWallet(playerId);

        assertThat(wallet.getDepositBalance()).isEqualByComparingTo(BigDecimal.valueOf(400));
        assertThat(wallet.getBonusBalance()).isEqualByComparingTo(BigDecimal.valueOf(50));
        assertThat(wallet.getWinningsBalance()).isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(650));

        // 4. Withdrawal deducts from winnings first
        walletService.debit(playerId, BigDecimal.valueOf(150), "WITHDRAWAL", "WTH_OK", null, "Cashout", null);
        wallet = walletService.getOrCreateWallet(playerId);
        assertThat(wallet.getWinningsBalance()).isEqualByComparingTo(BigDecimal.valueOf(50));
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(500));

        // 5. Game entry debits prioritize Bonus -> Deposit -> Winnings
        walletService.debit(playerId, BigDecimal.valueOf(100), "GAME_ENTRY", "ENTRY_1", null, "Game Entry", null);
        wallet = walletService.getOrCreateWallet(playerId);
        // Bonus was 50 -> reduced to 0. Remaining 50 taken from Deposit (400 -> 350). Winnings untouched (50).
        assertThat(wallet.getBonusBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(wallet.getDepositBalance()).isEqualByComparingTo(BigDecimal.valueOf(350));
        assertThat(wallet.getWinningsBalance()).isEqualByComparingTo(BigDecimal.valueOf(50));
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(400));
    }

    @Test
    @DisplayName("TOURNAMENT_PRIZE credits withdrawable winningsBalance while TOURNAMENT_REFUND returns to depositBalance")
    void testTournamentPrizeCreditsWithdrawableWinnings() {
        String playerId = "USR_TRN_W";
        walletService.credit(playerId, BigDecimal.valueOf(100), "DEPOSIT", "DEP_T1", null, "Deposit", null);
        walletService.debit(playerId, BigDecimal.valueOf(100), "TOURNAMENT_ENTRY", "ENT_T1", "TRN1", "Entry", null);
        walletService.credit(playerId, BigDecimal.valueOf(500), "TOURNAMENT_PRIZE", "PRZ_T1", "TRN1", "Prize", null);
        walletService.credit(playerId, BigDecimal.valueOf(50), "TOURNAMENT_REFUND", "REF_T1", "TRN2", "Refund", null);

        WalletAccountDocument wallet = walletService.getOrCreateWallet(playerId);
        assertThat(wallet.getWinningsBalance()).isEqualByComparingTo(BigDecimal.valueOf(500));
        assertThat(wallet.getDepositBalance()).isEqualByComparingTo(BigDecimal.valueOf(50));
        assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(550));
    }
}
