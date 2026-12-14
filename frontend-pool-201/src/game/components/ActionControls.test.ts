import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { PlayerGameView } from '../types/game';

const { storeState } = vi.hoisted(() => ({
  storeState: {
    tableId: 'TBL_1',
    gameState: null as PlayerGameView | null,
    selectedCardIds: [] as string[],
    clearSelection: () => {},
    displayName: 'tester_97e3dd',
    avatarId: 'avatar_1',
    groups: [],
    groupSelectedCards: () => {},
    dealInProgress: false,
    lastGameConfig: null,
    currency: 'INR',
    setErrorMessage: () => {},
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

import { ActionControls } from './ActionControls';

function makeView(overrides: Partial<PlayerGameView> = {}): PlayerGameView {
  return {
    tableId: 'TBL_1',
    gameId: 'G_1',
    viewerPlayerId: 'P1',
    gameStatus: 'IN_PROGRESS',
    sequence: 10,
    hand: [],
    opponents: [
      {
        playerId: 'P2',
        displayName: 'Opponent',
        seatIndex: 1,
        cardCount: 13,
        status: 'ACTIVE',
        score: 0,
        isBot: false,
      },
    ],
    topDiscard: null,
    cutJoker: null,
    closedDeckRemaining: 40,
    activePlayerId: 'P2',
    turnPhase: 'AWAITING_DRAW',
    turnDeadline: null,
    isMyTurn: false,
    discardHistory: [],
    dealNumber: 1,
    viewerStatus: 'DROPPED',
    viewerWrongShow: true,
    viewerScore: 80,
    ...overrides,
  };
}

describe('ActionControls dropped/wrong-show status placement', () => {
  beforeEach(() => {
    storeState.gameState = null;
  });

  it('renders Wrong show sitting out badge on the right side (inside .bcb-tools) and keeps Change Table on the left (inside .bcb-actions)', () => {
    storeState.gameState = makeView({ viewerWrongShow: true, viewerScore: 80 });

    const html = renderToStaticMarkup(React.createElement(ActionControls));
    const actionsStart = html.indexOf('<div class="bcb-actions">');
    const playerStart = html.indexOf('<div class="bcb-player"');
    const toolsStart = html.indexOf('<div class="bcb-tools">');
    const changeTablePos = html.indexOf('id="btn-dropped-change-table"');
    const droppedBadgePos = html.indexOf('class="bcb-dropped"');

    expect(actionsStart).toBeGreaterThan(-1);
    expect(playerStart).toBeGreaterThan(actionsStart);
    expect(toolsStart).toBeGreaterThan(playerStart);
    expect(changeTablePos).toBeGreaterThan(actionsStart);
    expect(changeTablePos).toBeLessThan(playerStart);
    expect(droppedBadgePos).toBeGreaterThan(toolsStart);
    expect(html).toContain('Wrong show · 80 pts · sitting out');
  });

  it('renders regular Dropped sitting out badge on the right side (inside .bcb-tools)', () => {
    storeState.gameState = makeView({ viewerWrongShow: false, viewerScore: 20 });

    const html = renderToStaticMarkup(React.createElement(ActionControls));
    const toolsStart = html.indexOf('<div class="bcb-tools">');
    const droppedBadgePos = html.indexOf('class="bcb-dropped"');

    expect(toolsStart).toBeGreaterThan(-1);
    expect(droppedBadgePos).toBeGreaterThan(toolsStart);
    expect(html).toContain('Dropped · 20 pts · sitting out');
  });

  it('uses responsive CSS pill classes instead of fixed 14px inline styles for SHOWDOWN status messages', async () => {
    const fsSpec = 'node:fs';
    const { readFileSync } = (await import(/* @vite-ignore */ fsSpec)) as {
      readFileSync: (path: URL, enc: 'utf8') => string;
    };
    const css = readFileSync(new URL('../../index.css', import.meta.url), 'utf8');

    expect(css).toContain('.bcb-showdown-status');
    expect(css).toContain('.bcb-showdown-status--alert');
    expect(css).toContain('.bcb-showdown-status--waiting');

    storeState.gameState = makeView({
      gameStatus: 'SHOWDOWN',
      viewerStatus: 'ACTIVE',
      winnerId: 'P2',
      hasSubmittedMeld: false,
      opponents: [
        {
          playerId: 'P2',
          displayName: 'Sai Desai',
          seatIndex: 1,
          cardCount: 13,
          status: 'ACTIVE',
          score: 0,
          isBot: false,
        },
      ],
    });

    const alertHtml = renderToStaticMarkup(React.createElement(ActionControls));
    expect(alertHtml).toContain('class="bcb-showdown-status bcb-showdown-status--alert"');
    expect(alertHtml).toContain('Sai Desai declared! Group cards quickly!');
    expect(alertHtml).not.toContain('font-size:14px');

    storeState.gameState = makeView({
      gameStatus: 'SHOWDOWN',
      viewerStatus: 'ACTIVE',
      winnerId: 'P1',
    });
    const winnerHtml = renderToStaticMarkup(React.createElement(ActionControls));
    expect(winnerHtml).toContain('class="bcb-showdown-status bcb-showdown-status--waiting"');
    expect(winnerHtml).toContain('You declared! Waiting for opponents to submit...');
    expect(winnerHtml).not.toContain('font-size:14px');
  });
});
