import type { CardInstance, PlayerGameView, VisualCardGroup } from '../types/game';
import { useGameStore } from '../store/useGameStore';
import { socketClient } from '../websocket/GameSocketClient';
import { soundEngine } from '../audio/soundEngine';
import { isDiscardPhase } from './turnPhase';
import { checkOverallDeclaration } from '../rules/clientValidator';

export type DirectDeclareReason =
  | 'NOT_READY'
  | 'SELECT_ONE_CARD'
  | 'PICKED_OPEN_CARD';

export interface DirectDeclareResult {
  ok: boolean;
  reason?: DirectDeclareReason;
  errorMessage?: string;
}

export interface DirectDeclareDeps {
  gameState: PlayerGameView | null;
  groups: VisualCardGroup[];
  selectedCardIds: string[];
  dealInProgress: boolean;
  clearSelection: () => void;
  setErrorMessage: (msg: string | null) => void;
  declare: (finishCardId: string, remainingGroups: { cards: CardInstance[] }[]) => void;
  playSound: (sound: 'click' | 'error') => void;
  scheduleErrorClear?: (expectedMsg: string, ms: number) => void;
}

export type FinishDropOutcome =
  | 'NOT_READY'
  | 'PICKED_OPEN_CARD'
  | 'DECLARED'
  | 'NEEDS_CONFIRM';

export interface FinishDropResult {
  outcome: FinishDropOutcome;
  finishCardId?: string;
  reason?: string;
  penaltyPoints?: number;
}

export interface FinishDragHoverState {
  active: boolean;
  cardId: string | null;
}

const PICKED_OPEN_CARD_MSG =
  'Cannot show with the card you just picked from the open discard pile — pick another card to finish';

let activeDragIds: string[] = [];
let finishDragHover: FinishDragHoverState = { active: false, cardId: null };
const finishDragListeners = new Set<(state: FinishDragHoverState) => void>();
let finishDropHandler: ((cardId: string) => FinishDropResult) | null = null;

export function getActiveDragIds(): string[] {
  return activeDragIds;
}

export function setActiveDragIds(ids: string[]): void {
  activeDragIds = ids.length > 0 ? [...ids] : [];
}

export function getFinishDragHover(): FinishDragHoverState {
  return finishDragHover;
}

export function setFinishDragHover(next: FinishDragHoverState): void {
  if (finishDragHover.active === next.active && finishDragHover.cardId === next.cardId) {
    return;
  }
  finishDragHover = next;
  finishDragListeners.forEach((listener) => listener(finishDragHover));
}

export function clearFinishDragHover(): void {
  setFinishDragHover({ active: false, cardId: null });
}

export function subscribeFinishDragHover(listener: (state: FinishDragHoverState) => void): () => void {
  finishDragListeners.add(listener);
  return () => {
    finishDragListeners.delete(listener);
  };
}

export function registerFinishDropHandler(
  handler: ((cardId: string) => FinishDropResult) | null,
): () => void {
  finishDropHandler = handler;
  return () => {
    if (finishDropHandler === handler) {
      finishDropHandler = null;
    }
  };
}

export function buildRemainingGroups(
  groups: VisualCardGroup[],
  finishCardId: string,
): { cards: CardInstance[] }[] {
  return groups
    .map((g) => ({
      cards: g.cards.filter((c) => c.instanceId !== finishCardId),
    }))
    .filter((g) => g.cards.length > 0);
}

function getWrongShowPenalty(rulesetId?: string): number {
  const isRummy21 = Boolean(rulesetId && (rulesetId.includes('21') || rulesetId === 'RUMMY_21'));
  return isRummy21 ? 120 : 80;
}

/**
 * Sends a declare command immediately without opening a warning confirmation popup.
 * The server evaluates hand validity and settles either a valid win or wrong-declare penalty.
 */
export function executeDirectDeclare({
  gameState,
  groups,
  selectedCardIds,
  dealInProgress,
  clearSelection,
  setErrorMessage,
  declare,
  playSound,
  scheduleErrorClear,
}: DirectDeclareDeps): DirectDeclareResult {
  if (!gameState || gameState.gameStatus !== 'IN_PROGRESS' || dealInProgress) {
    return { ok: false, reason: 'NOT_READY' };
  }
  if (
    gameState.viewerDropped ||
    gameState.viewerStatus === 'DROPPED' ||
    gameState.viewerStatus === 'ELIMINATED'
  ) {
    return { ok: false, reason: 'NOT_READY' };
  }
  if (!isDiscardPhase(gameState.isMyTurn, gameState.turnPhase)) {
    playSound('error');
    return { ok: false, reason: 'NOT_READY' };
  }
  if (selectedCardIds.length !== 1) {
    const msg = 'Select exactly 1 card to finish & declare';
    playSound('error');
    setErrorMessage(msg);
    scheduleErrorClear?.(msg, 3500);
    return { ok: false, reason: 'SELECT_ONE_CARD', errorMessage: msg };
  }

  const finishCardId = selectedCardIds[0];
  if (
    gameState.isDrawnFromDiscard &&
    gameState.drawnCardInstanceId &&
    finishCardId === gameState.drawnCardInstanceId
  ) {
    playSound('error');
    setErrorMessage(PICKED_OPEN_CARD_MSG);
    scheduleErrorClear?.(PICKED_OPEN_CARD_MSG, 4000);
    return { ok: false, reason: 'PICKED_OPEN_CARD', errorMessage: PICKED_OPEN_CARD_MSG };
  }

  const remainingGroups = buildRemainingGroups(groups, finishCardId);

  setErrorMessage(null);
  clearSelection();
  playSound('click');
  declare(finishCardId, remainingGroups);
  return { ok: true };
}

/**
 * Evaluates dropping a single card directly onto the Finish slot:
 * declares immediately when remaining groups form a valid show, blocks just-picked open cards,
 * and asks for explicit confirmation before risking a Wrong Show penalty on invalid groups.
 */
export function evaluateFinishDrop(
  deps: Omit<DirectDeclareDeps, 'selectedCardIds'> & { cardId: string },
): FinishDropResult {
  const {
    gameState,
    groups,
    cardId,
    dealInProgress,
    setErrorMessage,
    playSound,
    scheduleErrorClear,
  } = deps;

  if (!gameState || gameState.gameStatus !== 'IN_PROGRESS' || dealInProgress || !cardId) {
    return { outcome: 'NOT_READY' };
  }
  if (
    gameState.viewerDropped ||
    gameState.viewerStatus === 'DROPPED' ||
    gameState.viewerStatus === 'ELIMINATED'
  ) {
    return { outcome: 'NOT_READY' };
  }
  if (!isDiscardPhase(gameState.isMyTurn, gameState.turnPhase)) {
    if (gameState.isMyTurn) {
      playSound('error');
    }
    return { outcome: 'NOT_READY' };
  }

  if (
    gameState.isDrawnFromDiscard &&
    gameState.drawnCardInstanceId &&
    cardId === gameState.drawnCardInstanceId
  ) {
    playSound('error');
    setErrorMessage(PICKED_OPEN_CARD_MSG);
    scheduleErrorClear?.(PICKED_OPEN_CARD_MSG, 4000);
    return { outcome: 'PICKED_OPEN_CARD', finishCardId: cardId, reason: PICKED_OPEN_CARD_MSG };
  }

  const remainingGroups = buildRemainingGroups(groups, cardId);
  const validation = checkOverallDeclaration(remainingGroups, gameState.cutJoker ?? null, gameState.rulesetId);
  if (validation.isValid) {
    const res = executeDirectDeclare({
      ...deps,
      selectedCardIds: [cardId],
    });
    return res.ok ? { outcome: 'DECLARED', finishCardId: cardId } : { outcome: 'NOT_READY' };
  }

  playSound('error');
  return {
    outcome: 'NEEDS_CONFIRM',
    finishCardId: cardId,
    reason: validation.reason ?? 'All cards must belong to valid sequences or sets before declaring',
    penaltyPoints: getWrongShowPenalty(gameState.rulesetId),
  };
}

function defaultScheduleErrorClear(expectedMsg: string, ms: number): void {
  if (typeof window !== 'undefined') {
    window.setTimeout(() => {
      if (useGameStore.getState().errorMessage === expectedMsg) {
        useGameStore.getState().setErrorMessage(null);
      }
    }, ms);
  }
}

export function triggerDirectDeclare(explicitFinishCardId?: string): DirectDeclareResult {
  const state = useGameStore.getState();
  return executeDirectDeclare({
    gameState: state.gameState,
    groups: state.groups,
    selectedCardIds: explicitFinishCardId ? [explicitFinishCardId] : state.selectedCardIds,
    dealInProgress: state.dealInProgress,
    clearSelection: state.clearSelection,
    setErrorMessage: state.setErrorMessage,
    declare: (finishCardId, remainingGroups) => socketClient.declare(finishCardId, remainingGroups),
    playSound: (sound) => soundEngine.play(sound),
    scheduleErrorClear: defaultScheduleErrorClear,
  });
}

export function triggerFinishSlotDrop(cardId: string): FinishDropResult {
  const state = useGameStore.getState();
  return evaluateFinishDrop({
    gameState: state.gameState,
    groups: state.groups,
    cardId,
    dealInProgress: state.dealInProgress,
    clearSelection: state.clearSelection,
    setErrorMessage: state.setErrorMessage,
    declare: (finishCardId, remainingGroups) => socketClient.declare(finishCardId, remainingGroups),
    playSound: (sound) => soundEngine.play(sound),
    scheduleErrorClear: defaultScheduleErrorClear,
  });
}

export function dispatchFinishSlotDrop(cardId: string): FinishDropResult {
  if (finishDropHandler) {
    return finishDropHandler(cardId);
  }
  return triggerFinishSlotDrop(cardId);
}
