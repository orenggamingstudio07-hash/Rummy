import React, { lazy, Suspense, useEffect, useLayoutEffect, useRef, useState, useSyncExternalStore } from 'react';
import { useShallow } from 'zustand/react/shallow';
import { useGameStore } from '../store/useGameStore';
import { socketClient } from '../websocket/GameSocketClient';
import { OpponentSeat, type SeatPosition } from './OpponentSeat';
import { TableCenter } from './TableCenter';
import { CasinoTableSurface } from './CasinoTableSurface';
import { DealerStage } from './DealerStage';
import { PlayerHand } from './PlayerHand';
import { ActionControls } from './ActionControls';
import { DealAnimation, type DealTarget } from './DealAnimation';
import { TurnCardFlightLayer } from './TurnCardFlightLayer';
import { LogOut, Wifi, WifiOff, AlertCircle, Menu, X, RotateCw, Wallet } from 'lucide-react';
import { SoundToggle } from './SoundToggle';
import { FullscreenToggle } from './FullscreenToggle';
import { soundEngine } from '../audio/soundEngine';
import {
  clearDeclareFeedback,
  getDeclareFeedbackSnapshot,
  subscribeDeclareFeedback,
} from '../audio/declareFeedback';

const GameResultModal = lazy(() =>
  import('./GameResultModal').then((m) => ({ default: m.GameResultModal }))
);
const InsufficientBalanceModal = lazy(() =>
  import('./InsufficientBalanceModal').then((m) => ({ default: m.InsufficientBalanceModal }))
);
const PoolScoreboardModal = lazy(() =>
  import('./PoolScoreboardModal').then((m) => ({ default: m.PoolScoreboardModal }))
);
import { cancelQuickMatch } from '../utils/quickMatch';
import { useLandscapeGate } from './LandscapeGate';
import { useModalScroll } from '../hooks/useModalScroll';
import { photoForCharacter } from '../utils/avatarUtils';
import { authFetch, formatCurrencySymbol } from '../utils/authClient';
import { getApiBaseUrl } from '../utils/apiConfig';
import { resolveTableBoardTheme } from '../utils/preloadTableShell';

function formatCompactRs(amount: number): string {
  return amount.toLocaleString('en-IN', {
    minimumFractionDigits: Number.isInteger(amount) ? 0 : 2,
    maximumFractionDigits: 2,
  });
}

function getPerimeterPosition(index: number, total: number): SeatPosition {
  // Clockwise from the viewer: first seat is on the left, last seat is the lower right.
  if (total === 1) return 'left';
  if (total === 2) return index === 0 ? 'left' : 'right';
  if (total === 3) {
    const seats: SeatPosition[] = ['left', 'top-left', 'top-right'];
    return seats[index] ?? 'left';
  }
  if (total === 4) {
    const seats: SeatPosition[] = ['left', 'top-left', 'top-right', 'right'];
    return seats[index] ?? 'left';
  }
  const seats: SeatPosition[] = ['left', 'top-left', 'top-right', 'right', 'bottom-right'];
  return seats[index % seats.length];
}

function orderBySeat<T extends { seatIndex: number }>(
  opponents: T[],
  viewerSeat: number,
  seatCount: number,
): T[] {
  const n = Math.max(seatCount, opponents.length + 1, 2);
  const offset = (seatIndex: number) => (seatIndex - viewerSeat - 1 + n) % n;
  return [...opponents].sort((a, b) => offset(a.seatIndex) - offset(b.seatIndex));
}

export const GameBoard: React.FC = () => {
  const {
    tableId,
    gameState,
    groups,
    connectionStatus,
    errorMessage,
    lastGameConfig,
    resumePending,
    displayName,
    avatarId,
    walletBalance,
    setWalletBalance,
    currency,
    setLaunchMeta,
    setSessionInvalidInfo,
    playerId,
    tableTransitionMessage,
    insufficientBalanceInfo,
    setInsufficientBalanceInfo,
  } = useGameStore(
    useShallow((s) => ({
      tableId: s.tableId,
      gameState: s.gameState,
      groups: s.groups,
      connectionStatus: s.connectionStatus,
      errorMessage: s.errorMessage,
      lastGameConfig: s.lastGameConfig,
      resumePending: s.resumePending,
      displayName: s.displayName,
      avatarId: s.avatarId,
      walletBalance: s.walletBalance,
      setWalletBalance: s.setWalletBalance,
      currency: s.currency,
      setLaunchMeta: s.setLaunchMeta,
      setSessionInvalidInfo: s.setSessionInvalidInfo,
      playerId: s.playerId,
      tableTransitionMessage: s.tableTransitionMessage,
      insufficientBalanceInfo: s.insufficientBalanceInfo,
      setInsufficientBalanceInfo: s.setInsufficientBalanceInfo,
    })),
  );

  useEffect(() => {
    if (!playerId) return;
    let cancelled = false;
    const refreshBalance = async () => {
      try {
        const res = await authFetch(
          `${getApiBaseUrl()}/api/wallet/balance?playerId=${encodeURIComponent(playerId)}`,
        );
        if (!res.ok || cancelled) return;
        const data = await res.json();
        if (!cancelled && data) {
          if (data.balance != null) {
            setWalletBalance(Number(data.balance));
          }
          setLaunchMeta({
            currency: data.currency,
            lang: data.lang,
            closeUrl: data.closeUrl,
          });
          if (data.sessionInvalid) {
            setSessionInvalidInfo({
              message: 'Your game session has expired. Please return to the lobby and launch again.',
              errorCode: data.sessionErrorCode,
              closeUrl: data.closeUrl,
            });
          }
        }
      } catch {
        // Ignore transient wallet refresh errors while seated at the table
      }
    };
    void refreshBalance();
    return () => {
      cancelled = true;
    };
  }, [
    playerId,
    gameState?.tableId,
    gameState?.gameId,
    gameState?.gameStatus,
    gameState?.dealNumber,
    setLaunchMeta,
    setSessionInvalidInfo,
    setWalletBalance,
  ]);

  const { simulatedLandscape, toggleFlip } = useLandscapeGate();
  const modalScroll = useModalScroll();
  const [menuOpen, setMenuOpen] = React.useState(false);
  const [voiceOn, setVoiceOn] = React.useState(() => soundEngine.isVoiceEnabled());
  const [bgmOn, setBgmOn] = React.useState(() => soundEngine.isBgMusicEnabled());
  const declareFeedback = useSyncExternalStore(
    subscribeDeclareFeedback,
    getDeclareFeedbackSnapshot,
    getDeclareFeedbackSnapshot,
  );
  const currentRoundKey = gameState
    ? `${gameState.tableId}:${gameState.gameId}:${gameState.dealNumber ?? 1}`
    : null;
  const waitingForDeclareFeedback = Boolean(
    currentRoundKey && declareFeedback.holdActive && declareFeedback.roundKey === currentRoundKey,
  );
  const resultModalOpen = Boolean(
    gameState?.gameStatus === 'COMPLETED' && !waitingForDeclareFeedback,
  );
  const [scoreboardOpen, setScoreboardOpen] = React.useState(false);
  const [resumeFailed, setResumeFailed] = React.useState(false);
  const [dealPlaying, setDealPlaying] = React.useState(false);
  const [dealTargets, setDealTargets] = React.useState<DealTarget[]>([]);
  const [dealtCounts, setDealtCounts] = React.useState<Record<string, number> | null>(null);
  const [dealMaxStartAtMs, setDealMaxStartAtMs] = React.useState<number | null>(null);
  const [dealEndsAtMs, setDealEndsAtMs] = React.useState<number | null>(null);
  const dealPlayedKeyRef = React.useRef<string | null>(null);
  const prevTableIdRef = React.useRef<string | null>(null);
  const prevStatusRef = React.useRef<string | null>(null);
  const prevDealNumberRef = React.useRef<number | null>(null);
  const pureSeqTrackRef = React.useRef<{
    roundKey: string;
    count: number;
    announced: boolean;
  } | null>(null);

  React.useEffect(() => {
    if (
      gameState?.gameStatus === 'WAITING_FOR_PLAYERS' ||
      gameState?.gameStatus === 'DEALING' ||
      gameState?.gameStatus === 'IN_PROGRESS'
    ) {
      soundEngine.preloadVoicePack();
    }
    if (gameState?.gameStatus === 'IN_PROGRESS' || gameState?.gameStatus === 'SHOWDOWN') {
      const t = window.setTimeout(() => {
        void import('./GameResultModal');
      }, 1500);
      return () => window.clearTimeout(t);
    }
  }, [gameState?.gameStatus]);

  React.useEffect(() => {
    if (!gameState || gameState.gameStatus !== 'IN_PROGRESS' || dealPlaying || gameState.viewerDropped) {
      pureSeqTrackRef.current = null;
      return;
    }
    const roundKey = `${gameState.gameId}:${gameState.dealNumber ?? 1}`;
    const pureCount = groups.filter((g) => g.groupType === 'PURE_SEQUENCE').length;
    const prev = pureSeqTrackRef.current;
    if (!prev || prev.roundKey !== roundKey) {
      pureSeqTrackRef.current = {
        roundKey,
        count: pureCount,
        announced: pureCount > 0,
      };
      return;
    }
    if (prev.count === 0 && pureCount > 0 && !prev.announced) {
      prev.announced = true;
      soundEngine.play('pureSeq');
      soundEngine.playVoiceClip('pure_sequence');
    }
    prev.count = pureCount;
  }, [gameState, dealPlaying, groups]);

  React.useEffect(() => {
    useGameStore.getState().setDealInProgress(dealPlaying);
  }, [dealPlaying]);

  React.useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      useGameStore.getState().setDealInProgress(false);
      clearDeclareFeedback();
      // Reset played-key guard across StrictMode unmount/remount so cached audio replays cleanly.
      welcomePlayedTableRef.current = null;
      welcomeCompletedRoundRef.current = null;
      soundEngine.stopArenaWelcome();
      soundEngine.releaseBgMusic();
    };
  }, []);

  React.useEffect(() => {
    if (gameState) {
      setResumeFailed(false);
    }
  }, [gameState, tableId]);

  React.useEffect(() => {
    if (!resumePending || gameState || resumeFailed) return;
    socketClient.joinNextTournamentTable();
    const t = window.setTimeout(() => {
      if (!useGameStore.getState().gameState) {
        setResumeFailed(true);
      }
    }, 12000);
    return () => window.clearTimeout(t);
  }, [resumePending, gameState, tableId, resumeFailed]);

  // Fresh deal → play dealer flight only on lobby→table transition or deal transitions (never on refresh/resume)
  useLayoutEffect(() => {
    if (!gameState) {
      // Keep prevStatus during soft-reconnect so refresh does not look like a new deal
      return;
    }

    const curTableId = gameState.tableId;
    const prevTableId = prevTableIdRef.current;
    prevTableIdRef.current = curTableId;
    if (prevTableId && curTableId && prevTableId !== curTableId) {
      dealPlayedKeyRef.current = null;
      prevStatusRef.current = null;
      prevDealNumberRef.current = null;
    }

    const status = gameState.gameStatus;
    const dealNum = gameState.dealNumber ?? 1;
    const prev = prevStatusRef.current;
    const prevDeal = prevDealNumberRef.current;

    prevStatusRef.current = status;
    prevDealNumberRef.current = dealNum;

    if (status === 'WAITING_FOR_PLAYERS') {
      dealPlayedKeyRef.current = null;
      setDealPlaying(false);
      useGameStore.getState().setDealInProgress(false);
      setDealTargets([]);
      setDealtCounts(null);
      setDealMaxStartAtMs(null);
      setDealEndsAtMs(null);
      return;
    }

    const key = `${gameState.tableId}:${gameState.gameId ?? ''}:deal${dealNum}`;
    if (dealPlayedKeyRef.current === key) return;

    const handLen = gameState.hand?.length ?? 0;
    const freshPile = (gameState.discardHistory?.length ?? 0) <= 1;
    const pendingFresh = useGameStore.getState().pendingFreshDealTableId;
    const isFreshLobbyEntry =
      prev === null &&
      pendingFresh === gameState.tableId &&
      !gameState.hasTakenFirstTurn;

    const MAX_DEAL_START_LAG_MS = 1800;
    const receivedAt = useGameStore.getState().dealViewReceivedAtMs;
    const serverElapsed =
      gameState.dealElapsedMs != null && receivedAt != null
        ? gameState.dealElapsedMs + Math.max(0, Date.now() - receivedAt)
        : gameState.dealElapsedMs ?? null;
    const withinDealWindow = serverElapsed === null || serverElapsed <= MAX_DEAL_START_LAG_MS;
    const tabVisible = typeof document === 'undefined' || !document.hidden;

    // Only animate when we watched the lobby/deal transition in this visible tab
    // inside the server's deal start window (never replay when joining/focusing late or on refresh):
    const watchedDealStart =
      prev === 'WAITING_FOR_PLAYERS' ||
      prev === 'DEALING' ||
      prev === 'COMPLETED' ||
      (prevDeal != null && prevDeal !== dealNum) ||
      isFreshLobbyEntry;

    if (status === 'IN_PROGRESS' && handLen > 0 && freshPile && watchedDealStart && withinDealWindow && tabVisible) {
      dealPlayedKeyRef.current = key;
      const viewerSeat = gameState.viewerSeatIndex ?? 0;
      const seatCount = Math.max(
        (gameState.opponents ?? []).length + 1,
        2,
      );
      const ordered = orderBySeat(gameState.opponents ?? [], viewerSeat, seatCount);
      // Viewer first, then seats in order, so the last seat receives the last card.
      const seats: DealTarget[] = [{ id: 'self', selector: '#seat-self' }];
      for (const opponent of ordered) {
        seats.push({ id: opponent.playerId });
      }
      const perPlayer = (gameState.rulesetId ?? '').toUpperCase().includes('21') ? 21 : 13;
      const now = Date.now();
      const estDuration =
        gameState.dealDurationMs ??
        Math.max(0, seats.length * perPlayer - 1) * 120 + 460 + 280;
      const elapsedNow = serverElapsed ?? 0;
      setDealMaxStartAtMs(now + Math.max(0, MAX_DEAL_START_LAG_MS - elapsedNow));
      setDealEndsAtMs(now + Math.max(0, estDuration - elapsedNow));
      setDealTargets(seats);
      setDealtCounts({});
      setDealPlaying(true);
      useGameStore.getState().setDealInProgress(true);
      return;
    }

    // Already mid-hand or deal window expired (late join / background tab / refresh)
    if (status === 'IN_PROGRESS' && handLen > 0) {
      if (pendingFresh === gameState.tableId) {
        useGameStore.getState().setPendingFreshDealTableId(null);
      }
      dealPlayedKeyRef.current = key;
      setDealPlaying(false);
      useGameStore.getState().setDealInProgress(false);
      setDealtCounts(null);
      setDealMaxStartAtMs(null);
      setDealEndsAtMs(null);
    }
  }, [gameState]);

  React.useEffect(() => {
    if (!gameState?.tableId) {
      dealPlayedKeyRef.current = null;
      prevTableIdRef.current = null;
      prevStatusRef.current = null;
      prevDealNumberRef.current = null;
      clearDeclareFeedback();
      setDealPlaying(false);
      useGameStore.getState().setDealInProgress(false);
      setDealTargets([]);
      setDealtCounts(null);
      setDealMaxStartAtMs(null);
      setDealEndsAtMs(null);
    }
  }, [gameState?.tableId]);

  const handleLeaveTable = () => {
    cancelQuickMatch();
    void socketClient.leaveTableAndDisconnect();
  };

  const opponents = gameState?.opponents ?? [];
  const waitingForPlayers = gameState?.gameStatus === 'WAITING_FOR_PLAYERS';
  const [arrivalNotice, setArrivalNotice] = useState<string | null>(null);
  const [waitSeconds, setWaitSeconds] = useState(15);
  const seenOpponents = useRef<Set<string> | null>(null);
  const welcomePlayedTableRef = useRef<string | null>(null);
  const welcomeCompletedRoundRef = useRef<string | null>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    const tableKey = gameState?.tableId;
    const gameKey = gameState?.gameId ?? '';
    const status = gameState?.gameStatus;
    if (!tableKey || status !== 'WAITING_FOR_PLAYERS') {
      welcomePlayedTableRef.current = null;
      if (!tableKey || status === 'COMPLETED') {
        welcomeCompletedRoundRef.current = null;
        soundEngine.stopArenaWelcome();
      }
      return;
    }
    const waitRoundKey = `${tableKey}:${gameKey}`;
    if (welcomePlayedTableRef.current === waitRoundKey) return;
    if (soundEngine.isMuted() || !soundEngine.isVoiceEnabled()) return;

    const onWelcomeEnded = (endedNaturally: boolean) => {
      if (!mountedRef.current) return;
      welcomeCompletedRoundRef.current = waitRoundKey;
      const latest = useGameStore.getState().gameState;
      const activeTableGame = Boolean(
        latest && latest.tableId === tableKey && latest.gameStatus !== 'COMPLETED',
      );
      if (activeTableGame && (endedNaturally || latest!.gameStatus !== 'WAITING_FOR_PLAYERS')) {
        soundEngine.startBgMusic();
      }
    };

    const tryPlayWelcome = () => {
      if (welcomePlayedTableRef.current === waitRoundKey) return true;
      if (soundEngine.playArenaWelcome(onWelcomeEnded)) {
        welcomePlayedTableRef.current = waitRoundKey;
        soundEngine.startBgMusic();
        return true;
      }
      return false;
    };

    if (tryPlayWelcome()) return;

    const gestureEvents = ['click', 'pointerup', 'touchend', 'keydown'] as const;
    const onFirstGesture = () => {
      soundEngine.unlock();
      if (tryPlayWelcome()) {
        for (const evt of gestureEvents) {
          window.removeEventListener(evt, onFirstGesture, true);
        }
      }
    };
    for (const evt of gestureEvents) {
      window.addEventListener(evt, onFirstGesture, { capture: true, passive: true });
    }
    return () => {
      for (const evt of gestureEvents) {
        window.removeEventListener(evt, onFirstGesture, true);
      }
    };
  }, [gameState?.tableId, gameState?.gameId, gameState?.gameStatus, voiceOn]);

  useEffect(() => {
    const tableKey = gameState?.tableId;
    const gameKey = gameState?.gameId ?? '';
    const status = gameState?.gameStatus;
    if (!tableKey || status === 'COMPLETED') {
      soundEngine.stopBgMusic(true);
      return;
    }

    const waitRoundKey = `${tableKey}:${gameKey}`;
    const welcomeCompleted = welcomeCompletedRoundRef.current === waitRoundKey;

    if (status === 'DEALING' || status === 'IN_PROGRESS' || status === 'SHOWDOWN') {
      // Arm immediately; SoundEngine automatically holds table BGM while arena_welcome is active
      // and starts looping it as soon as welcome completes (or yields to gameplay) until COMPLETED.
      soundEngine.startBgMusic();
      return;
    }

    if (
      status === 'WAITING_FOR_PLAYERS' &&
      (welcomeCompleted || !soundEngine.isVoiceEnabled() || soundEngine.isArenaWelcomeActive())
    ) {
      soundEngine.startBgMusic();
    }
  }, [gameState?.tableId, gameState?.gameId, gameState?.gameStatus, voiceOn, bgmOn]);

  const serverWaitSec = gameState?.waitSecondsRemaining;
  useEffect(() => {
    if (!waitingForPlayers) return;
    const fallback = gameState?.tableId?.startsWith('TBL_PRV_') ? 5 : 15;
    setWaitSeconds(serverWaitSec != null ? Math.max(1, serverWaitSec) : fallback);
    const timer = window.setInterval(() => {
      setWaitSeconds((seconds) => (seconds > 1 ? seconds - 1 : 1));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [waitingForPlayers, gameState?.tableId, serverWaitSec]);

  useEffect(() => {
    if (!gameState || gameState.gameStatus !== 'WAITING_FOR_PLAYERS') {
      seenOpponents.current = null;
      setArrivalNotice(null);
      return;
    }
    const current = gameState.opponents ?? [];
    if (seenOpponents.current === null) {
      seenOpponents.current = new Set(current.map((opp) => opp.playerId));
      return;
    }
    const fresh = current.filter((opp) => !seenOpponents.current!.has(opp.playerId));
    for (const opp of fresh) seenOpponents.current.add(opp.playerId);
    if (fresh.length === 0) return;
    const name = fresh[fresh.length - 1].displayName || 'A player';
    soundEngine.play('join');
    setArrivalNotice(`${name} is added`);
  }, [gameState]);

  useEffect(() => {
    if (!arrivalNotice) return;
    const timer = window.setTimeout(() => setArrivalNotice(null), 1000);
    return () => window.clearTimeout(timer);
  }, [arrivalNotice]);

  const [eliminationNotice, setEliminationNotice] = useState<string | null>(null);
  const seenEliminatedRef = useRef<Set<string>>(new Set());

  useEffect(() => {
    const freshly = gameState?.freshlyEliminatedNames;
    if (!freshly || freshly.length === 0) return;
    const newlyEliminated = freshly.filter((name) => !seenEliminatedRef.current.has(name));
    if (newlyEliminated.length > 0) {
      for (const name of newlyEliminated) {
        seenEliminatedRef.current.add(name);
      }
      soundEngine.play('lose');
      setEliminationNotice(newlyEliminated.join(', '));
      const timer = window.setTimeout(() => setEliminationNotice(null), 4500);
      return () => window.clearTimeout(timer);
    }
  }, [gameState?.freshlyEliminatedNames]);

  const [dealNotice, setDealNotice] = useState<string | null>(null);
  const prevDealRef = useRef<number | null>(null);

  const rawRulesetId = (gameState?.rulesetId ?? lastGameConfig?.rulesetId ?? 'POINTS_13').toUpperCase();
  const entryFee = gameState?.stakeTier || lastGameConfig?.entryFee || 0;
  const maxSeats = lastGameConfig?.maxPlayers ?? Math.max(2, opponents.length + 1);
  const isPointsRummy = rawRulesetId.includes('POINT');
  const isRummy21 = rawRulesetId.includes('21');
  const cardsPerPlayer = isRummy21 ? 21 : 13;
  const leaveAfterDraw = !!gameState?.isMyTurn && gameState?.turnPhase === 'AWAITING_DISCARD';
  const leaveCountsAsDrop =
    gameState?.gameStatus === 'IN_PROGRESS' &&
    !leaveAfterDraw &&
    !rawRulesetId.includes('POOL') &&
    !rawRulesetId.includes('DEALS');
  const leaveOnFirstTurn = gameState?.firstDropAvailable
    ?? !(gameState?.hasTakenFirstTurn ?? ((gameState?.discardHistory?.length ?? 0) > 1));
  const leavePenalty = leaveCountsAsDrop
    ? (isRummy21 ? (leaveOnFirstTurn ? 30 : 60) : (leaveOnFirstTurn ? 20 : 40))
    : (isRummy21 ? 120 : 80);

  useEffect(() => {
    const curDeal = gameState?.dealNumber;
    if (!curDeal) return;
    if (prevDealRef.current !== null && curDeal > prevDealRef.current) {
      soundEngine.play('deal');
      const scheduled = rawRulesetId.includes('3') ? 3 : 2;
      const isPlayoff = rawRulesetId.includes('DEAL') && curDeal > scheduled;
      setDealNotice(
        isPlayoff
          ? `⚡ Sudden-Death Tie-Breaker Deal ${curDeal} Starting! ⚡`
          : `Deal ${curDeal} Starting`
      );
      const timer = window.setTimeout(() => setDealNotice(null), 3500);
      prevDealRef.current = curDeal;
      return () => window.clearTimeout(timer);
    }
    prevDealRef.current = curDeal;
  }, [gameState?.dealNumber, rawRulesetId]);

  let variantName = 'Point Rummy';
  if (rawRulesetId.includes('POOL')) {
    variantName = rawRulesetId.includes('201') ? 'Pool 201' : 'Pool 101';
  } else if (rawRulesetId.includes('DEAL')) {
    const scheduled = rawRulesetId.includes('3') ? 3 : 2;
    const dealsCount = gameState?.totalDeals ?? scheduled;
    const isTieBreaker = (gameState?.dealNumber ?? 1) > scheduled;
    variantName = isTieBreaker ? '⚡ Deals Playoff' : `${dealsCount} Deals`;
  } else if (isRummy21) {
    variantName = '21-Card Rummy';
  }

  const isMultiDeal = Boolean(
    gameState?.eliminationThreshold ||
    rawRulesetId.includes('POOL') ||
    rawRulesetId.includes('DEAL') ||
    (gameState?.totalDeals && gameState.totalDeals > 1)
  );

  const currencySym = formatCurrencySymbol(currency);
  const isPointsTable = isPointsRummy || isRummy21;
  const pointValue = entryFee / (isRummy21 ? 120 : 80);
  const stakeLabel = isPointsTable
    ? `${currencySym}${pointValue >= 1 ? pointValue.toFixed(0) : pointValue.toFixed(2)}/pt`
    : `Entry ${currencySym}${entryFee}`;

  const isScheduledTournament = Boolean(gameState?.tableId?.startsWith('TBL_TRN_'));
  const boardTheme = resolveTableBoardTheme(
    gameState?.rulesetId ?? lastGameConfig?.rulesetId,
    isScheduledTournament,
  );
  const isCashGame = !isScheduledTournament && entryFee > 0;
  const cashGameAmount = formatCompactRs(entryFee);
  const cashGameTitle = isPointsTable
    ? `Cash Game: ${currencySym}${cashGameAmount} (${currencySym}${pointValue >= 1 ? pointValue.toFixed(0) : pointValue.toFixed(2)}/pt)`
    : `Cash Game: ${currencySym}${cashGameAmount} Entry`;
  const playerLabel = displayName?.trim() || 'Player';
  const balanceLabel = walletBalance !== null ? `${currencySym}${formatCompactRs(walletBalance)}` : `${currencySym} —`;
  const leaveRupees = isPointsTable ? (leavePenalty * pointValue).toFixed(2) : null;

  const isSwitchingTournament = Boolean(tableId && tableId.startsWith('TBL_TRN_'));
  const isJoiningPrivateRoom = Boolean(tableId && tableId.startsWith('TBL_PRV_'));

  if (!gameState) {
    return (
      <div className="game-frame" style={{ display: 'grid', placeItems: 'center' }}>
        <div style={{ textAlign: 'center', color: '#e2e8f0', maxWidth: 360, padding: 16 }}>
          <div style={{ fontWeight: 800, fontSize: 18 }}>
            {resumeFailed
              ? 'Could not rejoin table'
              : tableTransitionMessage
                ? tableTransitionMessage
                : isSwitchingTournament
                  ? 'Joining Tournament Round…'
                  : isJoiningPrivateRoom
                    ? 'Joining Private Room…'
                    : resumePending
                      ? 'Rejoining your table…'
                      : 'Loading table…'}
          </div>
          <div style={{ marginTop: 8, fontSize: 13, color: '#94a3b8' }}>
            {resumeFailed
              ? 'The table may have ended, or the connection dropped. Return to lobby to play again.'
              : tableTransitionMessage
                ? 'Connecting to a fresh table — dealing cards in a moment.'
                : isSwitchingTournament
                  ? 'Connecting you to your round table — match will start automatically.'
                  : isJoiningPrivateRoom
                    ? 'Connecting all room players — cards deal once everyone joins.'
                    : 'Restoring your active hand — hang tight.'}
          </div>
          {resumeFailed && (
            <div style={{ display: 'flex', gap: 10, justifyContent: 'center', marginTop: 16 }}>
              <button
                type="button"
                onClick={() => {
                  setResumeFailed(false);
                  socketClient.joinNextTournamentTable();
                }}
                style={{
                  padding: '10px 18px',
                  borderRadius: 12,
                  border: '1px solid rgba(52,211,153,0.45)',
                  background: 'linear-gradient(135deg,#10b981,#059669)',
                  color: '#fff',
                  fontWeight: 800,
                  cursor: 'pointer',
                }}
              >
                Retry Connection
              </button>
              <button
                type="button"
                onClick={handleLeaveTable}
                style={{
                  padding: '10px 18px',
                  borderRadius: 12,
                  border: '1px solid rgba(251,191,36,0.45)',
                  background: 'linear-gradient(135deg,#f59e0b,#d97706)',
                  color: '#111',
                  fontWeight: 800,
                  cursor: 'pointer',
                }}
              >
                Back to lobby
              </button>
            </div>
          )}
        </div>
        <InsufficientBalanceModal
          info={insufficientBalanceInfo}
          onClose={() => setInsufficientBalanceInfo(null)}
        />
      </div>
    );
  }

  const isConnected = connectionStatus === 'CONNECTED';
  const showOfflineBanner =
    connectionStatus === 'DISCONNECTED' ||
    connectionStatus === 'RECONNECTING' ||
    (connectionStatus === 'CONNECTING' && Boolean(gameState));

  return (
    <div className="game-frame game-frame--board-only">
      {showOfflineBanner && (
        <div className="board-offline-toast" role="alert" aria-live="assertive">
          <WifiOff size={15} strokeWidth={2.4} aria-hidden />
          <span>
            {connectionStatus === 'DISCONNECTED'
              ? 'No internet · Reconnecting…'
              : 'Connection lost · Reconnecting…'}
          </span>
          {gameState.gameStatus === 'IN_PROGRESS' && !gameState.viewerDropped && !gameState.viewerIsEliminated && (
            <span className="board-offline-toast-sub">Auto-play on timeout</span>
          )}
        </div>
      )}

      {errorMessage && (
        <div
          className="board-error-toast"
          style={showOfflineBanner ? { top: 52 } : undefined}
        >
          <AlertCircle size={16} />
          <span>{errorMessage}</span>
        </div>
      )}

      {waitingForPlayers && arrivalNotice && (
        <div className="board-arrival-toast" role="status">
          {arrivalNotice}
        </div>
      )}

      {dealNotice && (
        <div className="board-arrival-toast" style={{ borderColor: 'rgba(251, 191, 36, 0.7)', color: '#fef08a' }} role="status">
          🃏 {dealNotice}
        </div>
      )}

      <main
        className={`casino-table${dealPlaying ? ' deal-in-progress' : ''}`}
        style={resultModalOpen ? { visibility: 'hidden', pointerEvents: 'none' } : undefined}
      >
        <div
          className="casino-table-stage"
          id="game-felt-table"
          data-board-theme={boardTheme.theme}
        >
          <CasinoTableSurface theme={boardTheme.theme} />
          <DealerStage posterSrc="/dealer.webp" />
          {waitingForDeclareFeedback && declareFeedback.kind && (
            <div
              className={`board-declare-toast ${declareFeedback.kind === 'VALID_SHOW'
                ? 'board-declare-toast--valid'
                : 'board-declare-toast--wrong'
                }`}
              role="status"
            >
              {declareFeedback.kind === 'VALID_SHOW'
                ? 'Valid Show! Rummy! Yes!'
                : 'Wrong Show! You showed wrong card'}
            </div>
          )}

          {eliminationNotice && (
            <div className="board-elimination-toast" role="status">
              <span className="board-elimination-icon">💀</span>
              <div className="board-elimination-content">
                <strong>PLAYER ELIMINATED!</strong>
                <span>{eliminationNotice} crossed point threshold!</span>
              </div>
            </div>
          )}

          {/* Top table plate — player profile, cash stake, and live status icon */}
          <div className="board-hud" aria-label="Table status">
            <div className="board-info-plate">
              <div className="board-info-row">
                <div className="board-info-player" title={`${playerLabel} · Wallet ${balanceLabel}`}>
                  <span className="board-info-avatar">
                    <img
                      className="board-info-avatar-img"
                      src={photoForCharacter(avatarId)}
                      alt={playerLabel}
                      draggable={false}
                    />
                  </span>
                  <div className="board-info-player-meta">
                    <span className="board-info-player-name">{playerLabel}</span>
                    <span className="board-info-player-balance" aria-label={`Wallet balance ${balanceLabel}`}>
                      <Wallet size={10} strokeWidth={2.2} aria-hidden />
                      <span>{balanceLabel}</span>
                    </span>
                  </div>
                </div>
                {isMultiDeal && (
                  <>
                    <span className="board-info-sep" aria-hidden />
                    <span className="board-info-deal">
                      <span className="board-info-deal-full">
                        {rawRulesetId.includes('DEAL') && (gameState?.dealNumber ?? 1) > (gameState?.totalDeals ?? 2) ? (
                          <span style={{ color: '#fbbf24', fontWeight: 900 }}>⚡ TIE-BREAKER DEAL ⚡</span>
                        ) : (
                          `DEAL ${gameState?.dealNumber ?? 1}${gameState?.totalDeals ? ` OF ${gameState.totalDeals}` : ''}`
                        )}
                      </span>
                      <span className="board-info-deal-short">
                        {rawRulesetId.includes('DEAL') && (gameState?.dealNumber ?? 1) > (gameState?.totalDeals ?? 2) ? (
                          <span style={{ color: '#fbbf24', fontWeight: 900 }}>⚡ PLAYOFF</span>
                        ) : (
                          `D${gameState?.dealNumber ?? 1}${gameState?.totalDeals ? `/${gameState.totalDeals}` : ''}`
                        )}
                      </span>
                    </span>
                  </>
                )}
                {isCashGame && (
                  <>
                    <span className="board-info-sep" aria-hidden />
                    <div className="board-info-cash" title={cashGameTitle} aria-label={cashGameTitle}>
                      <span className="board-info-cash-label">
                        <span className="board-info-cash-label-full">CASH GAME</span>
                        <span className="board-info-cash-label-short">GAME</span>
                      </span>
                      <span className="board-info-cash-amt">{currencySym}{cashGameAmount}</span>
                    </div>
                  </>
                )}
                <span
                  className={`board-info-live${isConnected ? ' ok' : ' offline'}`}
                  role="status"
                  title={isConnected ? 'Live · Connected' : 'No internet · Reconnecting…'}
                  aria-label={isConnected ? 'Live' : 'Offline — Reconnecting'}
                >
                  {isConnected ? (
                    <Wifi size={12} strokeWidth={2.4} aria-hidden />
                  ) : (
                    <WifiOff size={12} strokeWidth={2.4} aria-hidden />
                  )}
                </span>
              </div>
            </div>
            <div className="board-hud-right">
              {isMultiDeal && (
                <button
                  id="btn-pool-scoreboard"
                  type="button"
                  onClick={() => {
                    soundEngine.play('click');
                    setScoreboardOpen(true);
                  }}
                  className="board-hud-scores-btn"
                  title="Scoreboard"
                >
                  Scores
                </button>
              )}
              {simulatedLandscape && (
                <button
                  id="btn-table-flip"
                  type="button"
                  onClick={() => {
                    soundEngine.play('click');
                    toggleFlip();
                  }}
                  className="board-hud-menu board-hud-flip-btn"
                  title="Flip orientation 180°"
                  aria-label="Flip screen 180 degrees"
                >
                  <RotateCw size={15} />
                </button>
              )}
              <SoundToggle compact />
              <FullscreenToggle compact />
              <button
                id="btn-table-menu"
                type="button"
                onClick={() => {
                  soundEngine.play('click');
                  setMenuOpen(true);
                }}
                className="board-hud-menu"
                title="Table Menu"
              >
                <Menu size={16} />
              </button>
            </div>
          </div>

          {/* Perimeter Seating (Distributed around the oval table rail) */}
          <div className="table-perimeter-seats" aria-label="Opponents">
            {(() => {
              const waiting = gameState.gameStatus === 'WAITING_FOR_PLAYERS';
              const viewerSeat = gameState.viewerSeatIndex ?? 0;
              const slotCount = waiting ? Math.max(1, maxSeats - 1) : opponents.length;
              const slots = waiting
                ? Array.from({ length: slotCount }, (_, index) => {
                  const seatIndex = (viewerSeat + 1 + index) % Math.max(maxSeats, 2);
                  return {
                    key: `seat-${seatIndex}`,
                    seatIndex,
                    player: opponents.find((opp) => opp.seatIndex === seatIndex),
                    position: getPerimeterPosition(index, slotCount),
                  };
                })
                : orderBySeat(opponents, viewerSeat, Math.max(maxSeats, opponents.length + 1)).map(
                  (opp, index, ordered) => ({
                    key: opp.playerId,
                    seatIndex: opp.seatIndex,
                    player: opp,
                    position: getPerimeterPosition(index, ordered.length),
                  }),
                );
              if (!waiting && slots.length === 0) {
                return (
                  <div className="opponent-waiting-pod">
                    <div className="opponent-waiting-dot" />
                    Waiting for opponents…
                  </div>
                );
              }
              return slots.map((slot) => (
                <OpponentSeat
                  key={slot.key}
                  player={slot.player}
                  activePlayerId={gameState.activePlayerId}
                  turnDeadline={gameState.turnDeadline}
                  seatNumber={slot.seatIndex}
                  gameStatus={gameState.gameStatus}
                  position={slot.position}
                  displayCount={
                    dealPlaying && slot.player
                      ? (dealtCounts?.[slot.player.playerId] ?? 0)
                      : undefined
                  }
                />
              ));
            })()}
          </div>

          {/* Table Center (Closed Deck, Wild Joker, Discard Pile, Finish Slot) */}
          <section className="table-center-wrap" aria-label="Table Center">
            <TableCenter />
            {waitingForPlayers && (
              <div className="join-wait" role="status">
                <div className="join-wait-sec">
                  {waitSeconds}
                  <span>s</span>
                </div>
                <div className="join-wait-copy">
                  <p className="join-wait-kicker">Players are joining</p>
                  <p className="join-wait-line">Game starts when the table is full</p>
                </div>
              </div>
            )}
          </section>

          {/* Bottom Station: Player Hand & Action Controls */}
          <section className="table-player-station" aria-label="Player Station">
            <PlayerHand arrivingCount={dealPlaying ? (dealtCounts?.self ?? 0) : undefined} />
            <ActionControls />
          </section>

          <DealAnimation
            active={dealPlaying}
            targets={dealTargets}
            cardsPerPlayer={cardsPerPlayer}
            dealMaxStartAtMs={dealMaxStartAtMs}
            dealEndsAtMs={dealEndsAtMs}
            onCardLanded={(targetId) => {
              setDealtCounts((prev) => {
                if (prev == null) return prev;
                return { ...prev, [targetId]: (prev[targetId] ?? 0) + 1 };
              });
            }}
            onComplete={() => {
              setDealPlaying(false);
              useGameStore.getState().setDealInProgress(false);
              useGameStore.getState().setPendingFreshDealTableId(null);
              setDealtCounts(null);
              setDealMaxStartAtMs(null);
              setDealEndsAtMs(null);
              if (useGameStore.getState().gameState?.isMyTurn) {
                soundEngine.playTurnPrompt(true);
              }
            }}
          />

          <TurnCardFlightLayer gameState={gameState} dealPlaying={dealPlaying} />
        </div>
      </main>

      <Suspense fallback={null}>
        <GameResultModal
          isOpen={resultModalOpen}
          onOpenScoreboard={() => setScoreboardOpen(true)}
        />

        <PoolScoreboardModal
          isOpen={scoreboardOpen}
          onClose={() => setScoreboardOpen(false)}
        />

        <InsufficientBalanceModal
          info={insufficientBalanceInfo}
          onClose={() => setInsufficientBalanceInfo(null)}
        />
      </Suspense>

      {/* Combined Table Details & Safe Leave Modal */}
      {menuOpen && (
        <div
          className="royal-dialog-backdrop"
          role="presentation"
          onClick={() => setMenuOpen(false)}
        >
          <div
            className="royal-dialog-card"
            role="dialog"
            aria-label="Table Details & Leave Confirmation"
            onClick={(e) => e.stopPropagation()}
            onWheel={modalScroll.onWheel}
            onTouchStart={modalScroll.onTouchStart}
            onTouchMove={modalScroll.onTouchMove}
          >
            <button
              type="button"
              className="royal-dialog-close"
              onClick={() => {
                soundEngine.play('click');
                setMenuOpen(false);
              }}
              aria-label="Close"
            >
              <X size={18} />
            </button>

            <div className="royal-dialog-header">
              <div className="royal-dialog-crest-wrap">
                <div className="royal-dialog-crest-glow" />
                <div className="royal-dialog-crest-badge">
                  <LogOut size={26} color="#fbbf24" style={{ transform: 'translateX(-1px)' }} />
                </div>
              </div>

              <h3 className="royal-dialog-title">
                {(gameState?.gameStatus === 'IN_PROGRESS' || gameState?.gameStatus === 'SHOWDOWN') && !gameState?.viewerDropped
                  ? 'Leave Active Table?'
                  : 'Table Details'}
              </h3>
              <p className="royal-dialog-subtitle">
                {(gameState?.gameStatus === 'IN_PROGRESS' || gameState?.gameStatus === 'SHOWDOWN') && !gameState?.viewerDropped
                  ? (leaveCountsAsDrop
                    ? 'Your hand is currently live. Leaving now counts as a drop (unlost stake settles when hand ends).'
                    : !isPointsTable && entryFee > 0 && !isScheduledTournament
                      ? `Leaving a live table forfeits your ${currencySym}${entryFee.toFixed(2)} entry fee to the prize pool (no partial refund).`
                      : 'Your hand is currently live. Leaving the table mid-game will forfeit the round.')
                  : gameState?.viewerDropped
                    ? gameState?.viewerWrongShow
                      ? (isPointsTable && entryFee > 0
                        ? 'Your declaration was invalid (wrong show). You can leave now — any remaining stake settles once the hand ends.'
                        : 'Your declaration was invalid (wrong show). You can safely leave the table now.')
                      : (isPointsTable && entryFee > 0
                        ? 'You have dropped this hand. You can leave now — any unlost stake is refunded once the hand ends.'
                        : 'You have dropped this hand. You can safely leave the table now.')
                    : 'Game has not started yet. You can leave now without any penalty.'}
              </p>
            </div>

            <div
              className="royal-dialog-body"
              onWheel={modalScroll.onWheel}
              onTouchStart={modalScroll.onTouchStart}
              onTouchMove={modalScroll.onTouchMove}
            >
              <div className="table-menu-badge-wrap" style={{ display: 'flex', justifyContent: 'center' }}>
                <span className="table-menu-name">
                  ♠ {variantName} · {maxSeats} Players
                </span>
              </div>

              <div className="table-menu-rows" style={{ textAlign: 'left' }}>
                {isPointsTable ? (
                  <div className="table-menu-row">
                    <span>Point value</span>
                    <span className="table-menu-value--gold">{stakeLabel}</span>
                  </div>
                ) : (
                  <div className="table-menu-row">
                    <span>Entry fee</span>
                    <span className="table-menu-value--gold">{currencySym}{entryFee.toFixed(2)}</span>
                  </div>
                )}
                <div className="table-menu-row">
                  <span>Table ID</span>
                  <span className="table-menu-id">{gameState?.tableId ?? 'T1'}</span>
                </div>
                {[
                  {
                    label: 'Card Callouts',
                    enabled: voiceOn,
                    onClick: () => {
                      const next = soundEngine.toggleVoice();
                      setVoiceOn(next);
                      soundEngine.play('click');
                    },
                  },
                  {
                    label: 'Background Music',
                    enabled: bgmOn,
                    onClick: () => {
                      soundEngine.unlock();
                      const next = soundEngine.toggleBgMusic();
                      setBgmOn(next);
                      soundEngine.play('click');
                    },
                  },
                ].map(({ label, enabled, onClick }) => (
                  <div key={label} className="table-menu-row">
                    <span>{label}</span>
                    <button
                      type="button"
                      style={{
                        padding: '4px 12px',
                        borderRadius: 999,
                        border: `1px solid ${enabled ? 'rgba(52, 211, 153, 0.55)' : 'rgba(255, 255, 255, 0.18)'}`,
                        background: enabled ? 'rgba(16, 185, 129, 0.18)' : 'rgba(255, 255, 255, 0.06)',
                        color: enabled ? '#6ee7b7' : '#cbd5e1',
                        fontSize: 12,
                        fontWeight: 700,
                        cursor: 'pointer',
                      }}
                      onClick={onClick}
                      aria-pressed={enabled}
                    >
                      {enabled ? 'On' : 'Off'}
                    </button>
                  </div>
                ))}
                {(gameState?.gameStatus === 'IN_PROGRESS' || gameState?.gameStatus === 'SHOWDOWN') && gameState?.viewerStatus === 'ACTIVE' && (
                  <div className="table-menu-row">
                    <div className="table-menu-penalty-copy">
                      <span className="table-menu-penalty-title">
                        {leaveCountsAsDrop ? 'Drop Penalty' : 'Forfeit Penalty'}
                      </span>
                      <span className="table-menu-penalty-sub">
                        {leaveCountsAsDrop
                          ? (leaveOnFirstTurn ? 'First drop points will apply' : 'Middle drop points will apply')
                          : 'Max penalty points will apply'}
                        {leaveRupees !== null && ` · You lose ${currencySym}${leaveRupees}`}
                      </span>
                    </div>
                    <span className="table-menu-value--penalty">+{leavePenalty} PTS</span>
                  </div>
                )}
              </div>
            </div>

            <div className="royal-dialog-actions">
              <button
                type="button"
                className="royal-btn-gold"
                onClick={() => {
                  soundEngine.play('click');
                  setMenuOpen(false);
                }}
              >
                Resume Game
              </button>
              <button
                type="button"
                className="royal-btn-danger"
                onClick={() => {
                  setMenuOpen(false);
                  handleLeaveTable();
                }}
              >
                <LogOut size={16} />
                Leave Table
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
