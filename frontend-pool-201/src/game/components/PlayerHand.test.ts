import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { CardInstance, PlayerGameView, VisualCardGroup } from '../types/game';

const { storeState } = vi.hoisted(() => ({
  storeState: {
    groups: [] as VisualCardGroup[],
    selectedCardIds: [] as string[],
    gameState: null as PlayerGameView | null,
    toggleSelectCard: () => {},
    moveCardsToGroup: () => {},
    dealInProgress: false,
    drawStage: null,
    advanceDrawStageToHold: () => {},
    clearDrawStage: () => {},
    lastKnownHand: [] as CardInstance[],
  },
}));

vi.mock('../store/useGameStore', () => {
  const useGameStore = ((selector?: (s: typeof storeState) => unknown) =>
    selector ? selector(storeState) : storeState) as unknown as ((
    selector?: (s: typeof storeState) => unknown,
  ) => unknown) & {
    getState: () => typeof storeState;
  };
  useGameStore.getState = () => storeState;
  return { useGameStore };
});

import { PlayerHand } from './PlayerHand';

function card(id: string, rank: CardInstance['rank'], suit: CardInstance['suit']): CardInstance {
  return { instanceId: id, rank, suit, deckIndex: 1, printedJoker: rank === 'JOKER' };
}

function makeView(): PlayerGameView {
  return {
    tableId: 'TBL_1',
    gameId: 'G_1',
    viewerPlayerId: 'P1',
    gameStatus: 'IN_PROGRESS',
    sequence: 10,
    hand: [],
    opponents: [],
    topDiscard: null,
    cutJoker: card('JKR', 'FOUR', 'CLUBS'),
    closedDeckRemaining: 50,
    activePlayerId: 'P1',
    turnPhase: 'AWAITING_DRAW',
    turnDeadline: null,
    isMyTurn: true,
    discardHistory: [],
    dealNumber: 1,
    viewerStatus: 'ACTIVE',
  };
}

describe('PlayerHand group status labels', () => {
  beforeEach(() => {
    storeState.gameState = makeView();
    storeState.groups = [
      {
        id: 'g1',
        cards: [card('C1', 'TEN', 'SPADES'), card('C2', 'JACK', 'SPADES'), card('C3', 'QUEEN', 'SPADES')],
        groupType: 'PURE_SEQUENCE',
        deadwoodPoints: 0,
      },
      {
        id: 'g2',
        cards: [card('C4', 'NINE', 'HEARTS'), card('C5', 'JOKER', 'NONE'), card('C6', 'JACK', 'HEARTS')],
        groupType: 'IMPURE_SEQUENCE',
        deadwoodPoints: 0,
      },
      {
        id: 'g3',
        cards: [card('C7', 'FIVE', 'SPADES'), card('C8', 'FIVE', 'HEARTS'), card('C9', 'FIVE', 'DIAMONDS')],
        groupType: 'SET',
        deadwoodPoints: 0,
      },
      {
        id: 'g4',
        cards: [card('C10', 'EIGHT', 'SPADES')],
        groupType: 'INVALID',
        deadwoodPoints: 8,
      },
    ];
  });

  it('renders Pure, Impure, Set, and Not Group labels above each corresponding group fan', () => {
    const html = renderToStaticMarkup(React.createElement(PlayerHand));

    expect(html).toContain('class="hand-group-label hand-group-label--pure_sequence"');
    expect(html).toContain('>Pure</div>');
    expect(html).toContain('class="hand-group-label hand-group-label--impure_sequence"');
    expect(html).toContain('>Impure</div>');
    expect(html).toContain('class="hand-group-label hand-group-label--set"');
    expect(html).toContain('>Set</div>');
    expect(html).toContain('class="hand-group-label hand-group-label--invalid"');
    expect(html).toContain('>Not Group</div>');

    const pureLabelPos = html.indexOf('>Pure</div>');
    const firstCardsPos = html.indexOf('class="hand-group-cards"');
    expect(pureLabelPos).toBeGreaterThan(-1);
    expect(pureLabelPos).toBeLessThan(firstCardsPos);
  });

  it('hides group labels while dealing cards', () => {
    const html = renderToStaticMarkup(React.createElement(PlayerHand, { arrivingCount: 3 }));
    expect(html).not.toContain('hand-group-label');
  });

  it('keeps overlapped unselected cards reachable when neighbours are selected', async () => {
    const fsSpec = 'node:fs';
    const { readFileSync } = (await import(/* @vite-ignore */ fsSpec)) as {
      readFileSync: (path: URL, enc: 'utf8') => string;
    };
    const handCss = readFileSync(new URL('../../index.css', import.meta.url), 'utf8');

    storeState.groups = [
      {
        id: 'g-overlap',
        cards: [
          card('C1', 'TWO', 'HEARTS'),
          card('C2', 'FOUR', 'HEARTS'),
          card('C3', 'JACK', 'DIAMONDS'),
        ],
        groupType: 'INVALID',
        deadwoodPoints: 6,
      },
    ];
    storeState.selectedCardIds = ['C1', 'C3'];

    const html = renderToStaticMarkup(React.createElement(PlayerHand));
    expect(html).toContain('id="card-C1"');
    expect(html).toContain('id="card-C2"');
    expect(html).toContain('id="card-C3"');

    // Empty slot area beneath a lifted selected card must not intercept taps meant for cards underneath
    expect(handCss).toMatch(/\.hand-card-slot\s*\{[^}]*pointer-events:\s*none/s);
    expect(handCss).toMatch(/\.hand-card-slot\s+\.rummy-card\s*\{[^}]*pointer-events:\s*auto/s);
    // Selected cards must preserve natural left-to-right stacking order so adjacent cards keep an exposed slice
    expect(handCss).not.toContain('.hand-card-slot:has(.rummy-card.selected)');
    expect(handCss).toMatch(/\.player-hand-tray\s+\.rummy-card\.selected[\s\S]*?z-index:\s*1;/);
  });
});
