package com.rummy.engine.bot;

import com.rummy.engine.EngineResult;
import com.rummy.engine.GameEngine;
import com.rummy.engine.command.*;
import com.rummy.engine.model.*;
import com.rummy.engine.rules.DealsRummyRules;
import com.rummy.engine.rules.PointsRummyRules;
import com.rummy.engine.rules.Pool101Rules;
import com.rummy.engine.rules.Pool201Rules;
import com.rummy.engine.rules.RummyRules;
import com.rummy.engine.rules.TwentyOneCardRummyRules;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BotPlayerAgentTest {

    private final PointsRummyRules rules = new PointsRummyRules();

    private static CardInstance card(Suit suit, Rank rank, String id) {
        return new CardInstance(id, Card.of(suit, rank), 1);
    }

    @Test
    @DisplayName("Bot should draw from discard pile if it improves the hand")
    void testBotDrawsFromDiscardWhenHelpful() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);

        // Bot hand has 4♥ 5♥
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "1"),
                card(Suit.HEARTS, Rank.FIVE, "2")
        );

        // Top discard is 6♥ (completes 4-5-6 sequence)
        CardInstance topDiscard = card(Suit.HEARTS, Rank.SIX, "TOP");

        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                hand, List.of(), topDiscard, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        DrawCommand drawCmd = (DrawCommand) cmd;
        assertThat(drawCmd.source()).isEqualTo(DrawSource.DISCARD_PILE);
    }

    @Test
    @DisplayName("Bot should draw from closed deck if discard does not help")
    void testBotDrawsFromClosedDeckWhenDiscardUnhelpful() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);

        // Bot hand has 4♥ 5♥
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "1"),
                card(Suit.HEARTS, Rank.FIVE, "2")
        );

        // Top discard is King of Spades (useless for 4♥ 5♥)
        CardInstance topDiscard = card(Suit.SPADES, Rank.KING, "TOP");

        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                hand, List.of(), topDiscard, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        DrawCommand drawCmd = (DrawCommand) cmd;
        assertThat(drawCmd.source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("Bot should automatically declare when holding a 14-card winning hand")
    void testBotDeclaresWhenWinning() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);

        // 14 winning cards
        List<CardInstance> hand14 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "1"),
                card(Suit.HEARTS, Rank.FIVE, "2"),
                card(Suit.HEARTS, Rank.SIX, "3"),
                card(Suit.HEARTS, Rank.SEVEN, "4"),

                card(Suit.CLUBS, Rank.NINE, "5"),
                card(Suit.CLUBS, Rank.TEN, "6"),
                card(Suit.CLUBS, Rank.JACK, "7"),

                card(Suit.SPADES, Rank.KING, "8"),
                card(Suit.HEARTS, Rank.KING, "9"),
                card(Suit.DIAMONDS, Rank.KING, "10"),

                card(Suit.SPADES, Rank.THREE, "11"),
                card(Suit.HEARTS, Rank.THREE, "12"),
                card(Suit.DIAMONDS, Rank.THREE, "13"),

                card(Suit.SPADES, Rank.TWO, "FINISH")
        );

        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand14, List.of(), null, null, 78,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DeclareCommand.class);
        DeclareCommand declareCmd = (DeclareCommand) cmd;
        assertThat(declareCmd.finishCardInstanceId()).isEqualTo("FINISH");
        assertThat(declareCmd.groups()).hasSize(4);
    }

    @Test
    @DisplayName("Bot should avoid discarding dangerous cards picked by opponents")
    void testDefensiveDiscardAvoidsFeedingOpponent() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        // Opponent picked 8♠
        bot.recordOpponentPick(Card.of(Suit.SPADES, Rank.EIGHT));

        // Bot has deadwood cards: 9♠ (10 pts, adjacent to 8♠!), 10♦ (10 pts, safe!)
        CardInstance nineSpades = card(Suit.SPADES, Rank.NINE, "9S");
        CardInstance tenDiamonds = card(Suit.DIAMONDS, Rank.TEN, "10D");
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "1"),
                card(Suit.HEARTS, Rank.FIVE, "2"),
                card(Suit.HEARTS, Rank.SIX, "3"),
                card(Suit.CLUBS, Rank.NINE, "4"),
                card(Suit.CLUBS, Rank.TEN, "5"),
                card(Suit.CLUBS, Rank.JACK, "6"),
                card(Suit.SPADES, Rank.KING, "7"),
                card(Suit.HEARTS, Rank.KING, "8"),
                card(Suit.DIAMONDS, Rank.KING, "9"),
                card(Suit.SPADES, Rank.THREE, "10"),
                card(Suit.HEARTS, Rank.THREE, "11"),
                card(Suit.DIAMONDS, Rank.THREE, "12"),
                nineSpades,
                tenDiamonds
        );

        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 5L,
                hand, List.of(), null, null, 70,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        DiscardCommand discardCmd = (DiscardCommand) cmd;
        // Bot should discard 10♦ instead of feeding 9♠ to the opponent!
        assertThat(discardCmd.cardInstanceId()).isEqualTo("10D");
    }

    @Test
    @DisplayName("Bot never drops on its opening turns, even with a hopeless hand")
    void testBotDoesNotDropStraightAfterTheDeal() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());

        assertThat(bot.decideAction(hopelessTurnView(false, 0, 0), rules)).isInstanceOf(DrawCommand.class);
        assertThat(bot.decideAction(hopelessTurnView(true, 0, 0), rules)).isInstanceOf(DrawCommand.class);
    }

    @Test
    @DisplayName("Heads-up Points HARD bot middle-drops a hopeless 0-pure 0-joker hand at turn 4")
    void testBotMiddleDropsHopelessHandLater() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());

        GameCommand cmd = null;
        for (int turn = 1; turn <= 4; turn++) {
            cmd = bot.decideAction(hopelessTurnView(turn > 1, 0, 0), rules);
            if (turn < 4) {
                assertThat(cmd).as("turn %d", turn).isInstanceOf(DrawCommand.class);
            }
        }
        assertThat(cmd).isInstanceOf(DropCommand.class);
        assertThat(cmd.playerId()).isEqualTo("BOT_1");
    }

    @Test
    @DisplayName("Pool bot keeps playing rather than drop into elimination")
    void testPoolBotDoesNotDropIntoElimination() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());

        for (int turn = 1; turn <= 10; turn++) {
            assertThat(bot.decideAction(hopelessTurnView(turn > 1, 101, 85), rules))
                    .as("turn %d", turn).isInstanceOf(DrawCommand.class);
        }
    }

    private static java.util.Random neverHesitates() {
        return new java.util.Random() {
            @Override
            public double nextDouble() {
                return 0.99;
            }
        };
    }

    private static PlayerGameView hopelessTurnView(boolean hasTakenFirstTurn, int eliminationThreshold, int cumulativeScore) {
        // Dry 13-card hand with 0 jokers, 0 melds, high deadwood points
        List<CardInstance> dryHand = List.of(
                card(Suit.SPADES, Rank.KING, "1"),
                card(Suit.HEARTS, Rank.KING, "2"),
                card(Suit.DIAMONDS, Rank.QUEEN, "3"),
                card(Suit.CLUBS, Rank.JACK, "4"),
                card(Suit.SPADES, Rank.TEN, "5"),
                card(Suit.HEARTS, Rank.NINE, "6"),
                card(Suit.DIAMONDS, Rank.EIGHT, "7"),
                card(Suit.CLUBS, Rank.SEVEN, "8"),
                card(Suit.SPADES, Rank.FOUR, "9"),
                card(Suit.HEARTS, Rank.THREE, "10"),
                card(Suit.DIAMONDS, Rank.TWO, "11"),
                card(Suit.CLUBS, Rank.FIVE, "12"),
                card(Suit.SPADES, Rank.ACE, "13")
        );

        return new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                dryHand, List.of(), null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, eliminationThreshold, cumulativeScore, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, hasTakenFirstTurn, null, false
        );
    }

    @Test
    @DisplayName("Bot should prioritize closed deck when lacking pure sequence and discard card only forms a set")
    void testPureSequenceDrawPriority() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);

        // Hand has pairs (8♠ 8♥) and scattered cards, but NO pure sequence
        List<CardInstance> hand = List.of(
                card(Suit.SPADES, Rank.EIGHT, "8S"),
                card(Suit.HEARTS, Rank.EIGHT, "8H"),
                card(Suit.CLUBS, Rank.TWO, "2C")
        );

        // Top discard is 8♦ (forms a set of 8s, but bot has 0 pure sequence)
        CardInstance topDiscard = card(Suit.DIAMONDS, Rank.EIGHT, "8D");

        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand, List.of(), topDiscard, null, 75,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        DrawCommand drawCmd = (DrawCommand) cmd;
        // Without pure sequence, bot should draw from closed deck rather than picking for a set
        assertThat(drawCmd.source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("Bot picks open card to reach 1-away even when raw point gain is under 8")
    void testOneAwayOpenPickupBelowOldThreshold() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        // 13 cards: 2 sequences (7 cards) + 3-card Set (10 cards) + [A♠, 2♠, 4♥] -> 1 card (3♠) puts hand at 12 melded + 1 card
        List<CardInstance> hand13 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "p1_1"),
                card(Suit.HEARTS, Rank.FIVE, "p1_2"),
                card(Suit.HEARTS, Rank.SIX, "p1_3"),
                card(Suit.HEARTS, Rank.SEVEN, "p1_4"),

                card(Suit.CLUBS, Rank.NINE, "p2_1"),
                card(Suit.CLUBS, Rank.TEN, "p2_2"),
                card(Suit.CLUBS, Rank.JACK, "p2_3"),

                card(Suit.SPADES, Rank.KING, "s1_1"),
                card(Suit.HEARTS, Rank.KING, "s1_2"),
                card(Suit.DIAMONDS, Rank.KING, "s1_3"),

                card(Suit.SPADES, Rank.ACE, "w1"),
                card(Suit.SPADES, Rank.TWO, "w2"),
                card(Suit.HEARTS, Rank.THREE, "loose3")
        );
        CardInstance threeSpades = card(Suit.SPADES, Rank.THREE, "3S_OPEN");
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand13, List.of(), threeSpades, null, 60,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd).source()).isEqualTo(DrawSource.DISCARD_PILE);
    }

    @Test
    @DisplayName("Bot prefers discarding a card that next downstream player explicitly passed on")
    void testPassedCardSafeDiscard() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        List<PlayerGameView.OpponentView> opponents = List.of(
                new PlayerGameView.OpponentView("OPP_NEXT", "Next", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        // Next player already picked 8♣ (making 9♣ dangerous!) and passed on 9♦ while open!
        bot.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.EIGHT));
        bot.recordOpponentPass("OPP_NEXT", Card.of(Suit.DIAMONDS, Rank.NINE));

        List<CardInstance> hand14 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "1"),
                card(Suit.HEARTS, Rank.FIVE, "2"),
                card(Suit.HEARTS, Rank.SIX, "3"),
                card(Suit.CLUBS, Rank.TWO, "4"),
                card(Suit.CLUBS, Rank.THREE, "5"),
                card(Suit.CLUBS, Rank.FOUR, "6"),
                card(Suit.SPADES, Rank.KING, "7"),
                card(Suit.HEARTS, Rank.KING, "8"),
                card(Suit.DIAMONDS, Rank.KING, "9"),
                card(Suit.SPADES, Rank.THREE, "10"),
                card(Suit.HEARTS, Rank.THREE, "11"),
                card(Suit.DIAMONDS, Rank.THREE, "12"),
                card(Suit.CLUBS, Rank.NINE, "9C_DANGER"),
                card(Suit.DIAMONDS, Rank.NINE, "9D_PASSED")
        );
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 6L,
                hand14, opponents, null, null, 60,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isEqualTo("9D_PASSED");
    }

    @Test
    @DisplayName("Bot ignores false connectors inside locked Pure Sequence and discards isolated loose card")
    void testFreeCardOnlyConnectorLogic() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        // Locked 11 melded cards: [5♣,6♣,7♣] Pure + [10♠,J♠,Q♠,K♠] Pure + [A♥,A♦,A♣,A♠] Set
        // Loose 3 cards: 7♦ (shares rank ONLY with locked 7♣!) + [6♥, 8♥] (real open 7♥ gap wait!)
        List<CardInstance> hand14 = List.of(
                card(Suit.CLUBS, Rank.FIVE, "5C"),
                card(Suit.CLUBS, Rank.SIX, "6C"),
                card(Suit.CLUBS, Rank.SEVEN, "7C_LOCKED"),
                card(Suit.SPADES, Rank.TEN, "10S"),
                card(Suit.SPADES, Rank.JACK, "JS"),
                card(Suit.SPADES, Rank.QUEEN, "QS"),
                card(Suit.SPADES, Rank.KING, "KS"),
                card(Suit.HEARTS, Rank.ACE, "AH"),
                card(Suit.DIAMONDS, Rank.ACE, "AD"),
                card(Suit.CLUBS, Rank.ACE, "AC"),
                card(Suit.SPADES, Rank.ACE, "AS"),
                card(Suit.DIAMONDS, Rank.SEVEN, "7D_FAKE_PAIR"),
                card(Suit.HEARTS, Rank.SIX, "6H"),
                card(Suit.HEARTS, Rank.EIGHT, "8H")
        );
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand14, List.of(), null, null, 70,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true
        );
        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isEqualTo("7D_FAKE_PAIR");
    }

    @Test
    @DisplayName("Bot takes smart Turn-1 First Drop on crowded table when dealt a dead brick hand")
    void testTurn1FirstDropAtCrowdedTable() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        List<PlayerGameView.OpponentView> fourOpponents = List.of(
                new PlayerGameView.OpponentView("O1", "O1", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O2", "O2", 2, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O3", "O3", 3, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O4", "O4", 4, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        List<CardInstance> dryHand = List.of(
                card(Suit.SPADES, Rank.KING, "1"),
                card(Suit.HEARTS, Rank.KING, "2"),
                card(Suit.DIAMONDS, Rank.QUEEN, "3"),
                card(Suit.CLUBS, Rank.JACK, "4"),
                card(Suit.SPADES, Rank.TEN, "5"),
                card(Suit.HEARTS, Rank.NINE, "6"),
                card(Suit.DIAMONDS, Rank.EIGHT, "7"),
                card(Suit.CLUBS, Rank.SEVEN, "8"),
                card(Suit.SPADES, Rank.FOUR, "9"),
                card(Suit.HEARTS, Rank.THREE, "10"),
                card(Suit.DIAMONDS, Rank.TWO, "11"),
                card(Suit.CLUBS, Rank.FIVE, "12"),
                card(Suit.SPADES, Rank.ACE, "13")
        );
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                dryHand, fourOpponents, null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, false, null, false
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DropCommand.class);
    }

    @Test
    @DisplayName("HARD bot declines 2-card open pair before forming a Pure Sequence to preserve closed-deck Joker outs")
    void testPrePureConnectorOpenDeclinedToProtectClosedDeck() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        // No pure sequence yet, holds 4♥ + dead K♠; open 5♥ only forms a 2-card pair, so closed deck stays superior
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "4H"),
                card(Suit.SPADES, Rank.KING, "KS"),
                card(Suit.CLUBS, Rank.NINE, "9C"),
                card(Suit.DIAMONDS, Rank.SEVEN, "7D"),
                card(Suit.SPADES, Rank.TWO, "2S"),
                card(Suit.CLUBS, Rank.FIVE, "5C"),
                card(Suit.DIAMONDS, Rank.NINE, "9D"),
                card(Suit.SPADES, Rank.SIX, "6S"),
                card(Suit.HEARTS, Rank.EIGHT, "8H"),
                card(Suit.CLUBS, Rank.TWO, "2C"),
                card(Suit.DIAMONDS, Rank.JACK, "JD"),
                card(Suit.SPADES, Rank.TEN, "10S"),
                card(Suit.CLUBS, Rank.SIX, "6C")
        );
        CardInstance openFiveH = card(Suit.HEARTS, Rank.FIVE, "OPEN_5H");
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand, List.of(), openFiveH, null, 70,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd).source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("Bot rejects marginal non-meld 2-card open pickup (< 8 gain) to preserve closed-deck draws and hand secrecy")
    void testPostPureNonMeldLowGainOpenDeclined() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        // Already has [2♠,3♠,4♠] Pure + [6♥,7♥,8♥] Pure + [9♣,9♦,9♥] Set + [4♦, K♣, Q♠, J♦]
        // Open 3♦ only forms a 2-card pair (gain = 10 - 3 = 7 < 8) without finishing a meld, so CLOSED_DECK is preferred!
        List<CardInstance> hand = List.of(
                card(Suit.SPADES, Rank.TWO, "1"),
                card(Suit.SPADES, Rank.THREE, "2"),
                card(Suit.SPADES, Rank.FOUR, "3"),
                card(Suit.HEARTS, Rank.SIX, "4"),
                card(Suit.HEARTS, Rank.SEVEN, "5"),
                card(Suit.HEARTS, Rank.EIGHT, "6"),
                card(Suit.CLUBS, Rank.NINE, "7"),
                card(Suit.DIAMONDS, Rank.NINE, "8"),
                card(Suit.HEARTS, Rank.NINE, "9"),
                card(Suit.DIAMONDS, Rank.FOUR, "4D"),
                card(Suit.CLUBS, Rank.KING, "KC"),
                card(Suit.SPADES, Rank.QUEEN, "QS"),
                card(Suit.DIAMONDS, Rank.JACK, "JD")
        );
        CardInstance openThreeD = card(Suit.DIAMONDS, Rank.THREE, "OPEN_3D");
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand, List.of(), openThreeD, null, 38,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd).source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("Bot prefers discarding near card rejected by next player over fresh high card")
    void testDownstreamRejectedCardSafetyPreference() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD);
        List<PlayerGameView.OpponentView> opponents = List.of(
                new PlayerGameView.OpponentView("O_NEXT", "Next", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        // Next player threw K♣ -> K♦ becomes safer than equally unmelded Q♠
        bot.recordOpponentDiscard("O_NEXT", Card.of(Suit.CLUBS, Rank.KING));

        List<CardInstance> hand14 = List.of(
                card(Suit.SPADES, Rank.TWO, "1"),
                card(Suit.SPADES, Rank.THREE, "2"),
                card(Suit.SPADES, Rank.FOUR, "3"),
                card(Suit.HEARTS, Rank.FIVE, "4"),
                card(Suit.HEARTS, Rank.SIX, "5"),
                card(Suit.HEARTS, Rank.SEVEN, "6"),
                card(Suit.CLUBS, Rank.TEN, "7"),
                card(Suit.DIAMONDS, Rank.TEN, "8"),
                card(Suit.SPADES, Rank.TEN, "9"),
                card(Suit.CLUBS, Rank.THREE, "10"),
                card(Suit.DIAMONDS, Rank.THREE, "11"),
                card(Suit.HEARTS, Rank.THREE, "12"),
                card(Suit.SPADES, Rank.QUEEN, "QS_FRESH"),
                card(Suit.DIAMONDS, Rank.KING, "KD_SAFE")
        );
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand14, opponents, null, null, 20,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isEqualTo("KD_SAFE");
    }

    @Test
    @DisplayName("Bot avoids dead 1-away traps when outs are exhausted in discard history")
    void testOneAwayEscapeFromDeadOuts() {
        CardInstance cutJoker = card(Suit.SPADES, Rank.QUEEN, "CJ_QS");
        // 11 melded cards (5-card pure + 3-card pure + 3-card pure) + 3 unmelded cards {5♦, 6♦, 6♣}:
        // Discarding 5♦ keeps pair (6♦, 6♣) needing 6♠/6♥; discarding 6♣ keeps connector (5♦, 6♦) needing 4♦/7♦.
        List<CardInstance> hand14 = List.of(
                card(Suit.SPADES, Rank.ACE, "m1_1"),
                card(Suit.SPADES, Rank.TWO, "m1_2"),
                card(Suit.SPADES, Rank.THREE, "m1_3"),
                card(Suit.SPADES, Rank.FOUR, "m1_4"),
                card(Suit.SPADES, Rank.FIVE, "m1_5"),
                card(Suit.HEARTS, Rank.ACE, "m2_1"),
                card(Suit.HEARTS, Rank.TWO, "m2_2"),
                card(Suit.HEARTS, Rank.THREE, "m2_3"),
                card(Suit.CLUBS, Rank.ACE, "m3_1"),
                card(Suit.CLUBS, Rank.TWO, "m3_2"),
                card(Suit.CLUBS, Rank.THREE, "m3_3"),
                card(Suit.DIAMONDS, Rank.FIVE, "5D_CONN"),
                card(Suit.DIAMONDS, Rank.SIX, "6D_SHARED"),
                card(Suit.CLUBS, Rank.SIX, "6C_PAIR")
        );

        // Exhaust all remaining wild jokers (2 printed jokers + all 8 Queens across 2 decks)
        List<CardInstance> baseSeenJokers = new ArrayList<>();
        baseSeenJokers.add(new CardInstance("PJ_1", Card.printedJoker(), 1));
        baseSeenJokers.add(new CardInstance("PJ_2", Card.printedJoker(), 2));
        for (Suit s : Suit.values()) {
            baseSeenJokers.add(new CardInstance("Q1_" + s, Card.of(s, Rank.QUEEN), 1));
            baseSeenJokers.add(new CardInstance("Q2_" + s, Card.of(s, Rank.QUEEN), 2));
        }

        // Scenario A: 4♦ and 7♦ are completely dead -> keeping (5♦, 6♦) is a dead 1-away trap, so bot discards 5♦
        List<CardInstance> historyDeadDiamonds = new ArrayList<>(baseSeenJokers);
        historyDeadDiamonds.add(new CardInstance("4D_1", Card.of(Suit.DIAMONDS, Rank.FOUR), 1));
        historyDeadDiamonds.add(new CardInstance("4D_2", Card.of(Suit.DIAMONDS, Rank.FOUR), 2));
        historyDeadDiamonds.add(new CardInstance("7D_1", Card.of(Suit.DIAMONDS, Rank.SEVEN), 1));
        historyDeadDiamonds.add(new CardInstance("7D_2", Card.of(Suit.DIAMONDS, Rank.SEVEN), 2));

        BotPlayerAgent botA = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView viewA = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 10L,
                hand14, List.of(), null, cutJoker, 40,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, historyDeadDiamonds, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand cmdA = botA.decideAction(viewA, rules);
        assertThat(cmdA).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmdA).cardInstanceId()).isEqualTo("5D_CONN");

        // Scenario B: 6♠ and 6♥ are completely dead while 4♦/7♦ are live -> keeping (6♦, 6♣) is a dead trap, so bot discards 6♣
        List<CardInstance> historyDeadSixes = new ArrayList<>(baseSeenJokers);
        historyDeadSixes.add(new CardInstance("6S_1", Card.of(Suit.SPADES, Rank.SIX), 1));
        historyDeadSixes.add(new CardInstance("6S_2", Card.of(Suit.SPADES, Rank.SIX), 2));
        historyDeadSixes.add(new CardInstance("6H_1", Card.of(Suit.HEARTS, Rank.SIX), 1));
        historyDeadSixes.add(new CardInstance("6H_2", Card.of(Suit.HEARTS, Rank.SIX), 2));

        BotPlayerAgent botB = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView viewB = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 10L,
                hand14, List.of(), null, cutJoker, 40,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, historyDeadSixes, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand cmdB = botB.decideAction(viewB, rules);
        assertThat(cmdB).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmdB).cardInstanceId()).isEqualTo("6C_PAIR");
    }

    @Test
    @DisplayName("HARD bot denies hot open discard needed by next player when it modestly reduces deadwood")
    void testDenialPickupAgainstHotNextOpponent() {
        List<PlayerGameView.OpponentView> opponents = List.of(
                new PlayerGameView.OpponentView("OPP_NEXT", "Next", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        // 9 melded cards (2 pure sequences + set of 6s) + 4 unmelded low cards {2♦, 4♦, 3♥, 5♠} = 14 pts;
        // picking 6♣ extends set 6♠-6♥-6♦-6♣ (does NOT form a pure sequence) and discards 5♠
        // (gain = 5 < 8, unmelded remaining = 3 -> skips without denial).
        List<CardInstance> hand13 = List.of(
                card(Suit.SPADES, Rank.EIGHT, "m1_1"),
                card(Suit.SPADES, Rank.NINE, "m1_2"),
                card(Suit.SPADES, Rank.TEN, "m1_3"),
                card(Suit.HEARTS, Rank.EIGHT, "m2_1"),
                card(Suit.HEARTS, Rank.NINE, "m2_2"),
                card(Suit.HEARTS, Rank.TEN, "m2_3"),
                card(Suit.SPADES, Rank.SIX, "s1_1"),
                card(Suit.HEARTS, Rank.SIX, "s1_2"),
                card(Suit.DIAMONDS, Rank.SIX, "s1_3"),
                card(Suit.DIAMONDS, Rank.TWO, "u1"),
                card(Suit.DIAMONDS, Rank.FOUR, "u2"),
                card(Suit.HEARTS, Rank.THREE, "u3"),
                card(Suit.SPADES, Rank.FIVE, "u4")
        );
        CardInstance topSixClubs = card(Suit.CLUBS, Rank.SIX, "6C_TOP");
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand13, opponents, topSixClubs, null, 60,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(topSixClubs), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );

        // Baseline without opponent picks: gain=5 (<8) and 3 unmelded left -> draws from closed deck
        BotPlayerAgent neutralBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        GameCommand neutralCmd = neutralBot.decideAction(view, rules);
        assertThat(neutralCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) neutralCmd).source()).isEqualTo(DrawSource.CLOSED_DECK);

        // With next downstream opponent having picked a 4♣-5♣ cluster: 6♣ danger = 120 >= 80 -> deny from discard pile!
        BotPlayerAgent denyingBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        denyingBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.FOUR));
        denyingBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.FIVE));
        GameCommand denyCmd = denyingBot.decideAction(view, rules);
        assertThat(denyCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) denyCmd).source()).isEqualTo(DrawSource.DISCARD_PILE);
    }

    @Test
    @DisplayName("HARD bot locks final-deal Deals Rummy victory via protective drop when ahead safely")
    void testDealsProtectiveFinalDealFirstDrop() {
        DealsRummyRules dealsRules = new DealsRummyRules(); // totalDeals=2, firstDrop=20
        List<CardInstance> dryHand = List.of(
                card(Suit.SPADES, Rank.KING, "1"),
                card(Suit.HEARTS, Rank.KING, "2"),
                card(Suit.DIAMONDS, Rank.QUEEN, "3"),
                card(Suit.CLUBS, Rank.JACK, "4"),
                card(Suit.SPADES, Rank.TEN, "5"),
                card(Suit.HEARTS, Rank.NINE, "6"),
                card(Suit.DIAMONDS, Rank.EIGHT, "7"),
                card(Suit.CLUBS, Rank.SEVEN, "8"),
                card(Suit.SPADES, Rank.FOUR, "9"),
                card(Suit.HEARTS, Rank.THREE, "10"),
                card(Suit.DIAMONDS, Rank.TWO, "11"),
                card(Suit.CLUBS, Rank.FIVE, "12"),
                card(Suit.SPADES, Rank.ACE, "13")
        );
        List<PlayerGameView.OpponentView> headToHeadRival = List.of(
                new PlayerGameView.OpponentView("OPP_1", "Rival", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 100L, null)
        );
        List<PlayerGameView.OpponentView> multiRivals = List.of(
                new PlayerGameView.OpponentView("OPP_1", "Rival 1", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 100L, null),
                new PlayerGameView.OpponentView("OPP_2", "Rival 2", 2, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 90L, null)
        );

        // 2-player Deals Rummy: manual drop is disallowed even with a +80 lead on final deal
        BotPlayerAgent headsUpBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView headsUpLeadView = new PlayerGameView(
                "T1", "G2", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                dryHand, headToHeadRival, null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_RUMMY", 2, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 180L, false, null, false
        );
        assertThat(headsUpLeadView.manualDropAllowed()).isFalse();
        assertThat(headsUpBot.decideAction(headsUpLeadView, dealsRules)).isInstanceOf(DrawCommand.class);

        // 3+ player Deals Rummy: Deal 2 of 2, bot leads 180 vs 100 (+80 > 50) -> protective DropCommand allowed
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView safeLeadView = new PlayerGameView(
                "T1", "G2", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                dryHand, multiRivals, null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_RUMMY", 2, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 180L, false, null, false
        );
        assertThat(safeLeadView.manualDropAllowed()).isTrue();
        assertThat(bot.decideAction(safeLeadView, dealsRules)).isInstanceOf(DropCommand.class);

        // Deal 1 of 2 with same chip numbers -> never protective-drops Deal 1
        BotPlayerAgent botDeal1 = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView deal1View = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                dryHand, multiRivals, null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_RUMMY", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 180L, false, null, false
        );
        assertThat(botDeal1.decideAction(deal1View, dealsRules)).isInstanceOf(DrawCommand.class);
    }

    @Test
    @DisplayName("HARD bot skips Pool 101 middle drop to pressure an opponent in the bust zone")
    void testPoolBotHoldsWhenOpponentInBustZone() {
        Pool101Rules poolRules = new Pool101Rules();
        List<CardInstance> dryHand = List.of(
                card(Suit.SPADES, Rank.KING, "1"),
                card(Suit.HEARTS, Rank.KING, "2"),
                card(Suit.DIAMONDS, Rank.QUEEN, "3"),
                card(Suit.CLUBS, Rank.JACK, "4"),
                card(Suit.SPADES, Rank.TEN, "5"),
                card(Suit.HEARTS, Rank.NINE, "6"),
                card(Suit.DIAMONDS, Rank.EIGHT, "7"),
                card(Suit.CLUBS, Rank.SEVEN, "8"),
                card(Suit.SPADES, Rank.FOUR, "9"),
                card(Suit.HEARTS, Rank.THREE, "10"),
                card(Suit.DIAMONDS, Rank.TWO, "11"),
                card(Suit.CLUBS, Rank.FIVE, "12"),
                card(Suit.SPADES, Rank.ACE, "13")
        );

        PlayerGameView safeOppView = new PlayerGameView(
                "T1", "G_POOL", "BOT_1", GameStatus.IN_PROGRESS, 8L,
                dryHand,
                List.of(
                        new PlayerGameView.OpponentView("OPP_1", "Safe", 1, PlayerStatus.ACTIVE, 13, 0, 20, false, false, List.of(), 0L, null),
                        new PlayerGameView.OpponentView("OPP_2", "Other", 2, PlayerStatus.ACTIVE, 13, 0, 25, false, false, List.of(), 0L, null)),
                null, null, 55,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POOL_101", 2, 101, 10, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 0, 0L, true, null, false
        );
        PlayerGameView bustOppView = new PlayerGameView(
                "T1", "G_POOL", "BOT_1", GameStatus.IN_PROGRESS, 8L,
                dryHand,
                List.of(
                        new PlayerGameView.OpponentView("OPP_1", "OnEdge", 1, PlayerStatus.ACTIVE, 13, 0, 80, false, false, List.of(), 0L, null),
                        new PlayerGameView.OpponentView("OPP_2", "Other", 2, PlayerStatus.ACTIVE, 13, 0, 25, false, false, List.of(), 0L, null)),
                null, null, 55,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POOL_101", 2, 101, 10, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 0, 0L, true, null, false
        );

        BotPlayerAgent botDrop = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        BotPlayerAgent botPressure = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        GameCommand safeCmd = null;
        GameCommand pressureCmd = null;
        for (int turn = 1; turn <= 8; turn++) {
            safeCmd = botDrop.decideAction(safeOppView, poolRules);
            pressureCmd = botPressure.decideAction(bustOppView, poolRules);
        }

        // At turn 8 against safe opponent (20 pts), bot takes middle drop; against bust-zone opponent (80 >= 76), bot holds and draws!
        assertThat(safeCmd).isInstanceOf(DropCommand.class);
        assertThat(pressureCmd).isInstanceOf(DrawCommand.class);
    }

    @Test
    @DisplayName("Two-arg PlayerGameView.from resolves Pool 101 limit and Deals totalDeals automatically")
    void testTwoArgViewDerivesPoolAndDealsContext() {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        Instant now = Instant.now();

        Pool101Rules poolRules = new Pool101Rules();
        GameState poolState = new GameState("G_POOL_VIEW", "T_PV", "POOL_101", "1.0.0", List.of(), Deck.createStandard13CardDeck());
        engine.process(poolState, new JoinCommand("j1", "G_POOL_VIEW", "P1", "Bot", 0, true, now), poolRules);
        engine.process(poolState, new JoinCommand("j2", "G_POOL_VIEW", "P2", "Human", 1, false, now), poolRules);
        engine.process(poolState, new ReadyCommand("r1", "G_POOL_VIEW", "P1", now), poolRules);
        engine.process(poolState, new ReadyCommand("r2", "G_POOL_VIEW", "P2", now), poolRules);
        engine.process(poolState, new StartGameCommand("s1", "G_POOL_VIEW", "P1", now), poolRules);

        PlayerGameView poolView = PlayerGameView.from(poolState, "P1");
        assertThat(poolView.eliminationThreshold()).isEqualTo(101);
        assertThat(poolView.totalDeals()).isEqualTo(1);

        DealsRummyRules dealsRules = new DealsRummyRules("DEALS_2", 2);
        GameState dealsState = new GameState("G_DEALS_VIEW", "T_DV", "DEALS_2", "1.0.0", List.of(), Deck.createStandard13CardDeck());
        engine.process(dealsState, new JoinCommand("j3", "G_DEALS_VIEW", "P1", "Bot", 0, true, now), dealsRules);
        engine.process(dealsState, new JoinCommand("j4", "G_DEALS_VIEW", "P2", "Human", 1, false, now), dealsRules);
        engine.process(dealsState, new ReadyCommand("r3", "G_DEALS_VIEW", "P1", now), dealsRules);
        engine.process(dealsState, new ReadyCommand("r4", "G_DEALS_VIEW", "P2", now), dealsRules);
        engine.process(dealsState, new StartGameCommand("s2", "G_DEALS_VIEW", "P1", now), dealsRules);

        PlayerGameView dealsView = PlayerGameView.from(dealsState, "P1");
        assertThat(dealsView.totalDeals()).isEqualTo(2);
    }

    @Test
    @DisplayName("Deals final deal commits to meld when trailing and sheds high deadwood when leading; Pool sheds inside 80-pt knockout buffer")
    void testDealsLeadTrailAndPoolBufferDiscardStrategy() {
        // 11 melded cards (1 pure [2♠..5♠] + 2 sets [8♣,8♦,8♠] + [9♣,9♦,9♥,9♠]) -> hasTwoSequences=false (not 1-away)
        // Plus 3 free cards {K♠(10), K♣(10), 3♦(3)}: sheds K♠ when leading in Deals or inside Pool 80-pt buffer, keeps pair when trailing in Deals
        List<CardInstance> hand14 = List.of(
                card(Suit.SPADES, Rank.TWO, "p1_1"),
                card(Suit.SPADES, Rank.THREE, "p1_2"),
                card(Suit.SPADES, Rank.FOUR, "p1_3"),
                card(Suit.SPADES, Rank.FIVE, "p1_4"),
                card(Suit.CLUBS, Rank.EIGHT, "s1_1"),
                card(Suit.DIAMONDS, Rank.EIGHT, "s1_2"),
                card(Suit.SPADES, Rank.EIGHT, "s1_3"),
                card(Suit.CLUBS, Rank.NINE, "s2_1"),
                card(Suit.DIAMONDS, Rank.NINE, "s2_2"),
                card(Suit.HEARTS, Rank.NINE, "s2_3"),
                card(Suit.SPADES, Rank.NINE, "s2_4"),
                card(Suit.SPADES, Rank.KING, "KS_HIGH"),
                card(Suit.CLUBS, Rank.KING, "KC_PAIR"),
                card(Suit.DIAMONDS, Rank.THREE, "3D_LOW")
        );
        // Mark 1 copy each of K♥ and K♦ as seen so keeping (K♠,K♣) leaves 2 live King outs
        List<CardInstance> seenHistory = List.of(
                card(Suit.HEARTS, Rank.KING, "KH_SEEN"),
                card(Suit.DIAMONDS, Rank.KING, "KD_SEEN")
        );

        DealsRummyRules deals2 = new DealsRummyRules("DEALS_2", 2);
        List<PlayerGameView.OpponentView> leadOpp = List.of(
                new PlayerGameView.OpponentView("OPP", "Opp", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 120L, null)
        );
        List<PlayerGameView.OpponentView> trailOpp = List.of(
                new PlayerGameView.OpponentView("OPP", "Opp", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 220L, null)
        );

        // Leading Deals final deal (160 vs 120 = +40): trim KS_HIGH (10 pts) to keep deadwood strictly under safe lead/2
        BotPlayerAgent leadingBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView leadingView = new PlayerGameView(
                "T1", "G_DEALS", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand14, leadOpp, null, null, 60,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, seenHistory, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_2", 2, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 160L, true, null, false
        );
        GameCommand leadCmd = leadingBot.decideAction(leadingView, deals2);
        assertThat(leadCmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) leadCmd).cardInstanceId()).isEqualTo("KS_HIGH");

        // Trailing Deals final deal (100 vs 220 = -120): keep K♠+K♣ pair and discard 3D_LOW to maximize meld/declaration speed
        BotPlayerAgent trailingBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView trailingView = new PlayerGameView(
                "T1", "G_DEALS", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand14, trailOpp, null, null, 60,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, seenHistory, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_2", 2, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 100L, true, null, false
        );
        GameCommand trailCmd = trailingBot.decideAction(trailingView, deals2);
        assertThat(trailCmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) trailCmd).cardInstanceId()).isEqualTo("3D_LOW");

        // Pool 101 at 50 pts (remaining = 51 <= 60, inside single-show elimination buffer): sheds KS_HIGH early
        Pool101Rules pool101 = new Pool101Rules();
        BotPlayerAgent poolBot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView poolBufferView = new PlayerGameView(
                "T1", "G_POOL", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand14, List.of(), null, null, 60,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, seenHistory, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POOL_101", 2, 101, 50, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand poolCmd = poolBot.decideAction(poolBufferView, pool101);
        assertThat(poolCmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) poolCmd).cardInstanceId()).isEqualTo("KS_HIGH");
    }

    @Test
    @DisplayName("21-Card HARD bot blocks hot downstream opponents via denial draw and avoids dead 1-away traps")
    void testTwentyOneCardDenialDrawAndLiveRollout() {
        var r21 = new com.rummy.engine.rules.TwentyOneCardRummyRules();

        // 1. Hand with 3 pure sequences + 2 sets (15 melded) + 6 unmelded {2♣(d1), 2♣(d2), 2♦, 3♥(d1), 3♥(d2), 3♦}:
        // Picking 2♠ forms {2♠,2♣,2♦} leaving {2♣,3♥,3♥} (unmeldedCount = 3 > 2) and gain = 7 (< OPEN_CARD_MIN_GAIN = 8).
        // Without downstream opponent pressure, bot refuses open 2♠; WITH Opp hot on 3♠/4♠, bot picks 2♠ to deny!
        List<CardInstance> hand21 = List.of(
                card(Suit.HEARTS, Rank.SEVEN, "p1_1"),
                card(Suit.HEARTS, Rank.EIGHT, "p1_2"),
                card(Suit.HEARTS, Rank.NINE, "p1_3"),
                card(Suit.CLUBS, Rank.FIVE, "p2_1"),
                card(Suit.CLUBS, Rank.SIX, "p2_2"),
                card(Suit.CLUBS, Rank.SEVEN, "p2_3"),
                card(Suit.DIAMONDS, Rank.SEVEN, "p3_1"),
                card(Suit.DIAMONDS, Rank.EIGHT, "p3_2"),
                card(Suit.DIAMONDS, Rank.NINE, "p3_3"),
                card(Suit.SPADES, Rank.KING, "s1_1"),
                card(Suit.HEARTS, Rank.KING, "s1_2"),
                card(Suit.DIAMONDS, Rank.KING, "s1_3"),
                card(Suit.SPADES, Rank.TEN, "s2_1"),
                card(Suit.HEARTS, Rank.TEN, "s2_2"),
                card(Suit.DIAMONDS, Rank.TEN, "s2_3"),
                new CardInstance("u_2c1", Card.of(Suit.CLUBS, Rank.TWO), 1),
                new CardInstance("u_2c2", Card.of(Suit.CLUBS, Rank.TWO), 2),
                new CardInstance("u_2d1", Card.of(Suit.DIAMONDS, Rank.TWO), 1),
                new CardInstance("u_3h1", Card.of(Suit.HEARTS, Rank.THREE), 1),
                new CardInstance("u_3h2", Card.of(Suit.HEARTS, Rank.THREE), 2),
                new CardInstance("u_3d1", Card.of(Suit.DIAMONDS, Rank.THREE), 1)
        );
        PlayerGameView denyView = new PlayerGameView(
                "T21", "G21", "BOT_1", GameStatus.IN_PROGRESS, 5L,
                hand21,
                List.of(new PlayerGameView.OpponentView("OPP_NEXT", "Opp", 1, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null)),
                card(Suit.SPADES, Rank.TWO, "TOP_2S"),
                null, 90,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        BotPlayerAgent calmBot = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        GameCommand calmDraw = calmBot.decideAction(denyView, r21);
        assertThat(calmDraw).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) calmDraw).source()).isEqualTo(DrawSource.CLOSED_DECK);

        BotPlayerAgent denyBot = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        denyBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.SPADES, Rank.THREE));
        denyBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.SPADES, Rank.FOUR));
        GameCommand denyDraw = denyBot.decideAction(denyView, r21);
        assertThat(denyDraw).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) denyDraw).source()).isEqualTo(DrawSource.DISCARD_PILE);

        // 2. Dead 1-away trap test: 19 melded + {2♠, 3♠, 3♥} = 22 cards.
        // Without rollout, keeping {2♠, 3♠} (5 pts) beats {3♠, 3♥} (6 pts); with A♠ & 4♠ all dead in discardHistory,
        // {2♠, 3♠} has 0 outs (+8 dead trap), whereas {3♠, 3♥} has live 3♣/3♦ set outs, so HARD discards 2S_DEAD!
        List<CardInstance> hand22Trap = List.of(
                card(Suit.HEARTS, Rank.TWO, "p1_1"),
                card(Suit.HEARTS, Rank.THREE, "p1_2"),
                card(Suit.HEARTS, Rank.FOUR, "p1_3"),
                card(Suit.HEARTS, Rank.FIVE, "p1_4"), // 4-card pure -> 19 melded total!
                card(Suit.CLUBS, Rank.SIX, "p2_1"),
                card(Suit.CLUBS, Rank.SEVEN, "p2_2"),
                card(Suit.CLUBS, Rank.EIGHT, "p2_3"),
                card(Suit.DIAMONDS, Rank.SEVEN, "p3_1"),
                card(Suit.DIAMONDS, Rank.EIGHT, "p3_2"),
                card(Suit.DIAMONDS, Rank.NINE, "p3_3"),
                card(Suit.SPADES, Rank.KING, "s1_1"),
                card(Suit.HEARTS, Rank.KING, "s1_2"),
                card(Suit.CLUBS, Rank.KING, "s1_3"),
                card(Suit.SPADES, Rank.TEN, "s2_1"),
                card(Suit.HEARTS, Rank.TEN, "s2_2"),
                card(Suit.DIAMONDS, Rank.TEN, "s2_3"),
                card(Suit.SPADES, Rank.JACK, "s3_1"),
                card(Suit.HEARTS, Rank.JACK, "s3_2"),
                card(Suit.CLUBS, Rank.JACK, "s3_3"),
                card(Suit.SPADES, Rank.TWO, "2S_DEAD"),
                card(Suit.SPADES, Rank.THREE, "3S_SHARED"),
                card(Suit.HEARTS, Rank.THREE, "3H_LIVE")
        );
        List<CardInstance> deadHistory = List.of(
                new CardInstance("as1", Card.of(Suit.SPADES, Rank.ACE), 1),
                new CardInstance("as2", Card.of(Suit.SPADES, Rank.ACE), 2),
                new CardInstance("as3", Card.of(Suit.SPADES, Rank.ACE), 3),
                new CardInstance("4s1", Card.of(Suit.SPADES, Rank.FOUR), 1),
                new CardInstance("4s2", Card.of(Suit.SPADES, Rank.FOUR), 2),
                new CardInstance("4s3", Card.of(Suit.SPADES, Rank.FOUR), 3)
        );
        BotPlayerAgent rolloutBot = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView trapView = new PlayerGameView(
                "T21", "G21", "BOT_1", GameStatus.IN_PROGRESS, 5L,
                hand22Trap, List.of(), null, null, 80,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, deadHistory, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand trapCmd = rolloutBot.decideAction(trapView, r21);
        assertThat(trapCmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) trapCmd).cardInstanceId()).isEqualTo("2S_DEAD");
    }

    @Test
    @DisplayName("Bot rejects duplicate Deck-2 open card when card is already melded in Pure Sequence across all variants")
    void testRejectsDuplicateCopyOfExistingPureCardAcrossVariants() {
        List<CardInstance> hand13 = List.of(
                new CardInstance("6H_1", Card.of(Suit.HEARTS, Rank.SIX), 1),
                new CardInstance("7H_1", Card.of(Suit.HEARTS, Rank.SEVEN), 1),
                new CardInstance("8H_1", Card.of(Suit.HEARTS, Rank.EIGHT), 1),
                card(Suit.CLUBS, Rank.TWO, "2C"),
                card(Suit.CLUBS, Rank.THREE, "3C"),
                card(Suit.CLUBS, Rank.FOUR, "4C"),
                card(Suit.SPADES, Rank.NINE, "9S"),
                card(Suit.DIAMONDS, Rank.NINE, "9D"),
                card(Suit.CLUBS, Rank.NINE, "9C"),
                card(Suit.SPADES, Rank.KING, "KS"),
                card(Suit.DIAMONDS, Rank.QUEEN, "QD"),
                card(Suit.CLUBS, Rank.FIVE, "5C"),
                card(Suit.DIAMONDS, Rank.THREE, "3D")
        );
        CardInstance duplicateSevenHearts = new CardInstance("7H_2", Card.of(Suit.HEARTS, Rank.SEVEN), 2);

        List<RummyRules> rules13List = List.of(
                new PointsRummyRules(),
                new Pool101Rules(),
                new Pool201Rules(),
                new DealsRummyRules("DEALS_2", 2)
        );
        for (RummyRules r : rules13List) {
            BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Aarav", BotDifficulty.HARD, neverHesitates());
            PlayerGameView view = new PlayerGameView(
                    "T1", "G1_" + r.getRulesetId(), "BOT_1", GameStatus.IN_PROGRESS, 4L,
                    hand13, List.of(), duplicateSevenHearts, null, 60,
                    "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                    null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                    r.getRulesetId(), 1, r.getEliminationThreshold(), 0, false, List.of(), List.of(), null, null, 0,
                    false, 0, 0, List.of(), r.getTotalDeals(), 0L, true, null, false
            );
            GameCommand cmd = bot.decideAction(view, r);
            assertThat(cmd).isInstanceOf(DrawCommand.class);
            assertThat(((DrawCommand) cmd).source())
                    .as("variant %s must draw CLOSED_DECK instead of duplicate 7H", r.getRulesetId())
                    .isEqualTo(DrawSource.CLOSED_DECK);
        }

        // Also test 21-Card Rummy with <3 pures and >=3 pures
        TwentyOneCardRummyRules r21 = new TwentyOneCardRummyRules();
        List<CardInstance> hand21ThreePures = List.of(
                new CardInstance("6H_1", Card.of(Suit.HEARTS, Rank.SIX), 1),
                new CardInstance("7H_1", Card.of(Suit.HEARTS, Rank.SEVEN), 1),
                new CardInstance("8H_1", Card.of(Suit.HEARTS, Rank.EIGHT), 1),
                card(Suit.CLUBS, Rank.TWO, "p2_1"),
                card(Suit.CLUBS, Rank.THREE, "p2_2"),
                card(Suit.CLUBS, Rank.FOUR, "p2_3"),
                card(Suit.DIAMONDS, Rank.FIVE, "p3_1"),
                card(Suit.DIAMONDS, Rank.SIX, "p3_2"),
                card(Suit.DIAMONDS, Rank.SEVEN, "p3_3"),
                card(Suit.SPADES, Rank.NINE, "s1_1"),
                card(Suit.CLUBS, Rank.NINE, "s1_2"),
                card(Suit.DIAMONDS, Rank.NINE, "s1_3"),
                card(Suit.SPADES, Rank.KING, "u1"),
                card(Suit.DIAMONDS, Rank.QUEEN, "u2"),
                card(Suit.CLUBS, Rank.JACK, "u3"),
                card(Suit.SPADES, Rank.FIVE, "u4"),
                card(Suit.CLUBS, Rank.TEN, "u5"),
                card(Suit.DIAMONDS, Rank.TWO, "u6"),
                card(Suit.SPADES, Rank.THREE, "u7"),
                card(Suit.DIAMONDS, Rank.THREE, "u8"),
                card(Suit.SPADES, Rank.FOUR, "u9")
        );
        BotPlayerAgent bot21 = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView view21 = new PlayerGameView(
                "T21", "G21_DUP", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand21ThreePures, List.of(), duplicateSevenHearts, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand cmd21 = bot21.decideAction(view21, r21);
        assertThat(cmd21).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd21).source()).isEqualTo(DrawSource.CLOSED_DECK);

        // Also test 21-Card Rummy when holding only 1 pure sequence (< 3 required): duplicate 7H must still be rejected
        List<CardInstance> hand21OnePure = List.of(
                new CardInstance("6H_1", Card.of(Suit.HEARTS, Rank.SIX), 1),
                new CardInstance("7H_1", Card.of(Suit.HEARTS, Rank.SEVEN), 1),
                new CardInstance("8H_1", Card.of(Suit.HEARTS, Rank.EIGHT), 1),
                card(Suit.CLUBS, Rank.TWO, "u1"),
                card(Suit.CLUBS, Rank.FIVE, "u2"),
                card(Suit.DIAMONDS, Rank.NINE, "u3"),
                card(Suit.SPADES, Rank.NINE, "u4"),
                card(Suit.CLUBS, Rank.JACK, "u5"),
                card(Suit.SPADES, Rank.KING, "u6"),
                card(Suit.DIAMONDS, Rank.QUEEN, "u7"),
                card(Suit.CLUBS, Rank.TEN, "u8"),
                card(Suit.SPADES, Rank.FIVE, "u9"),
                card(Suit.DIAMONDS, Rank.TWO, "u10"),
                card(Suit.SPADES, Rank.THREE, "u11"),
                card(Suit.DIAMONDS, Rank.THREE, "u12"),
                card(Suit.SPADES, Rank.FOUR, "u13"),
                card(Suit.CLUBS, Rank.THREE, "u14"),
                card(Suit.DIAMONDS, Rank.KING, "u15"),
                card(Suit.CLUBS, Rank.ACE, "u16"),
                card(Suit.DIAMONDS, Rank.ACE, "u17"),
                card(Suit.SPADES, Rank.TEN, "u18")
        );
        BotPlayerAgent bot21One = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView view21One = new PlayerGameView(
                "T21", "G21_DUP1", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand21OnePure, List.of(), duplicateSevenHearts, null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand cmd21One = bot21One.decideAction(view21One, r21);
        assertThat(cmd21One).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd21One).source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("Bot still picks duplicate open card when it splits a 5-card run into two disjoint Pure Sequences")
    void testAllowsUsefulDuplicateSplittingFiveCardRun() {
        List<CardInstance> hand13 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "4H"),
                card(Suit.HEARTS, Rank.FIVE, "5H"),
                new CardInstance("6H_1", Card.of(Suit.HEARTS, Rank.SIX), 1),
                card(Suit.HEARTS, Rank.SEVEN, "7H"),
                card(Suit.HEARTS, Rank.EIGHT, "8H"),
                card(Suit.SPADES, Rank.NINE, "9S"),
                card(Suit.DIAMONDS, Rank.NINE, "9D"),
                card(Suit.CLUBS, Rank.NINE, "9C"),
                card(Suit.SPADES, Rank.KING, "KS"),
                card(Suit.DIAMONDS, Rank.QUEEN, "QD"),
                card(Suit.CLUBS, Rank.TEN, "10C"),
                card(Suit.DIAMONDS, Rank.FOUR, "4D"),
                card(Suit.CLUBS, Rank.THREE, "3C")
        );
        CardInstance splitSixHearts = new CardInstance("6H_2", Card.of(Suit.HEARTS, Rank.SIX), 2);
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Aarav", BotDifficulty.HARD, neverHesitates());
        PlayerGameView view = new PlayerGameView(
                "T1", "G_SPLIT", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand13, List.of(), splitSixHearts, null, 60,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );
        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd).source()).isEqualTo(DrawSource.DISCARD_PILE);
    }

    @Test
    @DisplayName("Bot never picks unmelded low open card merely to swap out high deadwood across 13-card and 21-card")
    void testRejectsUnmeldedLowCardPointSwapInAllModes() {
        // 13-card: 2 pure sequences + 1 4-card set (10 melded) + 3 unmelded {K♠(10), 4♦(4), 6♣(6)} -> 20 pts.
        // Open 2♣ (2 pts) does NOT form any meld; discarding K♠ leaves 2 unmelded (1-away) with gain = 8.
        List<CardInstance> hand13 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "p1_1"),
                card(Suit.HEARTS, Rank.FIVE, "p1_2"),
                card(Suit.HEARTS, Rank.SIX, "p1_3"),
                card(Suit.CLUBS, Rank.EIGHT, "p2_1"),
                card(Suit.CLUBS, Rank.NINE, "p2_2"),
                card(Suit.CLUBS, Rank.TEN, "p2_3"),
                card(Suit.SPADES, Rank.JACK, "s1_1"),
                card(Suit.HEARTS, Rank.JACK, "s1_2"),
                card(Suit.DIAMONDS, Rank.JACK, "s1_3"),
                card(Suit.CLUBS, Rank.JACK, "s1_4"),
                card(Suit.SPADES, Rank.KING, "KS_DEAD"),
                card(Suit.DIAMONDS, Rank.FOUR, "4D_DEAD"),
                card(Suit.SPADES, Rank.SIX, "6S_DEAD")
        );
        CardInstance unmeldedTwoClubs = card(Suit.CLUBS, Rank.TWO, "OPEN_2C");
        List<PlayerGameView.OpponentView> hotOpp = List.of(
                new PlayerGameView.OpponentView("OPP_NEXT", "Rival", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );

        // Even under 1-away, Pool 101 tight-buffer mitigationUrgent, AND hot-opponent denialCandidate,
        // completely unmelded 2♣ must be rejected!
        BotPlayerAgent poolBot = new BotPlayerAgent("BOT_1", "Rohan", BotDifficulty.HARD, neverHesitates());
        poolBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.THREE));
        poolBot.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.FOUR));
        PlayerGameView poolUrgentView = new PlayerGameView(
                "T1", "G_POOL_UNMELDED", "BOT_1", GameStatus.IN_PROGRESS, 6L,
                hand13, hotOpp, unmeldedTwoClubs, null, 6,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(unmeldedTwoClubs), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POOL_101", 2, 101, 70, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand poolCmd = poolBot.decideAction(poolUrgentView, new Pool101Rules());
        assertThat(poolCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) poolCmd).source()).isEqualTo(DrawSource.CLOSED_DECK);

        // 21-card: 3 pure sequences + 2 sets (15 melded) + 6 unmelded {K♠(10), 4♦, 6♠, 8♣, 3♦, 5♥}
        // Open 2♣ does NOT join any meld -> even at 1-away / gain=8 / denialCandidate, bot must draw CLOSED_DECK.
        TwentyOneCardRummyRules r21 = new TwentyOneCardRummyRules();
        List<CardInstance> hand21 = List.of(
                card(Suit.HEARTS, Rank.FOUR, "p1_1"),
                card(Suit.HEARTS, Rank.FIVE, "p1_2"),
                card(Suit.HEARTS, Rank.SIX, "p1_3"),
                card(Suit.CLUBS, Rank.EIGHT, "p2_1"),
                card(Suit.CLUBS, Rank.NINE, "p2_2"),
                card(Suit.CLUBS, Rank.TEN, "p2_3"),
                card(Suit.DIAMONDS, Rank.SEVEN, "p3_1"),
                card(Suit.DIAMONDS, Rank.EIGHT, "p3_2"),
                card(Suit.DIAMONDS, Rank.NINE, "p3_3"),
                card(Suit.SPADES, Rank.JACK, "s1_1"),
                card(Suit.HEARTS, Rank.JACK, "s1_2"),
                card(Suit.DIAMONDS, Rank.JACK, "s1_3"),
                card(Suit.SPADES, Rank.QUEEN, "s2_1"),
                card(Suit.HEARTS, Rank.QUEEN, "s2_2"),
                card(Suit.DIAMONDS, Rank.QUEEN, "s2_3"),
                card(Suit.SPADES, Rank.KING, "KS_21"),
                card(Suit.DIAMONDS, Rank.FOUR, "4D_21"),
                card(Suit.SPADES, Rank.SIX, "6S_21"),
                card(Suit.CLUBS, Rank.FIVE, "5C_21"),
                card(Suit.DIAMONDS, Rank.THREE, "3D_21"),
                card(Suit.HEARTS, Rank.TWO, "2H_21")
        );
        BotPlayerAgent bot21 = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        bot21.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.THREE));
        bot21.recordOpponentPick("OPP_NEXT", Card.of(Suit.CLUBS, Rank.FOUR));
        PlayerGameView view21 = new PlayerGameView(
                "T21", "G21_UNMELDED", "BOT_1", GameStatus.IN_PROGRESS, 6L,
                hand21, hotOpp, unmeldedTwoClubs, null, 7,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(unmeldedTwoClubs), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );
        GameCommand cmd21 = bot21.decideAction(view21, r21);
        assertThat(cmd21).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) cmd21).source()).isEqualTo(DrawSource.CLOSED_DECK);
    }

    @Test
    @DisplayName("21-Card bot declines redundant pure extension while needing more pures, but picks genuine new pure/Tunnela")
    void testTwentyOneCardPureSequenceCreationVsRedundantExtension() {
        TwentyOneCardRummyRules r21 = new TwentyOneCardRummyRules();
        // Hand has only 1 pure sequence [6♥,7♥,8♥] + 18 unmelded/other cards (still needs 2 more pures)
        List<CardInstance> hand21 = List.of(
                card(Suit.HEARTS, Rank.SIX, "p1_1"),
                card(Suit.HEARTS, Rank.SEVEN, "p1_2"),
                card(Suit.HEARTS, Rank.EIGHT, "p1_3"),
                card(Suit.CLUBS, Rank.TWO, "c2"),
                card(Suit.CLUBS, Rank.THREE, "c3"),
                new CardInstance("8S_1", Card.of(Suit.SPADES, Rank.EIGHT), 1),
                new CardInstance("8S_2", Card.of(Suit.SPADES, Rank.EIGHT), 2),
                card(Suit.DIAMONDS, Rank.KING, "u1"),
                card(Suit.SPADES, Rank.QUEEN, "u2"),
                card(Suit.DIAMONDS, Rank.JACK, "u3"),
                card(Suit.SPADES, Rank.FIVE, "u4"),
                card(Suit.CLUBS, Rank.NINE, "u5"),
                card(Suit.DIAMONDS, Rank.THREE, "u6"),
                card(Suit.SPADES, Rank.FOUR, "u7"),
                card(Suit.DIAMONDS, Rank.FIVE, "u8"),
                card(Suit.SPADES, Rank.TEN, "u9"),
                card(Suit.DIAMONDS, Rank.NINE, "u10"),
                card(Suit.CLUBS, Rank.SEVEN, "u11"),
                card(Suit.DIAMONDS, Rank.TWO, "u12"),
                card(Suit.SPADES, Rank.TWO, "u13"),
                card(Suit.HEARTS, Rank.ACE, "u14")
        );

        // 1. Extending existing [6♥,7♥,8♥] with 9♥ does NOT add a 2nd pure sequence -> CLOSED_DECK
        BotPlayerAgent botExt = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView extView = new PlayerGameView(
                "T21", "G21_EXT", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand21, List.of(), card(Suit.HEARTS, Rank.NINE, "9H_OPEN"), null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );
        GameCommand extCmd = botExt.decideAction(extView, r21);
        assertThat(extCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) extCmd).source()).isEqualTo(DrawSource.CLOSED_DECK);

        // 2. Completing a NEW 2nd pure sequence [2♣,3♣,4♣] with 4♣ -> DISCARD_PILE
        BotPlayerAgent botNewPure = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView newPureView = new PlayerGameView(
                "T21", "G21_NEWPURE", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand21, List.of(), card(Suit.CLUBS, Rank.FOUR, "4C_OPEN"), null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );
        GameCommand newPureCmd = botNewPure.decideAction(newPureView, r21);
        assertThat(newPureCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) newPureCmd).source()).isEqualTo(DrawSource.DISCARD_PILE);

        // 3. Completing a Tunnela [8♠,8♠,8♠] with 8♠(d3) -> DISCARD_PILE
        BotPlayerAgent botTunnela = new BotPlayerAgent("BOT_1", "Vikram", BotDifficulty.HARD, neverHesitates());
        PlayerGameView tunnelaView = new PlayerGameView(
                "T21", "G21_TUN", "BOT_1", GameStatus.IN_PROGRESS, 2L,
                hand21, List.of(), new CardInstance("8S_3", Card.of(Suit.SPADES, Rank.EIGHT), 3), null, 80,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true
        );
        GameCommand tunCmd = botTunnela.decideAction(tunnelaView, r21);
        assertThat(tunCmd).isInstanceOf(DrawCommand.class);
        assertThat(((DrawCommand) tunCmd).source()).isEqualTo(DrawSource.DISCARD_PILE);
    }

    @Test
    @DisplayName("Bots never pick an open card and immediately discard an equivalent card across all variants")
    void testBotsNeverLoopSameOpenCardAcrossSimulatedVariants() throws Exception {
        GameEngine engine = new GameEngine(() -> 0L, 0);
        List<RummyRules> variants = List.of(
                new PointsRummyRules(),
                new Pool101Rules(),
                new DealsRummyRules("DEALS_2", 2),
                new TwentyOneCardRummyRules()
        );

        for (RummyRules variant : variants) {
            boolean is21 = variant.getRequiredPureSequences() >= 3;
            int deals = is21 ? 8 : 20;
            int maxActions = is21 ? 600 : 400;

            for (int g = 0; g < deals; g++) {
                BotPlayerAgent b1 = new BotPlayerAgent("B1", "Aarav", BotDifficulty.HARD, new java.util.Random(100L + g));
                BotPlayerAgent b2 = new BotPlayerAgent("B2", "Rohan", BotDifficulty.HARD, new java.util.Random(200L + g));
                java.util.Map<String, BotPlayerAgent> bots = java.util.Map.of("B1", b1, "B2", b2);

                java.security.SecureRandom shuffle = java.security.SecureRandom.getInstance("SHA1PRNG");
                shuffle.setSeed(300L + g);
                GameState state = new GameState("INV_" + variant.getRulesetId() + "_" + g, "T_INV",
                        variant.getRulesetId(), variant.getRulesetVersion(), List.of(),
                        Deck.createMultiPackDeck(variant.getDeckCount(), variant.getPrintedJokersPerDeck(), shuffle));
                Instant now = Instant.now();

                engine.process(state, new JoinCommand("j1", state.getGameId(), "B1", "B1", 0, true, now), variant);
                engine.process(state, new JoinCommand("j2", state.getGameId(), "B2", "B2", 1, true, now), variant);
                engine.process(state, new ReadyCommand("r1", state.getGameId(), "B1", now), variant);
                engine.process(state, new ReadyCommand("r2", state.getGameId(), "B2", now), variant);
                engine.process(state, new StartGameCommand("s", state.getGameId(), "B1", now), variant);

                Card pickedOpenCard = null;
                String pickedBy = null;
                int actions = 0;
                while (state.getStatus() == GameStatus.IN_PROGRESS && actions < maxActions) {
                    String activeId = state.getTurnState().getCurrentPlayerId();
                    CardInstance topBefore = state.topDiscard();
                    GameCommand cmd = bots.get(activeId).decideAction(PlayerGameView.from(state, activeId), variant);
                    EngineResult res = engine.process(state, cmd, variant);
                    assertThat(res.isSuccess()).as("variant %s deal %d cmd %s", variant.getRulesetId(), g, cmd).isTrue();

                    if (cmd instanceof DrawCommand drawCmd) {
                        if (drawCmd.source() == DrawSource.DISCARD_PILE && topBefore != null && !topBefore.isPrintedJoker()) {
                            pickedOpenCard = topBefore.getCard();
                            pickedBy = activeId;
                        } else {
                            pickedOpenCard = null;
                            pickedBy = null;
                        }
                    } else if (cmd instanceof DiscardCommand discardCmd) {
                        if (activeId.equals(pickedBy) && pickedOpenCard != null) {
                            CardInstance discarded = state.topDiscard();
                            assertThat(discarded).isNotNull();
                            assertThat(discarded.getCard())
                                    .as("variant %s deal %d: bot picked open %s and immediately discarded %s",
                                            variant.getRulesetId(), g, pickedOpenCard, discarded.getCard())
                                    .isNotEqualTo(pickedOpenCard);
                        }
                        pickedOpenCard = null;
                        pickedBy = null;
                    } else {
                        pickedOpenCard = null;
                        pickedBy = null;
                    }
                    actions++;
                }
            }
        }
    }

    @Test
    @DisplayName("UnseenDeck subtracts opponent-held open picks and face-up cutJoker")
    void testUnseenDeckSubtractsOpponentPicksAndCutJoker() {
        Card cut = Card.of(Suit.CLUBS, Rank.SEVEN);
        Card picked = Card.of(Suit.HEARTS, Rank.FIVE);
        List<CardInstance> hand = List.of(card(Suit.SPADES, Rank.TWO, "H1"));

        BotInference.UnseenDeck withoutExtras = BotInference.UnseenDeck.from(hand, List.of(), cut, 2, 1);
        assertThat(withoutExtras.unseenCopies(Suit.CLUBS, Rank.SEVEN)).isEqualTo(1);
        assertThat(withoutExtras.unseenCopies(Suit.HEARTS, Rank.FIVE)).isEqualTo(2);

        BotInference.UnseenDeck withPick = BotInference.UnseenDeck.from(hand, List.of(), List.of(picked), cut, 2, 1);
        assertThat(withPick.unseenCopies(Suit.HEARTS, Rank.FIVE)).isEqualTo(1);
    }

    @Test
    @DisplayName("oneDrawExpectationBonus rewards live sequence extension outs when unmeldedCount is 1")
    void testOneCardLeftoverMeldExtensionOuts() {
        Card cut = Card.of(Suit.CLUBS, Rank.TWO);
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "h4"),
                card(Suit.HEARTS, Rank.FIVE, "h5"),
                card(Suit.HEARTS, Rank.SIX, "h6"),
                card(Suit.SPADES, Rank.NINE, "s9"),
                card(Suit.SPADES, Rank.TEN, "s10"),
                card(Suit.SPADES, Rank.JACK, "s11"),
                card(Suit.DIAMONDS, Rank.KING, "dK")
        );
        HandSolver solver = new HandSolver(hand, cut);
        HandSolver.Solution sol = solver.solve(solver.fullMask());
        assertThat(sol.hasPure()).isTrue();
        assertThat(sol.hasTwoSequences()).isTrue();
        assertThat(sol.unmeldedCount()).isEqualTo(1);

        List<com.rummy.engine.rules.CardGroup> groups = solver.bestGroups(solver.fullMask());
        BotInference.UnseenDeck deck = BotInference.UnseenDeck.from(hand, List.of(), cut, 2, 1);
        double bonus = BotInference.oneDrawExpectationBonus(
                sol, solver.cardsInMask(sol.freeMask()), groups, deck, cut);
        assertThat(bonus).isNegative();
    }

    @Test
    @DisplayName("Stale discard safety is invalidated when opponent later picks an adjacent card")
    void testStaleDiscardSafetyInvalidatedByNewerAdjacentPick() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "ProBot", BotDifficulty.HARD, neverHesitates());
        // Turn 1: Opponent throws 10♠ (looks safe initially)
        bot.recordOpponentDiscard("OPP_1", Card.of(Suit.SPADES, Rank.TEN));
        // Turn 4: Opponent picks 8♠ from open pile — now 10♠ is HOT again (gap 2, danger 50; NOT halved to 25!)
        bot.recordOpponentPick("OPP_1", Card.of(Suit.SPADES, Rank.EIGHT));

        // 3 pure sequences + 1 set (12 cards) + two loose deadwood cards: 10♠ (HOT) vs 2♣ (SAFE)
        List<CardInstance> hand = List.of(
                card(Suit.HEARTS, Rank.FOUR, "h4"), card(Suit.HEARTS, Rank.FIVE, "h5"), card(Suit.HEARTS, Rank.SIX, "h6"),
                card(Suit.DIAMONDS, Rank.FOUR, "d4"), card(Suit.DIAMONDS, Rank.FIVE, "d5"), card(Suit.DIAMONDS, Rank.SIX, "d6"),
                card(Suit.CLUBS, Rank.JACK, "cJ"), card(Suit.CLUBS, Rank.QUEEN, "cQ"), card(Suit.CLUBS, Rank.KING, "cK"),
                card(Suit.HEARTS, Rank.NINE, "h9"), card(Suit.DIAMONDS, Rank.NINE, "d9"), card(Suit.CLUBS, Rank.NINE, "c9"),
                card(Suit.SPADES, Rank.TEN, "10S_HOT"),
                card(Suit.CLUBS, Rank.TWO, "2C_SAFE")
        );
        PlayerGameView.OpponentView opp = new PlayerGameView.OpponentView(
                "OPP_1", "Opp", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null);
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                hand, List.of(opp), null, card(Suit.CLUBS, Rank.ACE, "J_CUT"), 70,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, "10S_HOT", false
        );

        // With stale bug (halved danger=25): discard 10S costs -10 + 7.5 - 0.25 = -2.75 < 2C (-2.0) -> feeds 10S!
        // With fix (full danger=50): discard 10S costs -10 + 15.0 = +5.0 > 2C (-2.0) -> safely discards 2C!
        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isEqualTo("2C_SAFE");
    }

    @Test
    @DisplayName("Pre-pure connector score protects natural card next to same-suit wild joker rank")
    void testPrePureConnectorProtectsNaturalSuitWildCard() {
        Card cut = Card.of(Suit.CLUBS, Rank.SEVEN);
        CardInstance sixHearts = card(Suit.HEARTS, Rank.SIX, "6H");
        CardInstance sevenHearts = card(Suit.HEARTS, Rank.SEVEN, "7H_WILD");
        List<CardInstance> pool = List.of(sixHearts, sevenHearts);

        int withoutWild = HandEvaluator.calculateConnectorScore(
                sixHearts, pool, pool, List.of(), cut, List.of(), 2, false, false);
        int withWild = HandEvaluator.calculateConnectorScore(
                sixHearts, pool, pool, List.of(), cut, List.of(), 2, false, true);

        assertThat(withoutWild).isZero();
        assertThat(withWild).isGreaterThanOrEqualTo(10);
    }

    @Test
    @DisplayName("neighborhoodSafetyBonus rates dead-neighbor edge cards safer than wide-open middle cards")
    void testNeighborhoodSafetyBonusPrefersDeadCards() {
        Card cut = Card.of(Suit.CLUBS, Rank.ACE);
        CardInstance middleHot = card(Suit.HEARTS, Rank.SEVEN, "7H");
        CardInstance edgeDead = card(Suit.SPADES, Rank.KING, "KS");
        List<CardInstance> discards = List.of(
                card(Suit.SPADES, Rank.QUEEN, "q1"), card(Suit.SPADES, Rank.QUEEN, "q2"),
                card(Suit.SPADES, Rank.JACK, "j1"), card(Suit.SPADES, Rank.JACK, "j2"),
                card(Suit.SPADES, Rank.ACE, "a1"), card(Suit.SPADES, Rank.ACE, "a2"),
                card(Suit.HEARTS, Rank.KING, "hk1"), card(Suit.HEARTS, Rank.KING, "hk2"),
                card(Suit.DIAMONDS, Rank.KING, "dk1"), card(Suit.DIAMONDS, Rank.KING, "dk2"),
                card(Suit.CLUBS, Rank.KING, "ck1"), card(Suit.CLUBS, Rank.KING, "ck2")
        );
        BotInference.UnseenDeck deck = BotInference.UnseenDeck.from(List.of(), discards, cut, 2, 1);

        double hotScore = BotInference.neighborhoodSafetyBonus(middleHot, deck, cut);
        double deadScore = BotInference.neighborhoodSafetyBonus(edgeDead, deck, cut);
        assertThat(deadScore).isGreaterThan(hotScore);
    }

    @Test
    @DisplayName("heatmapDanger ignores non-next players when ignoreNonNext=true while protecting against next clockwise player")
    void testHeatmapDangerIgnoresNonNextOpponents() {
        CardInstance candidate = card(Suit.HEARTS, Rank.SIX, "6H");
        java.util.Map<String, java.util.Set<Card>> picksByPlayer = java.util.Map.of(
                "FAR_OPP", java.util.Set.of(Card.of(Suit.HEARTS, Rank.SEVEN), Card.of(Suit.HEARTS, Rank.FIVE)),
                "NEXT_OPP", java.util.Set.of(Card.of(Suit.CLUBS, Rank.TEN))
        );

        int legacyDanger = BotInference.heatmapDanger(candidate, picksByPlayer, "NEXT_OPP", false);
        int downstreamOnlyDanger = BotInference.heatmapDanger(candidate, picksByPlayer, "NEXT_OPP", true);
        assertThat(legacyDanger).isGreaterThan(0);
        assertThat(downstreamOnlyDanger).isZero();

        CardInstance hotForNext = card(Suit.CLUBS, Rank.JACK, "JC");
        assertThat(BotInference.heatmapDanger(hotForNext, picksByPlayer, "NEXT_OPP", true)).isEqualTo(100);
    }

    @Test
    @DisplayName("HARD bot refuses to break its completed 2nd sequence just to avoid feeding an adjacent deadwood card")
    void testDangerDoesNotBreakSecondSequenceOrCompletedSet() {
        BotPlayerAgent bot = new BotPlayerAgent("B1", "Arjun", BotDifficulty.HARD, neverHesitates());
        // Simulate hot next clockwise opponent who picked 7H + 8H (making 6H danger = 120 -> dangerAdj = +36!)
        bot.recordOpponentPick("NEXT", Card.of(Suit.HEARTS, Rank.SEVEN));
        bot.recordOpponentPick("NEXT", Card.of(Suit.HEARTS, Rank.EIGHT));

        List<CardInstance> hand = List.of(
                // Pure sequence (3 cards)
                card(Suit.CLUBS, Rank.TWO, "2C"),
                card(Suit.CLUBS, Rank.THREE, "3C"),
                card(Suit.CLUBS, Rank.FOUR, "4C"),
                // Completed 2nd sequence (3 low cards - must NOT be broken even when 6H_DEAD is hot!)
                card(Suit.SPADES, Rank.TWO, "2S"),
                card(Suit.SPADES, Rank.THREE, "3S"),
                card(Suit.SPADES, Rank.FOUR, "4S"),
                // Completed set (3 cards - must NOT be broken!)
                card(Suit.HEARTS, Rank.NINE, "9H"),
                card(Suit.CLUBS, Rank.NINE, "9C"),
                card(Suit.DIAMONDS, Rank.NINE, "9D"),
                // Two incomplete pairs + hot deadwood (non-winning 14-card hand)
                card(Suit.DIAMONDS, Rank.QUEEN, "QD"),
                card(Suit.CLUBS, Rank.QUEEN, "QC"),
                card(Suit.DIAMONDS, Rank.FOUR, "4D"),
                card(Suit.DIAMONDS, Rank.FIVE, "5D"),
                card(Suit.HEARTS, Rank.SIX, "6H_DEAD")
        );

        PlayerGameView.OpponentView opp = new PlayerGameView.OpponentView(
                "NEXT", "Ravi", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null);
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "B1", GameStatus.IN_PROGRESS, 1L,
                hand, List.of(opp), null, card(Suit.DIAMONDS, Rank.KING, "J_CUT"), 70,
                "B1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, "6H_DEAD", false
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        String discardedId = ((DiscardCommand) cmd).cardInstanceId();
        assertThat(discardedId).isNotIn("2C", "3C", "4C", "2S", "3S", "4S", "9H", "9C", "9D");
    }

    @Test
    @DisplayName("Deals Rummy final-deal small lead without pure sequence sheds high deadwood aggressively")
    void testDealsFinalRoundSmallLeadWithoutPureShedsHighDeadwood() {
        DealsRummyRules deals2 = new DealsRummyRules("DEALS_2", 2);
        // No pure sequence, total points = 70 (< 80 cap); leading 180 vs 135 (+45 <= 80).
        List<CardInstance> hand = List.of(
                card(Suit.SPADES, Rank.ACE, "AS_W"),
                card(Suit.HEARTS, Rank.ACE, "AH_W"),
                card(Suit.DIAMONDS, Rank.ACE, "AD_W"),
                card(Suit.CLUBS, Rank.TWO, "2C"),
                card(Suit.CLUBS, Rank.FIVE, "5C"),
                card(Suit.CLUBS, Rank.EIGHT, "8C"),
                card(Suit.DIAMONDS, Rank.THREE, "3D"),
                card(Suit.DIAMONDS, Rank.SIX, "6D"),
                card(Suit.DIAMONDS, Rank.NINE, "9D"),
                card(Suit.HEARTS, Rank.FOUR, "4H"),
                card(Suit.HEARTS, Rank.SEVEN, "7H"),
                card(Suit.SPADES, Rank.SIX, "6S"),
                card(Suit.SPADES, Rank.KING, "KS_HIGH"),
                card(Suit.CLUBS, Rank.THREE, "3C_LOW")
        );
        List<PlayerGameView.OpponentView> leadOpp = List.of(
                new PlayerGameView.OpponentView("OPP", "Opp", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 135L, null)
        );
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView view = new PlayerGameView(
                "T1", "G_DEALS", "BOT_1", GameStatus.IN_PROGRESS, 4L,
                hand, leadOpp, null, card(Suit.CLUBS, Rank.ACE, "CUT_A"), 60,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "DEALS_2", 2, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 2, 180L, true, null, false
        );

        GameCommand cmd = bot.decideAction(view, deals2);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isEqualTo("KS_HIGH");
    }

    @Test
    @DisplayName("Close-call lookahead resolves tied discard candidates cleanly including Ace-high wrap neighbors")
    void testCloseCallLookaheadHandlesAceHighWrap() {
        List<CardInstance> hand = List.of(
                // Pure sequence
                card(Suit.CLUBS, Rank.TWO, "2C"),
                card(Suit.CLUBS, Rank.THREE, "3C"),
                card(Suit.CLUBS, Rank.FOUR, "4C"),
                // 2nd sequence
                card(Suit.SPADES, Rank.FOUR, "4S"),
                card(Suit.SPADES, Rank.FIVE, "5S"),
                card(Suit.SPADES, Rank.SIX, "6S"),
                // Completed set
                card(Suit.HEARTS, Rank.EIGHT, "8H"),
                card(Suit.DIAMONDS, Rank.EIGHT, "8D"),
                card(Suit.CLUBS, Rank.EIGHT, "8C"),
                // Ace-high Q-K pair (live Aces) vs isolated deadwood pair candidates
                card(Suit.HEARTS, Rank.QUEEN, "QH"),
                card(Suit.HEARTS, Rank.KING, "KH"),
                card(Suit.DIAMONDS, Rank.JACK, "JD"),
                card(Suit.DIAMONDS, Rank.QUEEN, "QD"),
                card(Suit.CLUBS, Rank.KING, "KC")
        );
        // Make J-Q-K-A around Diamonds dead so H Q-K (live Ace wrap) is strictly better to keep
        List<CardInstance> discards = List.of(
                card(Suit.DIAMONDS, Rank.TEN, "dt1"), card(Suit.DIAMONDS, Rank.TEN, "dt2"),
                card(Suit.DIAMONDS, Rank.KING, "dk1"), card(Suit.DIAMONDS, Rank.KING, "dk2"),
                card(Suit.CLUBS, Rank.JACK, "cj1"), card(Suit.CLUBS, Rank.JACK, "cj2")
        );
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Computer", BotDifficulty.HARD, neverHesitates());
        PlayerGameView view = new PlayerGameView(
                "T1", "G1", "BOT_1", GameStatus.IN_PROGRESS, 3L,
                hand, List.of(), null, card(Suit.SPADES, Rank.NINE, "CUT_9"), 55,
                "BOT_1", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, discards, 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, false, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );

        GameCommand cmd = bot.decideAction(view, rules);
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isNotIn("2C", "3C", "4C", "4S", "5S", "6S", "8H", "8D", "8C");
    }

    @Test
    @DisplayName("HARD bot takes a Turn-3 middle drop at crowded tables (4-6P) with no pure sequence and no joker")
    void testCrowdedTableHardBotMiddleDropsAtTurnFour() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Pro6P", BotDifficulty.HARD, neverHesitates());
        List<CardInstance> deadHand = List.of(
                card(Suit.SPADES, Rank.KING, "ks"), card(Suit.HEARTS, Rank.QUEEN, "qh"),
                card(Suit.DIAMONDS, Rank.JACK, "jd"), card(Suit.CLUBS, Rank.TEN, "tc"),
                card(Suit.SPADES, Rank.NINE, "9s"), card(Suit.HEARTS, Rank.EIGHT, "8h"),
                card(Suit.DIAMONDS, Rank.SEVEN, "7d"), card(Suit.CLUBS, Rank.FIVE, "5c"),
                card(Suit.SPADES, Rank.FOUR, "4s"), card(Suit.HEARTS, Rank.THREE, "3h"),
                card(Suit.DIAMONDS, Rank.TWO, "2d"), card(Suit.CLUBS, Rank.KING, "kc"),
                card(Suit.SPADES, Rank.JACK, "js")
        );
        List<PlayerGameView.OpponentView> fiveOpps = List.of(
                new PlayerGameView.OpponentView("O1", "P1", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O2", "P2", 2, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O3", "P3", 3, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O4", "P4", 4, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O5", "P5", 5, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        PlayerGameView drawView = new PlayerGameView(
                "T1", "G6", "BOT_1", GameStatus.IN_PROGRESS, 10L,
                deadHand, fiveOpps, card(Suit.CLUBS, Rank.TWO, "open"), card(Suit.CLUBS, Rank.SIX, "cut6"), 40,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, null, false
        );

        // Turns 1–2 keep playing; Turn 3 at a crowded 6P table with 0 pure + 0 joker + >40 pts takes middle drop.
        assertThat(bot.decideAction(drawView, rules)).isInstanceOf(DrawCommand.class);
        assertThat(bot.decideAction(drawView, rules)).isInstanceOf(DrawCommand.class);
        assertThat(bot.decideAction(drawView, rules)).isInstanceOf(DropCommand.class);
    }

    @Test
    @DisplayName("HARD bot takes crowded-table Turn-1 drop on bricked 1-joker >=70 pt hand")
    void testCrowdedTableExtendedFirstDropWithSingleJoker() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_1", "Pro6P", BotDifficulty.HARD, neverHesitates());
        // 1 wild joker (6C), 0 pure sequence, 0 consecutive suited pairs, 70+ deadwood pts
        List<CardInstance> hand = List.of(
                card(Suit.CLUBS, Rank.SIX, "6C_WILD"),
                card(Suit.SPADES, Rank.KING, "ks"), card(Suit.HEARTS, Rank.QUEEN, "qh"),
                card(Suit.DIAMONDS, Rank.JACK, "jd"), card(Suit.CLUBS, Rank.TEN, "tc"),
                card(Suit.SPADES, Rank.EIGHT, "8s"), card(Suit.HEARTS, Rank.FIVE, "5h"),
                card(Suit.DIAMONDS, Rank.THREE, "3d"), card(Suit.CLUBS, Rank.ACE, "ac"),
                card(Suit.SPADES, Rank.FIVE, "5s"), card(Suit.HEARTS, Rank.TEN, "th"),
                card(Suit.DIAMONDS, Rank.EIGHT, "8d"), card(Suit.CLUBS, Rank.KING, "kc")
        );
        List<PlayerGameView.OpponentView> fiveOpps = List.of(
                new PlayerGameView.OpponentView("O1", "P1", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O2", "P2", 2, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O3", "P3", 3, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O4", "P4", 4, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O5", "P5", 5, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)
        );
        PlayerGameView drawView = new PlayerGameView(
                "T1", "G6", "BOT_1", GameStatus.IN_PROGRESS, 1L,
                hand, fiveOpps, card(Suit.CLUBS, Rank.TWO, "open"), card(Suit.DIAMONDS, Rank.SIX, "cut6"), 40,
                "BOT_1", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, false, null, false
        );

        assertThat(bot.decideAction(drawView, rules)).isInstanceOf(DropCommand.class);
    }

    @Test
    @DisplayName("21-Card oneDrawExpectationBonus21 detects meld-extension outs and dead traps on 1-card leftover")
    void testTwentyOneCardOneCardLeftoverExtensionOuts() {
        Card cut = Card.of(Suit.CLUBS, Rank.ACE);
        List<com.rummy.engine.rules.CardGroup> melds = List.of(
                com.rummy.engine.rules.CardGroup.of(card(Suit.HEARTS, Rank.FOUR, "h4"), card(Suit.HEARTS, Rank.FIVE, "h5"), card(Suit.HEARTS, Rank.SIX, "h6"))
        );
        BotInference.UnseenDeck liveDeck = BotInference.UnseenDeck.from(List.of(), List.of(), cut, 3, 2);
        TwentyOneCardBotSolver.Evaluation eval1Left = new TwentyOneCardBotSolver.Evaluation(
                10, 1, 1, 3, 0, melds);
        double liveBonus = BotInference.oneDrawExpectationBonus21(eval1Left, List.of(), melds, liveDeck, cut);
        assertThat(liveBonus).isNegative();

        // Exhaust all 3H, 7H, and all 3-deck wild/printed jokers -> dead trap penalty (+8.0)
        List<CardInstance> exhausted = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            exhausted.add(card(Suit.HEARTS, Rank.THREE, "h3_" + i));
            exhausted.add(card(Suit.HEARTS, Rank.SEVEN, "h7_" + i));
            for (Suit s : Suit.values()) exhausted.add(card(s, Rank.ACE, "a_" + s + "_" + i));
        }
        for (int i = 0; i < 6; i++) exhausted.add(new CardInstance("pj_" + i, Card.printedJoker(), 1));
        BotInference.UnseenDeck deadDeck = BotInference.UnseenDeck.from(List.of(), exhausted, cut, 3, 2);
        assertThat(BotInference.oneDrawExpectationBonus21(eval1Left, List.of(), melds, deadDeck, cut)).isEqualTo(8.0);
    }

    @Test
    @DisplayName("21-Card HARD bot refuses to break its completed pure sequence or set just to avoid feeding opponent")
    void testTwentyOneCardDangerDoesNotBreakPureSequenceOrSet() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_21", "Pro21", BotDifficulty.HARD, neverHesitates());
        bot.recordOpponentPick("NEXT", Card.of(Suit.HEARTS, Rank.SEVEN));
        bot.recordOpponentPick("NEXT", Card.of(Suit.HEARTS, Rank.EIGHT));

        List<CardInstance> hand22 = List.of(
                // 3 pure sequences (9 cards)
                card(Suit.CLUBS, Rank.TWO, "2C"), card(Suit.CLUBS, Rank.THREE, "3C"), card(Suit.CLUBS, Rank.FOUR, "4C"),
                card(Suit.SPADES, Rank.TWO, "2S"), card(Suit.SPADES, Rank.THREE, "3S"), card(Suit.SPADES, Rank.FOUR, "4S"),
                card(Suit.DIAMONDS, Rank.TWO, "2D"), card(Suit.DIAMONDS, Rank.THREE, "3D"), card(Suit.DIAMONDS, Rank.FOUR, "4D"),
                // Completed set (3 cards)
                card(Suit.HEARTS, Rank.NINE, "9H"), card(Suit.CLUBS, Rank.NINE, "9C"), card(Suit.DIAMONDS, Rank.NINE, "9D"),
                // Completed set 2 (3 cards)
                card(Suit.SPADES, Rank.JACK, "JS"), card(Suit.HEARTS, Rank.JACK, "JH"), card(Suit.CLUBS, Rank.JACK, "JC"),
                // Completed set 3 (3 cards)
                card(Suit.SPADES, Rank.TEN, "TS"), card(Suit.HEARTS, Rank.TEN, "TH"), card(Suit.DIAMONDS, Rank.TEN, "TD"),
                // Loose non-winning remainder + hot 6H
                card(Suit.DIAMONDS, Rank.QUEEN, "QD"), card(Suit.CLUBS, Rank.QUEEN, "QC"),
                card(Suit.SPADES, Rank.KING, "KS"),
                card(Suit.HEARTS, Rank.SIX, "6H_HOT")
        );
        PlayerGameView.OpponentView nextOpp = new PlayerGameView.OpponentView(
                "NEXT", "Opp", 1, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null);
        PlayerGameView view = new PlayerGameView(
                "T21", "G21", "BOT_21", GameStatus.IN_PROGRESS, 3L,
                hand22, List.of(nextOpp), null, card(Suit.DIAMONDS, Rank.ACE, "CUT_A"), 80,
                "BOT_21", TurnPhase.AWAITING_DISCARD, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, true, "6H_HOT", false
        );

        GameCommand cmd = bot.decideAction(view, new com.rummy.engine.rules.TwentyOneCardRummyRules());
        assertThat(cmd).isInstanceOf(DiscardCommand.class);
        assertThat(((DiscardCommand) cmd).cardInstanceId()).isNotIn(
                "2C", "3C", "4C", "2S", "3S", "4S", "2D", "3D", "4D",
                "9H", "9C", "9D", "JS", "JH", "JC", "TS", "TH", "TD");
    }

    @Test
    @DisplayName("21-Card HARD bot takes Turn-1 drop at crowded 6P table with 0 pure sequences and 0 jokers")
    void testTwentyOneCardCrowdedTurn1FirstDrop() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_21", "Pro21", BotDifficulty.HARD, neverHesitates());
        List<CardInstance> hand21 = List.of(
                card(Suit.SPADES, Rank.TWO, "s2"), card(Suit.SPADES, Rank.FIVE, "s5"), card(Suit.SPADES, Rank.EIGHT, "s8"),
                card(Suit.SPADES, Rank.JACK, "sJ"), card(Suit.SPADES, Rank.KING, "sK"),
                card(Suit.HEARTS, Rank.THREE, "h3"), card(Suit.HEARTS, Rank.SIX, "h6"), card(Suit.HEARTS, Rank.NINE, "h9"),
                card(Suit.HEARTS, Rank.QUEEN, "hQ"), card(Suit.HEARTS, Rank.KING, "hK"),
                card(Suit.DIAMONDS, Rank.TWO, "d2"), card(Suit.DIAMONDS, Rank.FIVE, "d5"), card(Suit.DIAMONDS, Rank.EIGHT, "d8"),
                card(Suit.DIAMONDS, Rank.JACK, "dJ"), card(Suit.DIAMONDS, Rank.KING, "dK"),
                card(Suit.CLUBS, Rank.THREE, "c3"), card(Suit.CLUBS, Rank.SIX, "c6"), card(Suit.CLUBS, Rank.NINE, "c9"),
                card(Suit.CLUBS, Rank.QUEEN, "cQ"), card(Suit.CLUBS, Rank.KING, "cK"),
                card(Suit.SPADES, Rank.FOUR, "s4")
        );
        List<PlayerGameView.OpponentView> fiveOpps = List.of(
                new PlayerGameView.OpponentView("O1", "P1", 1, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O2", "P2", 2, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O3", "P3", 3, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O4", "P4", 4, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null),
                new PlayerGameView.OpponentView("O5", "P5", 5, PlayerStatus.ACTIVE, 21, 0, 0, false, false, List.of(), 0L, null)
        );
        PlayerGameView drawView = new PlayerGameView(
                "T21", "G21", "BOT_21", GameStatus.IN_PROGRESS, 1L,
                hand21, fiveOpps, card(Suit.CLUBS, Rank.TWO, "open"), card(Suit.CLUBS, Rank.SEVEN, "cut7"), 80,
                "BOT_21", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "RUMMY_21", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 1, 0L, false, null, false
        );

        assertThat(bot.decideAction(drawView, new com.rummy.engine.rules.TwentyOneCardRummyRules()))
                .isInstanceOf(DropCommand.class);
    }

    @Test
    @DisplayName("13-Card HARD bot takes heads-up Turn-4 middle drop with 0 pure, 0 jokers, >= 60 pts, and <= 1 connector")
    void testHeadsUpTurn4ZeroJokerMiddleDrop() {
        BotPlayerAgent bot = new BotPlayerAgent("BOT_HU", "ProHU", BotDifficulty.HARD, neverHesitates());
        List<CardInstance> brick13 = List.of(
                card(Suit.SPADES, Rank.TWO, "s2"), card(Suit.SPADES, Rank.FIVE, "s5"), card(Suit.SPADES, Rank.NINE, "s9"),
                card(Suit.SPADES, Rank.KING, "sK"),
                card(Suit.HEARTS, Rank.THREE, "h3"), card(Suit.HEARTS, Rank.SEVEN, "h7"), card(Suit.HEARTS, Rank.QUEEN, "hQ"),
                card(Suit.DIAMONDS, Rank.FOUR, "d4"), card(Suit.DIAMONDS, Rank.EIGHT, "d8"), card(Suit.DIAMONDS, Rank.JACK, "dJ"),
                card(Suit.CLUBS, Rank.THREE, "c3"), card(Suit.CLUBS, Rank.TEN, "cT"), card(Suit.CLUBS, Rank.ACE, "cA")
        );
        PlayerGameView opp = new PlayerGameView(
                "T_HU", "G_HU", "BOT_HU", GameStatus.IN_PROGRESS, 4L,
                brick13,
                List.of(new PlayerGameView.OpponentView("O1", "Pro", 1, PlayerStatus.ACTIVE, 13, 0, 0, false, false, List.of(), 0L, null)),
                card(Suit.CLUBS, Rank.TWO, "open"), card(Suit.CLUBS, Rank.SIX, "cut6"), 80,
                "BOT_HU", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                "POINTS_13", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                false, 0, 0, List.of(), 4, 0L, true, null, false
        );
        // Simulate turns 1..3 so decideAction evaluates Turn 4
        var rules = new com.rummy.engine.rules.PointsRummyRules();
        for (int t = 1; t <= 3; t++) {
            PlayerGameView earlier = new PlayerGameView(
                    "T_HU", "G_HU", "BOT_HU", GameStatus.IN_PROGRESS, t,
                    brick13, opp.opponents(), opp.topDiscard(), opp.cutJoker(), 80,
                    "BOT_HU", TurnPhase.AWAITING_DRAW, Instant.now().plusSeconds(30), true,
                    null, List.of(), 0, PlayerStatus.ACTIVE, List.of(), 0,
                    "POINTS_13", 1, 0, 0, true, List.of(), List.of(), null, null, 0,
                    false, 0, 0, List.of(), t, 0L, true, null, false
            );
            assertThat(bot.decideAction(earlier, rules)).isInstanceOf(DrawCommand.class);
        }
        assertThat(bot.decideAction(opp, rules)).isInstanceOf(DropCommand.class);
    }

    @Test
    @DisplayName("Recency-weighted heatmap danger scores recent opponent pickups higher than stale ones")
    void testHeatmapDangerRecencyWeightsRecentPickHigher() {
        CardInstance candidateNearOld = card(Suit.SPADES, Rank.SIX, "c6s");
        CardInstance candidateNearNew = card(Suit.HEARTS, Rank.SIX, "c6h");
        java.util.Map<String, java.util.Set<Card>> picks = java.util.Map.of("OPP", java.util.Set.of(
                Card.of(Suit.SPADES, Rank.FIVE),
                Card.of(Suit.HEARTS, Rank.FIVE)
        ));
        java.util.Map<String, java.util.Map<Card, Integer>> seqs = java.util.Map.of("OPP", java.util.Map.of(
                Card.of(Suit.SPADES, Rank.FIVE), 1,   // stale (age = 15 >= 12 -> 0.70x)
                Card.of(Suit.HEARTS, Rank.FIVE), 15   // recent (age = 1 <= 4 -> 1.35x)
        ));
        int staleDanger = BotInference.heatmapDangerRecency(candidateNearOld, picks, seqs, 16, "OPP", true);
        int recentDanger = BotInference.heatmapDangerRecency(candidateNearNew, picks, seqs, 16, "OPP", true);
        assertThat(recentDanger).isGreaterThan(staleDanger);
    }
}
