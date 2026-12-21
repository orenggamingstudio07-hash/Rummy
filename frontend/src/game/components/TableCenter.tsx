import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { useShallow } from 'zustand/react/shallow';
import { useGameStore } from '../store/useGameStore';
import { socketClient } from '../websocket/GameSocketClient';
import { CardView } from './CardView';
import { AlertTriangle, Eye, XCircle } from 'lucide-react';
import { isDiscardPhase, isDrawPhase } from '../utils/turnPhase';
import { soundEngine } from '../audio/soundEngine';
import { DiscardHistoryModal } from './DiscardHistoryModal';
import { useModalScroll } from '../hooks/useModalScroll';
import { checkOverallDeclaration } from '../rules/clientValidator';
import {
  buildRemainingGroups,
  clearFinishDragHover,
  evaluateFinishDrop,
  getActiveDragIds,
  getFinishDragHover,
  registerFinishDropHandler,
  setActiveDragIds,
  subscribeFinishDragHover,
  triggerDirectDeclare,
  type FinishDragHoverState,
} from '../utils/declareAction';

const DeckSlotText: React.FC<{ text: string }> = ({ text }) => {
  const vbWidth = Math.max(46, text.length * 8.5);
  return (
    <svg
      className="deck-slot-svg"
      viewBox={`0 0 ${vbWidth} 18`}
      preserveAspectRatio="xMidYMid meet"
      aria-label={text}
    >
      <text
        x={vbWidth / 2}
        y="12.5"
        textAnchor="middle"
        className="deck-slot-svg-text"
      >
        {text}
      </text>
    </svg>
  );
};

export const TableCenter: React.FC = React.memo(() => {
  const {
    gameState,
    groups,
    selectedCardIds,
    clearSelection,
    dealInProgress,
    pendingDiscardOverlay,
    connectionStatus,
  } = useGameStore(
    useShallow((s) => ({
      gameState: s.gameState,
      groups: s.groups,
      selectedCardIds: s.selectedCardIds,
      clearSelection: s.clearSelection,
      dealInProgress: s.dealInProgress,
      pendingDiscardOverlay: s.pendingDiscardOverlay,
      connectionStatus: s.connectionStatus,
    })),
  );
  const [showDiscardHistory, setShowDiscardHistory] = useState(false);
  const [finishDragHover, setFinishDragHover] = useState<FinishDragHoverState>(getFinishDragHover);
  const [html5HoverCardId, setHtml5HoverCardId] = useState<string | null>(null);
  const [pendingInvalidFinish, setPendingInvalidFinish] = useState<{
    cardId: string;
    reason: string;
    penaltyPoints: number;
    turnKey: string;
  } | null>(null);
  const modalScroll = useModalScroll();

  useEffect(() => {
    const unsubscribe = subscribeFinishDragHover(setFinishDragHover);
    const unregister = registerFinishDropHandler((cardId) => {
      const store = useGameStore.getState();
      if (store.connectionStatus !== 'CONNECTED') {
        return { outcome: 'NOT_READY' };
      }
      const gs = store.gameState;
      const result = evaluateFinishDrop({
        gameState: gs,
        groups: store.groups,
        cardId,
        dealInProgress: store.dealInProgress,
        clearSelection: store.clearSelection,
        setErrorMessage: store.setErrorMessage,
        declare: (finishCardId, remainingGroups) => socketClient.declare(finishCardId, remainingGroups),
        playSound: (sound) => soundEngine.play(sound),
        scheduleErrorClear: (expectedMsg, ms) => {
          if (typeof window !== 'undefined') {
            window.setTimeout(() => {
              if (useGameStore.getState().errorMessage === expectedMsg) {
                useGameStore.getState().setErrorMessage(null);
              }
            }, ms);
          }
        },
      });
      if (result.outcome === 'NEEDS_CONFIRM' && result.finishCardId && gs) {
        setPendingInvalidFinish({
          cardId: result.finishCardId,
          reason: result.reason ?? 'All cards must belong to valid sequences or sets before declaring',
          penaltyPoints: result.penaltyPoints ?? 80,
          turnKey: `${gs.gameId}:${gs.dealNumber ?? 1}:${gs.turnPhase}:${gs.drawnCardInstanceId ?? ''}`,
        });
      }
      return result;
    });
    return () => {
      unsubscribe();
      unregister();
    };
  }, []);

  if (!gameState) return null;

  const activeTurnKey = `${gameState.gameId}:${gameState.dealNumber ?? 1}:${gameState.turnPhase}:${gameState.drawnCardInstanceId ?? ''}`;

  const {
    closedDeckRemaining,
    topDiscard,
    cutJoker,
    turnPhase,
    isMyTurn,
    discardHistory = [],
  } = gameState;

  const displayTopDiscard =
    pendingDiscardOverlay && topDiscard && pendingDiscardOverlay.cardId === topDiscard.instanceId
      ? pendingDiscardOverlay.prevTopDiscard
      : topDiscard;

  const waiting = gameState.gameStatus === 'WAITING_FOR_PLAYERS';
  const isOffline = connectionStatus !== 'CONNECTED';
  const canDraw = !isOffline && !dealInProgress && isDrawPhase(isMyTurn, turnPhase);
  const canDiscardOrFinish = !isOffline && !dealInProgress && isDiscardPhase(isMyTurn, turnPhase);
  const canTakeOpen = canDraw && !!topDiscard && gameState.topDiscardPickable !== false;
  const forbiddenDiscardId =
    gameState.isDrawnFromDiscard && gameState.drawnCardInstanceId
      ? gameState.drawnCardInstanceId
      : null;
  const isSelectedSameAsDrawnDiscard =
    selectedCardIds.length === 1 && selectedCardIds[0] === forbiddenDiscardId;
  const canDiscardHere = canDiscardOrFinish && selectedCardIds.length === 1 && !isSelectedSameAsDrawnDiscard;
  const canDeclare = canDiscardOrFinish && selectedCardIds.length === 1 && !isSelectedSameAsDrawnDiscard;
  const isDeclareBlocked = canDiscardOrFinish && isSelectedSameAsDrawnDiscard;

  const activeHoverCardId = finishDragHover.active ? finishDragHover.cardId : html5HoverCardId;
  const isHoveringFinish = Boolean(canDiscardOrFinish && activeHoverCardId);
  const isHoverBlocked = Boolean(
    isHoveringFinish && forbiddenDiscardId && activeHoverCardId === forbiddenDiscardId,
  );
  const isHoverValid = Boolean(
    isHoveringFinish &&
      !isHoverBlocked &&
      activeHoverCardId &&
      checkOverallDeclaration(
        buildRemainingGroups(groups, activeHoverCardId),
        cutJoker ?? null,
        gameState.rulesetId,
      ).isValid,
  );

  const parseHtml5SingleCardId = (e?: React.DragEvent): string | null => {
    if (e) {
      try {
        const raw =
          e.dataTransfer.getData('application/x-rummy-cards') ||
          e.dataTransfer.getData('text/plain');
        if (raw) {
          const parsed = JSON.parse(raw) as unknown;
          if (Array.isArray(parsed) && parsed.length === 1 && typeof parsed[0] === 'string') {
            return parsed[0];
          }
        }
      } catch {
        // Ignore restricted dataTransfer access during dragover
      }
    }
    const ids = getActiveDragIds();
    return ids.length === 1 ? ids[0] : null;
  };

  const handleFinishDragOver = (e: React.DragEvent) => {
    const draggedId = parseHtml5SingleCardId(e);
    if (!canDiscardOrFinish || !draggedId) return;
    e.preventDefault();
    const blocked = Boolean(forbiddenDiscardId && draggedId === forbiddenDiscardId);
    e.dataTransfer.dropEffect = blocked ? 'none' : 'move';
    setHtml5HoverCardId(draggedId);
  };

  const handleFinishDragLeave = (e: React.DragEvent) => {
    const related = e.relatedTarget as Node | null;
    const current = e.currentTarget as HTMLElement;
    if (related && current.contains(related)) return;
    setHtml5HoverCardId(null);
  };

  const handleFinishDrop = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    const draggedId = parseHtml5SingleCardId(e);
    setHtml5HoverCardId(null);
    clearFinishDragHover();
    setActiveDragIds([]);
    if (!draggedId || !canDiscardOrFinish) return;
    const result = evaluateFinishDrop({
      gameState,
      groups,
      cardId: draggedId,
      dealInProgress,
      clearSelection,
      setErrorMessage: useGameStore.getState().setErrorMessage,
      declare: (finishCardId, remainingGroups) => socketClient.declare(finishCardId, remainingGroups),
      playSound: (sound) => soundEngine.play(sound),
    });
    if (result.outcome === 'NEEDS_CONFIRM' && result.finishCardId) {
      setPendingInvalidFinish({
        cardId: result.finishCardId,
        reason: result.reason ?? 'All cards must belong to valid sequences or sets before declaring',
        penaltyPoints: result.penaltyPoints ?? 80,
        turnKey: activeTurnKey,
      });
    }
  };

  const handleDrawClosed = () => {
    if (!canDraw) return;
    soundEngine.play('draw');
    clearSelection();
    socketClient.draw('CLOSED_DECK');
  };

  const handleDrawDiscard = () => {
    if (!canTakeOpen) return;
    soundEngine.play('pickOpen');
    clearSelection();
    socketClient.draw('DISCARD_PILE');
  };

  const handleFinishSlotClick = () => {
    if (!canDiscardOrFinish) return;
    triggerDirectDeclare();
  };

  const handleDiscardPileDrop = () => {
    if (!canDiscardHere) return;
    const cardId = selectedCardIds[0];
    const forbiddenId =
      (gameState.isDrawnFromDiscard && gameState.drawnCardInstanceId)
        ? gameState.drawnCardInstanceId
        : null;
    if (forbiddenId && cardId === forbiddenId) {
      soundEngine.play('error');
      useGameStore.getState().setErrorMessage('Cannot discard the card you just picked from the open discard pile');
      return;
    }
    soundEngine.play('throw');
    clearSelection();
    socketClient.discard(cardId);
  };

  return (
    <>
      <div className="table-center-felt" aria-label="Table piles">
        {/* Closed deck + joker */}
        <div className="deck-pod">
          <div className="deck-pod-stack">
            {cutJoker && (
              <div className="deck-joker" title="Wild joker">
                <CardView card={cutJoker} wildJoker={cutJoker} size="small" />
              </div>
            )}
            <button
              type="button"
              id="deck-closed"
              className={`deck-closed${canDraw ? ' is-active' : ''}`}
              onClick={handleDrawClosed}
              disabled={!canDraw}
              aria-label="Draw from closed deck"
            >
              <span className="deck-closed-layer deck-closed-layer--2" />
              <span className="deck-closed-layer deck-closed-layer--1" />
              <span className="rummy-card-back deck-closed-face" />
              <span className="deck-count-badge">{closedDeckRemaining}</span>
            </button>
          </div>
          <span className={`deck-pod-label${canDraw || waiting ? ' on' : ''}`}>
            {canDraw || waiting ? 'Tap to draw' : 'Closed'}
          </span>
        </div>

        {/* Open discard */}
        <div className="deck-pod">
          <div className="deck-pod-stack">
            <button
              type="button"
              id="pile-discard"
              className={`deck-open${canTakeOpen || canDiscardHere ? ' is-active' : ''}${
                displayTopDiscard ? '' : ' is-empty'
              }`}
              onClick={() => {
                if (canDraw) handleDrawDiscard();
                else handleDiscardPileDrop();
              }}
              aria-label="Open discard pile"
            >
              {displayTopDiscard ? (
                <CardView card={displayTopDiscard} wildJoker={cutJoker} size="normal" />
              ) : (
                <DeckSlotText text="Empty" />
              )}
            </button>
            {discardHistory.length > 0 && (
              <button
                type="button"
                className="deck-history-btn"
                onClick={(e) => {
                  e.stopPropagation();
                  soundEngine.play('click');
                  setShowDiscardHistory(true);
                }}
                title="Discard history"
              >
                <Eye size={12} />
              </button>
            )}
          </div>
          <span className={`deck-pod-label${canTakeOpen || canDiscardHere || waiting ? ' on' : ''}`}>
            {waiting || canTakeOpen ? 'Take open' : canDiscardHere ? 'Discard here' : 'Open'}
          </span>
        </div>

        {/* Finish / declare */}
        <div className="deck-pod">
          <button
            type="button"
            id="slot-finish"
            data-drop-finish="true"
            className={`deck-finish${canDeclare || (isHoveringFinish && !isHoverBlocked) ? ' is-ready' : ''}${
              isDeclareBlocked || isHoverBlocked ? ' is-blocked' : ''
            }${
              isHoveringFinish && !isHoverBlocked
                ? isHoverValid
                  ? ' is-drag-over is-drag-valid'
                  : ' is-drag-over is-drag-warn'
                : ''
            }`}
            onClick={handleFinishSlotClick}
            onDragOver={handleFinishDragOver}
            onDragEnter={handleFinishDragOver}
            onDragLeave={handleFinishDragLeave}
            onDrop={handleFinishDrop}
            title={
              isDeclareBlocked || isHoverBlocked
                ? 'Cannot show with the card you just picked from the open discard pile'
                : canDiscardOrFinish
                  ? 'Drag a card here or select 1 card and click to declare'
                  : undefined
            }
            aria-label="Finish slot"
          >
            <DeckSlotText
              text={
                isDeclareBlocked || isHoverBlocked
                  ? 'No Show'
                  : isHoveringFinish
                    ? isHoverValid
                      ? 'Declare'
                      : 'Finish'
                    : canDeclare
                      ? 'Declare'
                      : 'Finish'
              }
            />
          </button>
          <span
            className={`deck-pod-label${
              isDeclareBlocked || isHoverBlocked
                ? ' on warn'
                : isHoveringFinish
                  ? isHoverValid
                    ? ' on ok'
                    : ' on warn'
                  : canDeclare
                    ? ' on ok'
                    : waiting
                      ? ' on'
                      : ''
            }`}
          >
            {isDeclareBlocked || isHoverBlocked
              ? 'Cannot show'
              : isHoveringFinish
                ? isHoverValid
                  ? 'Drop to declare'
                  : 'Drop to check'
                : 'Finish slot'}
          </span>
        </div>
      </div>

      <DiscardHistoryModal
        isOpen={showDiscardHistory}
        onClose={() => setShowDiscardHistory(false)}
        discardHistory={discardHistory}
        cutJoker={cutJoker}
      />

      {pendingInvalidFinish &&
        canDiscardOrFinish &&
        pendingInvalidFinish.turnKey === activeTurnKey &&
        createPortal(
          <div
            className="royal-dialog-backdrop"
            role="presentation"
            onClick={() => setPendingInvalidFinish(null)}
          >
            <div
              className="royal-dialog-card"
              role="dialog"
              aria-label="Invalid Declaration Warning"
              onClick={(e) => e.stopPropagation()}
              onWheel={modalScroll.onWheel}
              onTouchStart={modalScroll.onTouchStart}
              onTouchMove={modalScroll.onTouchMove}
            >
              <button
                type="button"
                className="royal-dialog-close"
                onClick={() => setPendingInvalidFinish(null)}
                aria-label="Close"
              >
                <XCircle size={18} />
              </button>

              <div className="royal-dialog-header">
                <div className="royal-dialog-crest-wrap">
                  <div className="royal-dialog-crest-glow" style={{ background: 'rgba(245, 158, 11, 0.35)' }} />
                  <div className="royal-dialog-crest-badge" style={{ border: '2px solid #f59e0b' }}>
                    <AlertTriangle size={26} color="#fbbf24" />
                  </div>
                </div>

                <h3 className="royal-dialog-title">Groups Not Valid Yet</h3>
                <p className="royal-dialog-subtitle">{pendingInvalidFinish.reason}</p>
              </div>

              <div
                className="royal-dialog-body"
                onWheel={modalScroll.onWheel}
                onTouchStart={modalScroll.onTouchStart}
                onTouchMove={modalScroll.onTouchMove}
              >
                <div className="table-menu-rows" style={{ textAlign: 'left' }}>
                  <div className="table-menu-row">
                    <div className="table-menu-penalty-copy">
                      <span className="table-menu-penalty-title" style={{ color: '#fca5a5' }}>
                        Wrong Show Risk: {pendingInvalidFinish.penaltyPoints} pts
                      </span>
                      <span className="table-menu-penalty-sub">
                        Arrange all remaining cards into valid sequences or sets first, or declare anyway.
                      </span>
                    </div>
                  </div>
                </div>
              </div>

              <div className="royal-dialog-actions">
                <button
                  type="button"
                  className="royal-btn-gold"
                  onClick={() => {
                    soundEngine.play('click');
                    setPendingInvalidFinish(null);
                  }}
                >
                  Cancel
                </button>
                <button
                  type="button"
                  style={{
                    padding: '10px 22px',
                    borderRadius: '12px',
                    border: '1.5px solid #f87171',
                    background: 'linear-gradient(135deg, #ef4444 0%, #b91c1c 100%)',
                    color: '#fff',
                    fontWeight: 900,
                    fontSize: '13px',
                    cursor: 'pointer',
                    boxShadow: '0 0 15px rgba(239, 68, 68, 0.38)',
                  }}
                  onClick={() => {
                    const cardId = pendingInvalidFinish.cardId;
                    setPendingInvalidFinish(null);
                    triggerDirectDeclare(cardId);
                  }}
                >
                  Declare Anyway
                </button>
              </div>
            </div>
          </div>,
          document.getElementById('root') || document.body,
        )}
    </>
  );
});
