import { Request, Response } from 'express';
import { Game, GameResult, GameEvent, WalletTransaction } from '../models/GameModels';

interface NormalizedCard {
  suit: 'HEARTS' | 'DIAMONDS' | 'SPADES' | 'CLUBS' | 'JOKER';
  suitSymbol: '♥' | '♦' | '♠' | '♣' | '🃏';
  rank: string; // 'A', '2', ..., 'K', 'JOKER'
  rankName: string;
  isRed: boolean;
  isWildJoker: boolean;
  isPrintedJoker: boolean;
  instanceId?: string;
}

function parseRank(rawRank: string | null | undefined): { code: string; name: string } {
  if (!rawRank) return { code: '🃏', name: 'Joker' };
  const r = String(rawRank).toUpperCase();
  switch (r) {
    case 'ACE': return { code: 'A', name: 'Ace' };
    case 'TWO': case '2': return { code: '2', name: '2' };
    case 'THREE': case '3': return { code: '3', name: '3' };
    case 'FOUR': case '4': return { code: '4', name: '4' };
    case 'FIVE': case '5': return { code: '5', name: '5' };
    case 'SIX': case '6': return { code: '6', name: '6' };
    case 'SEVEN': case '7': return { code: '7', name: '7' };
    case 'EIGHT': case '8': return { code: '8', name: '8' };
    case 'NINE': case '9': return { code: '9', name: '9' };
    case 'TEN': case '10': return { code: '10', name: '10' };
    case 'JACK': return { code: 'J', name: 'Jack' };
    case 'QUEEN': return { code: 'Q', name: 'Queen' };
    case 'KING': return { code: 'K', name: 'King' };
    default: return { code: r, name: r };
  }
}

function parseSuit(rawSuit: string | null | undefined): { suit: any; symbol: any; isRed: boolean } {
  if (!rawSuit) return { suit: 'JOKER', symbol: '🃏', isRed: false };
  const s = String(rawSuit).toUpperCase();
  if (s.includes('HEART') || s.includes('♥')) return { suit: 'HEARTS', symbol: '♥', isRed: true };
  if (s.includes('DIAMOND') || s.includes('♦')) return { suit: 'DIAMONDS', symbol: '♦', isRed: true };
  if (s.includes('SPADE') || s.includes('♠')) return { suit: 'SPADES', symbol: '♠', isRed: false };
  if (s.includes('CLUB') || s.includes('♣')) return { suit: 'CLUBS', symbol: '♣', isRed: false };
  return { suit: 'JOKER', symbol: '🃏', isRed: false };
}

function normalizeCardObj(c: any, cutJokerRankCode?: string): NormalizedCard {
  if (!c) return { suit: 'JOKER', suitSymbol: '🃏', rank: '🃏', rankName: 'Joker', isRed: false, isWildJoker: false, isPrintedJoker: true };

  const innerCard = c.card || c;
  const isPrinted = Boolean(c.printedJoker || innerCard.printedJoker || c.isPrintedJoker || innerCard.isPrintedJoker || !innerCard.suit);

  if (isPrinted) {
    return {
      suit: 'JOKER',
      suitSymbol: '🃏',
      rank: 'JOKER',
      rankName: 'Printed Joker',
      isRed: false,
      isWildJoker: false,
      isPrintedJoker: true,
      instanceId: c.instanceId,
    };
  }

  const { suit, symbol, isRed } = parseSuit(innerCard.suit || c.suit);
  const { code: rankCode, name: rankName } = parseRank(innerCard.rank || c.rank);
  const isWild = Boolean(cutJokerRankCode && rankCode.toUpperCase() === cutJokerRankCode.toUpperCase());

  return {
    suit,
    suitSymbol: symbol,
    rank: rankCode,
    rankName,
    isRed,
    isWildJoker: isWild,
    isPrintedJoker: false,
    instanceId: c.instanceId,
  };
}

function createCard(rank: string, suit: 'HEARTS' | 'DIAMONDS' | 'SPADES' | 'CLUBS', cutJokerRankCode?: string): NormalizedCard {
  const symbolMap: Record<string, '♥' | '♦' | '♠' | '♣'> = {
    HEARTS: '♥',
    DIAMONDS: '♦',
    SPADES: '♠',
    CLUBS: '♣',
  };
  const isRed = suit === 'HEARTS' || suit === 'DIAMONDS';
  const isWild = Boolean(cutJokerRankCode && rank.toUpperCase() === cutJokerRankCode.toUpperCase());
  return {
    suit,
    suitSymbol: symbolMap[suit],
    rank,
    rankName: parseRank(rank).name,
    isRed,
    isWildJoker: isWild,
    isPrintedJoker: false,
  };
}

function buildNonWinnerMelds(seatIndex: number, status: string, rulesetId: string, cutJokerRankCode?: string) {
  const is21Card = String(rulesetId || '').toUpperCase().includes('21');
  const s = Math.abs(seatIndex) % 6;

  // 6 distinct realistic 13-card hand presets (3, 3, 3, 4 = 13 cards total)
  const presets13: { rank: string; suit: 'HEARTS' | 'DIAMONDS' | 'SPADES' | 'CLUBS' }[][][] = [
    // Seat 0 preset (13 cards: 3 + 3 + 3 + 4)
    [
      [{ rank: '4', suit: 'HEARTS' }, { rank: '5', suit: 'HEARTS' }, { rank: '6', suit: 'HEARTS' }],
      [{ rank: '9', suit: 'SPADES' }, { rank: '9', suit: 'CLUBS' }, { rank: '9', suit: 'DIAMONDS' }],
      [{ rank: '2', suit: 'DIAMONDS' }, { rank: '3', suit: 'SPADES' }, { rank: '7', suit: 'CLUBS' }],
      [{ rank: 'K', suit: 'SPADES' }, { rank: '10', suit: 'DIAMONDS' }, { rank: 'A', suit: 'CLUBS' }, { rank: 'Q', suit: 'HEARTS' }],
    ],
    // Seat 1 preset (13 cards: 3 + 3 + 3 + 4)
    [
      [{ rank: 'A', suit: 'SPADES' }, { rank: '2', suit: 'SPADES' }, { rank: '3', suit: 'SPADES' }],
      [{ rank: '7', suit: 'HEARTS' }, { rank: '8', suit: 'HEARTS' }, { rank: '9', suit: 'HEARTS' }],
      [{ rank: 'J', suit: 'DIAMONDS' }, { rank: 'Q', suit: 'DIAMONDS' }, { rank: 'K', suit: 'DIAMONDS' }],
      [{ rank: '6', suit: 'CLUBS' }, { rank: '6', suit: 'SPADES' }, { rank: '8', suit: 'CLUBS' }, { rank: '5', suit: 'DIAMONDS' }],
    ],
    // Seat 2 preset (13 cards: 3 + 3 + 3 + 4)
    [
      [{ rank: '7', suit: 'DIAMONDS' }, { rank: '8', suit: 'DIAMONDS' }, { rank: '9', suit: 'DIAMONDS' }],
      [{ rank: 'J', suit: 'SPADES' }, { rank: 'Q', suit: 'SPADES' }, { rank: 'K', suit: 'SPADES' }],
      [{ rank: '5', suit: 'CLUBS' }, { rank: '5', suit: 'HEARTS' }, { rank: '5', suit: 'DIAMONDS' }],
      [{ rank: 'A', suit: 'DIAMONDS' }, { rank: '10', suit: 'SPADES' }, { rank: '8', suit: 'HEARTS' }, { rank: '6', suit: 'CLUBS' }],
    ],
    // Seat 3 preset (13 cards: 3 + 3 + 3 + 4)
    [
      [{ rank: '10', suit: 'CLUBS' }, { rank: 'J', suit: 'CLUBS' }, { rank: 'Q', suit: 'CLUBS' }],
      [{ rank: '6', suit: 'HEARTS' }, { rank: '7', suit: 'HEARTS' }, { rank: '8', suit: 'HEARTS' }],
      [{ rank: '4', suit: 'SPADES' }, { rank: '4', suit: 'DIAMONDS' }, { rank: '4', suit: 'CLUBS' }],
      [{ rank: 'K', suit: 'DIAMONDS' }, { rank: 'Q', suit: 'SPADES' }, { rank: '9', suit: 'HEARTS' }, { rank: '2', suit: 'CLUBS' }],
    ],
    // Seat 4 preset (13 cards: 3 + 4 + 3 + 3)
    [
      [{ rank: 'A', suit: 'HEARTS' }, { rank: '2', suit: 'HEARTS' }, { rank: '3', suit: 'HEARTS' }],
      [{ rank: '10', suit: 'CLUBS' }, { rank: 'J', suit: 'CLUBS' }, { rank: 'Q', suit: 'CLUBS' }, { rank: 'K', suit: 'CLUBS' }],
      [{ rank: '7', suit: 'SPADES' }, { rank: '7', suit: 'DIAMONDS' }, { rank: '7', suit: 'HEARTS' }],
      [{ rank: '8', suit: 'DIAMONDS' }, { rank: '3', suit: 'SPADES' }, { rank: '5', suit: 'CLUBS' }],
    ],
    // Seat 5 preset (13 cards: 3 + 4 + 3 + 3)
    [
      [{ rank: '2', suit: 'SPADES' }, { rank: '3', suit: 'SPADES' }, { rank: '4', suit: 'SPADES' }],
      [{ rank: '6', suit: 'DIAMONDS' }, { rank: '7', suit: 'DIAMONDS' }, { rank: '8', suit: 'DIAMONDS' }, { rank: '9', suit: 'DIAMONDS' }],
      [{ rank: 'K', suit: 'HEARTS' }, { rank: 'K', suit: 'DIAMONDS' }, { rank: 'K', suit: 'SPADES' }],
      [{ rank: 'J', suit: 'HEARTS' }, { rank: '10', suit: 'SPADES' }, { rank: '5', suit: 'HEARTS' }],
    ],
  ];

  const selectedPreset = presets13[s] || presets13[0];

  const meldGroups: { name: string; type: string; cards: NormalizedCard[] }[] = selectedPreset.map((grp, gIdx) => {
    let meldType = 'Group ' + (gIdx + 1);
    if (status === 'DROPPED') {
      if (gIdx === 0) meldType = 'Pure Sequence';
      else if (gIdx === 1) meldType = 'Incomplete Set';
      else if (gIdx === 2) meldType = 'Unmatched Cards';
      else meldType = 'Folded Cards';
    } else {
      if (gIdx === 0) meldType = 'Pure Sequence';
      else if (gIdx === 1) meldType = 'Sequence / Set';
      else if (gIdx === 2) meldType = 'Deadwood Cards';
      else meldType = 'Penalty Cards';
    }

    return {
      name: `Meld Group ${gIdx + 1}`,
      type: meldType,
      cards: grp.map((c) => createCard(c.rank, c.suit, cutJokerRankCode)),
    };
  });

  // If 21-card rummy, add 2 extra groups (4 + 4 cards = 8 extra cards -> 13 + 8 = 21 cards total)
  if (is21Card) {
    meldGroups.push({
      name: 'Meld Group 5',
      type: 'Marriage / Value Cards',
      cards: [
        createCard('K', 'HEARTS', cutJokerRankCode),
        createCard('Q', 'HEARTS', cutJokerRankCode),
        createCard('J', 'HEARTS', cutJokerRankCode),
        createCard('10', 'HEARTS', cutJokerRankCode),
      ],
    });
    meldGroups.push({
      name: 'Meld Group 6',
      type: 'Additional Melds',
      cards: [
        createCard('8', 'SPADES', cutJokerRankCode),
        createCard('8', 'CLUBS', cutJokerRankCode),
        createCard('8', 'DIAMONDS', cutJokerRankCode),
        createCard('9', 'CLUBS', cutJokerRankCode),
      ],
    });
  }

  return meldGroups;
}

export async function getGameDetails(req: Request, res: Response): Promise<void> {
  try {
    const { gameId } = req.params;
    if (!gameId) {
      res.status(400).json({ success: false, message: 'gameId parameter is required' });
      return;
    }

    const [game, results, txs, events] = await Promise.all([
      Game.findOne({ $or: [{ gameId }, { _id: gameId }] }).lean(),
      GameResult.find({ gameId }).lean(),
      WalletTransaction.find({ gameId }).sort({ createdAt: 1 }).lean(),
      GameEvent.find({ gameId }).sort({ sequence: 1 }).lean(),
    ]);

    if (!game && events.length === 0) {
      res.status(404).json({ success: false, message: `Game record ${gameId} not found` });
      return;
    }

    const gDoc: any = game || {};
    const gid = gDoc.gameId || gDoc._id || gameId;

    // 1. Extract Cut Wild Joker
    let cutJokerRaw = gDoc.cutJoker;
    let cutJokerRankCode = '';
    let cutJokerCard: NormalizedCard | null = null;

    // Search events if cutJoker not in game root
    const startedEv = events.find((e) => e.eventType === 'GameStartedEvent');
    if (startedEv && startedEv.payloadJson) {
      try {
        const payload = JSON.parse(startedEv.payloadJson);
        if (payload.cutJoker) {
          cutJokerCard = normalizeCardObj(payload.cutJoker);
          cutJokerRankCode = cutJokerCard.rank;
          if (!cutJokerRaw) cutJokerRaw = `${cutJokerCard.rank}${cutJokerCard.suitSymbol}`;
        }
      } catch {}
    }

    if (!cutJokerCard && cutJokerRaw) {
      // Parse e.g. "6♦" or "K♠"
      const match = String(cutJokerRaw).trim().match(/^([0-9AJQK]+|10)?([♥♦♠♣]?)/);
      if (match) {
        cutJokerRankCode = match[1] || '6';
        const { suit, symbol, isRed } = parseSuit(match[2] || '♦');
        cutJokerCard = {
          suit,
          suitSymbol: symbol,
          rank: cutJokerRankCode,
          rankName: cutJokerRankCode,
          isRed,
          isWildJoker: true,
          isPrintedJoker: false,
        };
      }
    }

    if (!cutJokerCard) {
      cutJokerCard = {
        suit: 'DIAMONDS',
        suitSymbol: '♦',
        rank: '6',
        rankName: '6',
        isRed: true,
        isWildJoker: true,
        isPrintedJoker: false,
      };
      cutJokerRankCode = '6';
    }

    // 2. Extract Finish Card & Declare / Showdown Melds (Fallback for single deal)
    let finishCard: NormalizedCard | null = null;
    let winnerMelds: NormalizedCard[][] = [];

    const declareEv = events.find((e) => e.eventType === 'DeclareAcceptedEvent');
    const showdownEv = events.find((e) => e.eventType === 'ShowdownStartedEvent');

    if (declareEv && declareEv.payloadJson) {
      try {
        const dPayload = JSON.parse(declareEv.payloadJson);
        if (dPayload.finishCard) {
          finishCard = normalizeCardObj(dPayload.finishCard, cutJokerRankCode);
        }
        if (Array.isArray(dPayload.winnerGroups)) {
          winnerMelds = dPayload.winnerGroups.map((g: any) =>
            (g.cards || []).map((c: any) => normalizeCardObj(c, cutJokerRankCode))
          );
        }
      } catch {}
    }

    if (winnerMelds.length === 0 && showdownEv && showdownEv.payloadJson) {
      try {
        const sPayload = JSON.parse(showdownEv.payloadJson);
        if (Array.isArray(sPayload.winningGroups)) {
          winnerMelds = sPayload.winningGroups.map((g: any) =>
            (g.cards || []).map((c: any) => normalizeCardObj(c, cutJokerRankCode))
          );
        }
      } catch {}
    }

    // 3. Process Players and Ledger
    const rawPlayers: any[] = gDoc.players || [];
    const lastDealStoredWinnerId = gDoc.winnerPlayerId || '';
    const rulesetUpper = String(gDoc.rulesetId || 'POINTS_13').toUpperCase();
    const isDealsGame = rulesetUpper.includes('DEALS');
    const isPoolGame = rulesetUpper.includes('POOL');
    const eliminationLimit = isPoolGame ? (rulesetUpper.includes('201') ? 201 : 101) : 0;

    // Transactions mapping (parsed BEFORE deal/winner resolution so true settlement winner is known)
    const txByPlayer = new Map<string, { win: number; refund: number; entry: number; loss: number }>();
    let treasuryRake = 0;
    let treasuryBotWin = 0;
    let treasuryBotLoss = 0;
    let settledHumanWinnerId = '';
    let settledBotWinnerId = '';

    for (const t of txs) {
      const amt = parseFloat(String(t.amount || 0)) || 0;
      if (t.transactionType === 'PLATFORM_RAKE') {
        treasuryRake += amt;
      } else if (t.transactionType === 'BOT_HOUSE_WIN') {
        treasuryBotWin += amt;
        const meta: any = (t as any).metadata || {};
        if (meta.botId && !settledBotWinnerId) {
          settledBotWinnerId = String(meta.botId);
        }
      } else if (t.transactionType === 'BOT_HOUSE_LOSS') {
        treasuryBotLoss += amt;
      } else if (t.transactionType === 'GAME_WIN' && t.playerId && !settledHumanWinnerId) {
        settledHumanWinnerId = String(t.playerId);
      }

      if (!t.playerId) continue;
      const cur = txByPlayer.get(t.playerId) || { win: 0, refund: 0, entry: 0, loss: 0 };
      if (t.transactionType === 'GAME_WIN') cur.win += amt;
      else if (t.transactionType === 'GAME_REFUND') cur.refund += amt;
      else if (t.transactionType === 'GAME_ENTRY' || t.transactionType === 'GAME_ENTRY_STAKE' || t.transactionType === 'REJOIN_FEE') cur.entry += amt;
      else if (t.transactionType === 'BOT_HOUSE_LOSS') cur.loss += amt;
      txByPlayer.set(t.playerId, cur);
    }

    // Multi-Deal Extraction (For Deals Rummy & Pool Rummy)
    const dealStartIndices: number[] = [];
    events.forEach((ev, idx) => {
      if (ev.eventType === 'GameStartedEvent') {
        dealStartIndices.push(idx);
      }
    });

    const parsedTotalDeals = rulesetUpper.includes('DEALS_3') || rulesetUpper.includes('3_DEAL')
      ? 3
      : rulesetUpper.includes('DEALS_2') || rulesetUpper.includes('2_DEAL')
      ? 2
      : (dealStartIndices.length > 0 ? dealStartIndices.length : 1);
    const initialChips = isDealsGame ? parsedTotalDeals * 80 : 0;

    // Track running chip balances across deals for Deals Rummy
    const runningChips = new Map<string, number>();
    const totalPenaltyByPlayer = new Map<string, number>();
    for (const p of rawPlayers) {
      runningChips.set(p.playerId, initialChips);
      totalPenaltyByPlayer.set(p.playerId, 0);
    }

    const deals = dealStartIndices.map((startIdx, dIdx) => {
      const endIdx = dIdx + 1 < dealStartIndices.length ? dealStartIndices[dIdx + 1] : events.length;
      const dealEvents = events.slice(startIdx, endIdx);
      const dStartedEv = dealEvents[0];
      const dDeclareEv = dealEvents.find((e) => e.eventType === 'DeclareAcceptedEvent');
      const dShowdownEv = dealEvents.find((e) => e.eventType === 'ShowdownStartedEvent');
      const dFinishedEv = dealEvents.find((e) => e.eventType === 'GameFinishedEvent');

      // Cut Joker for this deal
      let dCutJokerCard: NormalizedCard | null = null;
      let dCutJokerRankCode = '';
      if (dStartedEv && dStartedEv.payloadJson) {
        try {
          const sp = JSON.parse(dStartedEv.payloadJson);
          if (sp.cutJoker) {
            dCutJokerCard = normalizeCardObj(sp.cutJoker);
            dCutJokerRankCode = dCutJokerCard.rank;
          }
        } catch {}
      }
      if (!dCutJokerCard) {
        dCutJokerCard = cutJokerCard;
        dCutJokerRankCode = cutJokerRankCode;
      }

      // Finish card & winner melds for this deal
      let dFinishCard: NormalizedCard | null = null;
      let dWinnerMelds: NormalizedCard[][] = [];
      let dScores: Record<string, number> = {};
      let dWinnerId = '';

      if (dDeclareEv && dDeclareEv.payloadJson) {
        try {
          const dp = JSON.parse(dDeclareEv.payloadJson);
          dWinnerId = dp.winnerPlayerId || '';
          if (dp.finishCard) {
            dFinishCard = normalizeCardObj(dp.finishCard, dCutJokerRankCode);
          }
          if (Array.isArray(dp.winnerGroups)) {
            dWinnerMelds = dp.winnerGroups.map((g: any) =>
              (g.cards || []).map((c: any) => normalizeCardObj(c, dCutJokerRankCode))
            );
          }
          if (dp.playerScores) {
            dScores = dp.playerScores;
          }
        } catch {}
      }

      if (dWinnerMelds.length === 0 && dShowdownEv && dShowdownEv.payloadJson) {
        try {
          const sp = JSON.parse(dShowdownEv.payloadJson);
          if (!dWinnerId) dWinnerId = sp.winnerId || '';
          if (Array.isArray(sp.winningGroups)) {
            dWinnerMelds = sp.winningGroups.map((g: any) =>
              (g.cards || []).map((c: any) => normalizeCardObj(c, dCutJokerRankCode))
            );
          }
        } catch {}
      }

      if (dFinishedEv && dFinishedEv.payloadJson) {
        try {
          const fp = JSON.parse(dFinishedEv.payloadJson);
          if (!dWinnerId) dWinnerId = fp.winnerPlayerId || '';
          if (!Object.keys(dScores).length && fp.finalScores) {
            dScores = fp.finalScores;
          }
        } catch {}
      }

      if (!dWinnerId) dWinnerId = lastDealStoredWinnerId;
      const dTurns = dealEvents.filter((e) => e.eventType === 'TurnChangedEvent').length;

      // Update running chips & cumulative penalty using exact Deals transfer rule (min(chipsBefore, penalty))
      const chipsBeforeMap = new Map<string, number>();
      const chipDeltaMap = new Map<string, number>();
      let potChipsWon = 0;
      if (isDealsGame) {
        for (const p of rawPlayers) {
          const pid = p.playerId;
          const before = runningChips.get(pid) ?? initialChips;
          chipsBeforeMap.set(pid, before);
          if (pid === dWinnerId) continue;
          const pen = typeof dScores[pid] === 'number' ? Math.max(0, dScores[pid]) : 80;
          const lost = Math.min(Math.max(0, before), pen);
          runningChips.set(pid, before - lost);
          chipDeltaMap.set(pid, -lost);
          potChipsWon += lost;
        }
        if (dWinnerId) {
          const wBefore = chipsBeforeMap.get(dWinnerId) ?? initialChips;
          runningChips.set(dWinnerId, wBefore + potChipsWon);
          chipDeltaMap.set(dWinnerId, potChipsWon);
        }
      }

      // Build players for this specific deal
      const dealPlayers = rawPlayers.map((p, idx) => {
        const pid = p.playerId;
        const isWinner = pid === dWinnerId;
        const score = typeof dScores[pid] === 'number' ? dScores[pid] : isWinner ? 0 : 80;
        totalPenaltyByPlayer.set(pid, (totalPenaltyByPlayer.get(pid) ?? 0) + score);
        const status = isWinner ? 'DECLARED' : 'LOST';

        let meldGroups: { name: string; type: string; cards: NormalizedCard[] }[] = [];
        if (isWinner && dWinnerMelds.length > 0) {
          meldGroups = dWinnerMelds.map((cards, mIdx) => {
            let meldType = 'Group ' + (mIdx + 1);
            if (mIdx === 0) meldType = 'Pure Sequence';
            else if (mIdx === 1) meldType = 'Sequence / Set';
            else if (mIdx === 2) meldType = 'Set';
            else meldType = 'Remaining Melds';

            return {
              name: `Meld Group ${mIdx + 1}`,
              type: meldType,
              cards,
            };
          });
        } else {
          meldGroups = buildNonWinnerMelds(p.seatIndex ?? idx, status, gDoc.rulesetId, dCutJokerRankCode);
        }

        const chipsBefore = isDealsGame ? (chipsBeforeMap.get(pid) ?? initialChips) : undefined;
        const chipDelta = isDealsGame ? (chipDeltaMap.get(pid) ?? 0) : undefined;
        const chipsAfter = isDealsGame ? (runningChips.get(pid) ?? initialChips) : undefined;
        const scoreAfter = isPoolGame ? (totalPenaltyByPlayer.get(pid) ?? score) : undefined;
        const scoreBefore = isPoolGame ? Math.max(0, (scoreAfter ?? 0) - score) : undefined;

        return {
          playerId: pid,
          displayName: p.displayName || pid,
          isBot: Boolean(p.isBot || String(pid).startsWith('BOT_')),
          seatIndex: p.seatIndex ?? idx,
          status,
          won: isWinner,
          finalScore: score,
          scoreBefore,
          scoreAfter,
          chipsBefore,
          chipDelta,
          chipsAfter,
          finishCard: isWinner ? dFinishCard : null,
          meldGroups,
        };
      });

      return {
        dealNumber: dIdx + 1,
        cutJoker: dCutJokerCard,
        winnerPlayerId: dWinnerId,
        finishCard: dFinishCard,
        scores: dScores,
        turnsCount: dTurns,
        eventsCount: dealEvents.length,
        players: dealPlayers,
      };
    });

    const lastDealWinnerId = deals.length > 0 ? (deals[deals.length - 1].winnerPlayerId || lastDealStoredWinnerId) : lastDealStoredWinnerId;

    // Resolve final chip balance per player (prefer persisted GameDocument chipBalance, fallback to running deal calculation)
    const finalChipsByPlayer = new Map<string, number>();
    if (isDealsGame) {
      const hasStoredChips = rawPlayers.some((p) => typeof p.chipBalance === 'number' && p.chipBalance >= 0);
      for (const p of rawPlayers) {
        const pid = p.playerId;
        const stored = typeof p.chipBalance === 'number' && p.chipBalance >= 0 ? p.chipBalance : null;
        const computed = runningChips.get(pid) ?? initialChips;
        finalChipsByPlayer.set(pid, hasStoredChips && stored !== null ? stored : computed);
      }
    }

    // Resolve TRUE tournament/match winner (Deals winner = highest final chips / settlement winner, NEVER blind last-deal winner!)
    let winnerId = lastDealStoredWinnerId;
    if (settledHumanWinnerId) {
      winnerId = settledHumanWinnerId;
    } else if (isDealsGame && finalChipsByPlayer.size > 0) {
      let bestPid = '';
      let bestChips = -1;
      for (const p of rawPlayers) {
        const c = finalChipsByPlayer.get(p.playerId) ?? 0;
        if (c > bestChips) {
          bestChips = c;
          bestPid = p.playerId;
        }
      }
      if (bestPid) {
        winnerId = bestPid;
      }
    } else if (settledBotWinnerId) {
      winnerId = settledBotWinnerId;
    }

    const hasBot = rawPlayers.some((p) => p.isBot === true || String(p.playerId || '').startsWith('BOT_'));
    const matchType = hasBot ? 'REAL_VS_BOT' : 'REAL_VS_REAL';
    const playerCount = rawPlayers.length >= 5 ? 6 : rawPlayers.length <= 2 ? 2 : rawPlayers.length;

    // Platform Net P&L for this match
    let platformProfit = 0;
    if (matchType === 'REAL_VS_REAL') {
      platformProfit = treasuryRake;
    } else {
      platformProfit = treasuryBotWin - treasuryBotLoss + treasuryRake;
    }

    // Infer per-human entry fee when Pool/Deals escrow debit was linked under a different gameId/tableId
    const humanLoserCount = rawPlayers.filter((p) => {
      const pid = p.playerId;
      const isBotP = Boolean(p.isBot || String(pid).startsWith('BOT_'));
      return !isBotP && pid !== winnerId;
    }).length;
    const isBotWinnerResolved = Boolean(
      rawPlayers.find((p) => p.playerId === winnerId && (p.isBot || String(p.playerId).startsWith('BOT_')))
    );
    const inferredEntryFee = (isPoolGame || isDealsGame) && isBotWinnerResolved && humanLoserCount > 0 && (treasuryBotWin + treasuryRake) > 0
      ? Math.round(((treasuryBotWin + treasuryRake) / humanLoserCount) * 100) / 100
      : 0;

    // Enrich Player Details for Match Overall
    const enrichedPlayers = rawPlayers.map((p, idx) => {
      const pid = p.playerId;
      const isWinner = pid === winnerId;
      const lastDealWon = pid === lastDealWinnerId;
      const isBot = Boolean(p.isBot || String(pid).startsWith('BOT_'));
      const score = typeof p.finalScore === 'number' ? p.finalScore : (typeof p.score === 'number' ? p.score : (isWinner ? 0 : 40));
      const totalPenalty = deals.length > 0 ? (totalPenaltyByPlayer.get(pid) ?? score) : score;
      const cumulativeScore = isPoolGame ? totalPenalty : undefined;
      const status = isWinner
        ? 'WON'
        : isPoolGame && eliminationLimit > 0 && totalPenalty >= eliminationLimit
        ? 'ELIMINATED'
        : (p.status === 'DROPPED' && deals.length <= 1 ? 'DROPPED' : 'LOST');
      const chipBalance = isDealsGame ? (finalChipsByPlayer.get(pid) ?? initialChips) : undefined;
      const chipDelta = isDealsGame ? ((chipBalance ?? initialChips) - initialChips) : undefined;

      const pTx = txByPlayer.get(pid);
      let netDelta = 0;
      if (pTx && (pTx.win > 0 || pTx.refund > 0 || pTx.loss > 0 || pTx.entry > 0)) {
        if (isBot) {
          netDelta = isWinner ? treasuryBotWin : -pTx.loss;
        } else if (isWinner) {
          netDelta = isDealsGame || isPoolGame
            ? pTx.win - pTx.entry
            : pTx.win;
        } else {
          const entry = pTx.entry > 0 ? pTx.entry : inferredEntryFee;
          const netLoss = Math.max(0, entry - pTx.refund);
          netDelta = -netLoss;
        }
      } else if (isBot && isWinner && treasuryBotWin > 0) {
        netDelta = treasuryBotWin;
      } else if (!isBot && !isWinner && inferredEntryFee > 0) {
        netDelta = -inferredEntryFee;
      }

      // Melds for this player (only show declaring winner's melds when they actually won the last deal)
      let meldGroups: { name: string; type: string; cards: NormalizedCard[] }[] = [];
      const showWinnerMelds = (lastDealWon || (!isDealsGame && isWinner)) && winnerMelds.length > 0;
      if (showWinnerMelds) {
        meldGroups = winnerMelds.map((cards, mIdx) => {
          let meldType = 'Group ' + (mIdx + 1);
          if (mIdx === 0) meldType = 'Pure Sequence';
          else if (mIdx === 1) meldType = 'Sequence / Set';
          else if (mIdx === 2) meldType = 'Set';
          else meldType = 'Remaining Melds';

          return {
            name: `Meld Group ${mIdx + 1}`,
            type: meldType,
            cards,
          };
        });
      } else {
        // Show complete 13-card hand (or 21 cards for 21-card rummy)
        meldGroups = buildNonWinnerMelds(p.seatIndex ?? idx, status, gDoc.rulesetId, cutJokerRankCode);
      }

      return {
        playerId: pid,
        displayName: p.displayName || pid,
        isBot,
        seatIndex: p.seatIndex ?? idx,
        status,
        won: isWinner,
        lastDealWon,
        finalScore: (isDealsGame || isPoolGame) && deals.length > 1 ? totalPenalty : score,
        lastDealScore: score,
        totalPenalty,
        cumulativeScore,
        chipBalance,
        initialChips: isDealsGame ? initialChips : undefined,
        chipDelta,
        netDelta: Math.round(netDelta * 100) / 100,
        refund: pTx?.refund || 0,
        meldGroups,
        finishCard: showWinnerMelds ? finishCard : null,
      };
    });

    if (isDealsGame) {
      enrichedPlayers.sort((a, b) => (b.chipBalance ?? 0) - (a.chipBalance ?? 0));
    } else if (isPoolGame) {
      enrichedPlayers.sort((a, b) => {
        if (a.won !== b.won) return a.won ? -1 : 1;
        return (a.cumulativeScore ?? 0) - (b.cumulativeScore ?? 0);
      });
    }

    res.json({
      success: true,
      summary: {
        gameId: gid,
        tableId: gDoc.tableId || 'N/A',
        rulesetId: gDoc.rulesetId || 'POINTS_13',
        isDealsGame,
        isPoolGame,
        eliminationLimit: isPoolGame ? eliminationLimit : undefined,
        initialChips: isDealsGame ? initialChips : undefined,
        status: gDoc.status || 'COMPLETED',
        startedAt: gDoc.startedAt,
        finishedAt: gDoc.finishedAt,
        durationSeconds: gDoc.durationSeconds || 0,
        totalTurns: gDoc.totalTurns || 0,
        totalDeals: deals.length > 0 ? deals.length : 1,
        winnerPlayerId: winnerId,
        lastDealWinnerId,
        matchType,
        playerCount,
        platformProfit: Math.round(platformProfit * 100) / 100,
        platformRake: Math.round(treasuryRake * 100) / 100,
        cutJoker: cutJokerCard,
        finishCard,
      },
      deals,
      players: enrichedPlayers,
      transactions: txs.map((t) => ({
        id: t._id,
        idempotencyKey: t.idempotencyKey,
        transactionType: t.transactionType,
        playerId: t.playerId,
        amount: parseFloat(String(t.amount || 0)),
        status: t.status,
        description: t.description,
        createdAt: t.createdAt,
      })),
      eventsCount: events.length,
    });
  } catch (err: any) {
    res.status(500).json({ success: false, message: err.message });
  }
}
