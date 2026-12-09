package com.rummy.gameservice.actor;

import com.rummy.engine.EngineResult;
import com.rummy.engine.command.DeclareCommand;
import com.rummy.engine.command.DropCommand;
import com.rummy.engine.command.ShowdownTimeoutCommand;
import com.rummy.engine.model.Card;
import com.rummy.engine.model.CardInstance;
import com.rummy.engine.model.GameState;
import com.rummy.engine.model.GameStatus;
import com.rummy.engine.model.PlayerState;
import com.rummy.engine.model.PlayerStatus;
import com.rummy.engine.model.Rank;
import com.rummy.engine.model.Suit;
import com.rummy.engine.model.TurnState;
import com.rummy.engine.rules.CardGroup;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class TurnTestSupport {

    private TurnTestSupport() {
    }

    /** Drops {@code playerId}, first handing them the turn (drops are only allowed on your own turn). */
    public static EngineResult dropOnTurn(TableActor actor, String commandId, String playerId) {
        GameState state = actor.getState();
        TurnState turn = state.getTurnState();
        if (turn != null && !turn.getCurrentPlayerId().equals(playerId)) {
            state.setTurnState(TurnState.startTurn(turn.getTurnNumber(), playerId, Instant.now(), 45));
        }
        return actor.processCommand(new DropCommand(commandId, state.getGameId(), playerId, Instant.now()), commandId);
    }

    /**
     * Settles the live 2-player deal so the other active player declares cleanly and {@code loserId}
     * loses with exact 40 deadwood points (used by Pool/Deals progression tests where manual Drop is disabled).
     */
    public static EngineResult loseDealWithFortyPoints(TableActor actor, String loserId) {
        GameState state = actor.getState();
        if (state.getStatus() != GameStatus.IN_PROGRESS) {
            return EngineResult.failure(state, "Game is not in progress");
        }
        PlayerState loser = state.requirePlayer(loserId);
        PlayerState winner = state.getPlayers().stream()
                .filter(p -> p.getStatus() == PlayerStatus.ACTIVE && !p.getPlayerId().equals(loserId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No opponent active for " + loserId));

        replaceHand(winner, List.of());
        replaceHand(loser, List.of());

        List<CardInstance> g1 = List.of(
                card(1, Suit.CLUBS, Rank.SEVEN),
                card(1, Suit.CLUBS, Rank.EIGHT),
                card(1, Suit.CLUBS, Rank.NINE),
                card(1, Suit.CLUBS, Rank.TEN)
        );
        List<CardInstance> g2 = List.of(
                card(1, Suit.DIAMONDS, Rank.SEVEN),
                card(1, Suit.DIAMONDS, Rank.EIGHT),
                card(1, Suit.DIAMONDS, Rank.NINE),
                card(1, Suit.DIAMONDS, Rank.TEN)
        );
        List<CardInstance> g3 = List.of(
                card(1, Suit.CLUBS, Rank.TWO),
                card(1, Suit.CLUBS, Rank.THREE),
                card(1, Suit.CLUBS, Rank.FOUR),
                card(1, Suit.CLUBS, Rank.FIVE),
                card(1, Suit.CLUBS, Rank.SIX)
        );
        CardInstance finishCard = card(1, Suit.DIAMONDS, Rank.JACK);
        List<CardInstance> winnerCards = new ArrayList<>();
        winnerCards.addAll(g1);
        winnerCards.addAll(g2);
        winnerCards.addAll(g3);
        winnerCards.add(finishCard);
        winner.addCards(winnerCards);

        Card cutCard = state.getCutJoker() != null ? state.getCutJoker().getCard() : null;
        Rank jokerRank = cutCard == null ? null : (cutCard.isPrintedJoker() ? Rank.ACE : cutCard.rank());
        List<CardInstance> loserCards = new ArrayList<>();
        if (jokerRank == Rank.FIVE || jokerRank == Rank.SIX) {
            // 3 pure sequences avoiding 5 & 6 + {K♠, Q♥, J♣, 10♦} = exact 40 pts
            loserCards.add(card(2, Suit.SPADES, Rank.SEVEN));
            loserCards.add(card(2, Suit.SPADES, Rank.EIGHT));
            loserCards.add(card(2, Suit.SPADES, Rank.NINE));
            loserCards.add(card(2, Suit.HEARTS, Rank.SEVEN));
            loserCards.add(card(2, Suit.HEARTS, Rank.EIGHT));
            loserCards.add(card(2, Suit.HEARTS, Rank.NINE));
            loserCards.add(card(2, Suit.CLUBS, Rank.TWO));
            loserCards.add(card(2, Suit.CLUBS, Rank.THREE));
            loserCards.add(card(2, Suit.CLUBS, Rank.FOUR));
            loserCards.add(card(2, Suit.SPADES, Rank.KING));
            loserCards.add(card(2, Suit.HEARTS, Rank.QUEEN));
            loserCards.add(card(2, Suit.CLUBS, Rank.JACK));
            loserCards.add(card(2, Suit.DIAMONDS, Rank.TEN));
        } else if (jokerRank == Rank.SEVEN || jokerRank == Rank.EIGHT) {
            // 2 pure sequences avoiding 7 & 8 + {K♠, Q♥, J♣, 10♦} (no Ace so never merges into 2..6) = exact 40 pts
            loserCards.add(card(2, Suit.SPADES, Rank.TWO));
            loserCards.add(card(2, Suit.SPADES, Rank.THREE));
            loserCards.add(card(2, Suit.SPADES, Rank.FOUR));
            loserCards.add(card(2, Suit.SPADES, Rank.FIVE));
            loserCards.add(card(2, Suit.SPADES, Rank.SIX));
            loserCards.add(card(2, Suit.HEARTS, Rank.TWO));
            loserCards.add(card(2, Suit.HEARTS, Rank.THREE));
            loserCards.add(card(2, Suit.HEARTS, Rank.FOUR));
            loserCards.add(card(2, Suit.HEARTS, Rank.FIVE));
            loserCards.add(card(2, Suit.SPADES, Rank.KING));
            loserCards.add(card(2, Suit.HEARTS, Rank.QUEEN));
            loserCards.add(card(2, Suit.CLUBS, Rank.JACK));
            loserCards.add(card(2, Suit.DIAMONDS, Rank.TEN));
        } else if (jokerRank == Rank.FOUR) {
            // 2 pure sequences avoiding 4 + {K♠, Q♥, J♣, A♦} = exact 40 pts
            loserCards.add(card(2, Suit.SPADES, Rank.FIVE));
            loserCards.add(card(2, Suit.SPADES, Rank.SIX));
            loserCards.add(card(2, Suit.SPADES, Rank.SEVEN));
            loserCards.add(card(2, Suit.SPADES, Rank.EIGHT));
            loserCards.add(card(2, Suit.SPADES, Rank.NINE));
            loserCards.add(card(2, Suit.HEARTS, Rank.FIVE));
            loserCards.add(card(2, Suit.HEARTS, Rank.SIX));
            loserCards.add(card(2, Suit.HEARTS, Rank.SEVEN));
            loserCards.add(card(2, Suit.HEARTS, Rank.EIGHT));
            loserCards.add(card(2, Suit.SPADES, Rank.KING));
            loserCards.add(card(2, Suit.HEARTS, Rank.QUEEN));
            loserCards.add(card(2, Suit.CLUBS, Rank.JACK));
            loserCards.add(card(2, Suit.DIAMONDS, Rank.ACE));
        } else {
            // jokerRank not in {4..8}: 2 pure sequences (4..8) + 4 non-joker 10-pt cards = exact 40 pts
            List<Rank> tenPointRanks = List.of(Rank.ACE, Rank.KING, Rank.QUEEN, Rank.JACK, Rank.TEN).stream()
                    .filter(r -> r != jokerRank)
                    .limit(4)
                    .toList();
            Suit[] suits = {Suit.SPADES, Suit.HEARTS, Suit.CLUBS, Suit.DIAMONDS};
            loserCards.add(card(2, Suit.SPADES, Rank.FOUR));
            loserCards.add(card(2, Suit.SPADES, Rank.FIVE));
            loserCards.add(card(2, Suit.SPADES, Rank.SIX));
            loserCards.add(card(2, Suit.SPADES, Rank.SEVEN));
            loserCards.add(card(2, Suit.SPADES, Rank.EIGHT));
            loserCards.add(card(2, Suit.HEARTS, Rank.FOUR));
            loserCards.add(card(2, Suit.HEARTS, Rank.FIVE));
            loserCards.add(card(2, Suit.HEARTS, Rank.SIX));
            loserCards.add(card(2, Suit.HEARTS, Rank.SEVEN));
            for (int i = 0; i < 4; i++) {
                loserCards.add(card(2, suits[i], tenPointRanks.get(i)));
            }
        }
        loser.addCards(loserCards);

        TurnState prevTurn = state.getTurnState();
        int turnNo = prevTurn != null ? prevTurn.getTurnNumber() + 1 : 1;
        state.setTurnState(TurnState.startTurn(turnNo, winner.getPlayerId(), Instant.now(), 45)
                .withCardDrawn(finishCard.getInstanceId(), false));

        List<CardGroup> groups = List.of(CardGroup.of(g1), CardGroup.of(g2), CardGroup.of(g3));
        String declCid = "decl-" + loserId + "-" + UUID.randomUUID();
        EngineResult declRes = actor.processCommand(
                new DeclareCommand(declCid, state.getGameId(), winner.getPlayerId(),
                        finishCard.getInstanceId(), groups, Instant.now()),
                declCid);
        if (!declRes.isSuccess() || state.getStatus() != GameStatus.SHOWDOWN) {
            return declRes;
        }
        String sdCid = "sd-" + loserId + "-" + UUID.randomUUID();
        return actor.processCommand(new ShowdownTimeoutCommand(sdCid, state.getGameId(), Instant.now()), sdCid);
    }

    private static void replaceHand(PlayerState player, List<CardInstance> next) {
        for (CardInstance existing : player.getHandSnapshot()) {
            player.removeCard(existing.getInstanceId());
        }
        player.addCards(next);
    }

    private static CardInstance card(int deck, Suit suit, Rank rank) {
        String id = String.format("D%d_%s_%s", deck, suit.name().substring(0, 1), rank.getSymbol());
        return new CardInstance(id, Card.of(suit, rank), deck);
    }

    public static void startNextDeal(TableActor actor) {
        actor.startNextDeal();
    }

    public static final int MAX_TIE_BREAKER_DEALS = TableActor.MAX_TIE_BREAKER_DEALS;
}
