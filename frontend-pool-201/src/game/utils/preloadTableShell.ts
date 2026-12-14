/**
 * Public table art only. Must match the background URLs on `.casino-table-stage`
 * and `.rummy-card-back`.
 * Fetched during matchmaking so the felt is already cached when the table opens.
 * Does not join a table or request any game state.
 */
import { soundEngine } from '../audio/soundEngine';

export type TableBoardTheme = 'royal' | 'points' | 'pool' | 'deals' | '21card';

export interface TableBoardAsset {
  theme: TableBoardTheme;
  src: string;
  bg: string;
}

const DEFAULT_BOARD_ASSET: TableBoardAsset = {
  theme: 'royal',
  src: '/table-board.webp',
  bg: '#040c07',
};

const TABLE_SHELL_IMAGES = ['/table-board.webp', '/card-back.webp'] as const;

/** Compatibility helper returning the default table board asset without altering visuals. */
export function resolveTableBoardTheme(
  _rulesetId?: string | null,
  _isScheduledTournament = false,
): TableBoardAsset {
  return DEFAULT_BOARD_ASSET;
}

/** Preloads public table art, board chunk, welcome voice, and background music before table entry. */
export function preloadTableShell(
  _rulesetId?: string | null,
  _isScheduledTournament = false,
): void {
  if (typeof window !== 'undefined') {
    soundEngine.preloadArenaWelcome();
    soundEngine.preloadBgMusic();
    void import('../components/GameBoard');
  }
  if (typeof Image === 'undefined') return;
  for (const src of TABLE_SHELL_IMAGES) {
    const img = new Image();
    img.decoding = 'async';
    img.src = src;
  }
}
