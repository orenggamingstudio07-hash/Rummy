import { soundEngine } from './soundEngine';

export type DeclareFeedbackKind = 'VALID_SHOW' | 'WRONG_SHOW';

export interface DeclareFeedbackState {
  holdActive: boolean;
  kind: DeclareFeedbackKind | null;
  roundKey: string | null;
}

const INITIAL_STATE: DeclareFeedbackState = {
  holdActive: false,
  kind: null,
  roundKey: null,
};

const VALID_SHOW_HOLD_MAX_MS = 3000;
const WRONG_SHOW_HOLD_MAX_MS = 2800;
const POST_VOICE_BEAT_MS = 160;
const MAX_ANNOUNCED_KEYS = 24;

let state: DeclareFeedbackState = INITIAL_STATE;
const listeners = new Set<() => void>();
const announcedKeys: string[] = [];
let activeToken = 0;
let safetyTimer: ReturnType<typeof setTimeout> | null = null;
let releaseTimer: ReturnType<typeof setTimeout> | null = null;

function emit(): void {
  listeners.forEach((listener) => {
    try {
      listener();
    } catch {
      // ignore subscriber error
    }
  });
}

function clearTimers(): void {
  if (safetyTimer !== null) {
    clearTimeout(safetyTimer);
    safetyTimer = null;
  }
  if (releaseTimer !== null) {
    clearTimeout(releaseTimer);
    releaseTimer = null;
  }
}

function hasAnnounced(tag: string): boolean {
  return announcedKeys.includes(tag);
}

function markAnnounced(tag: string): void {
  if (hasAnnounced(tag)) return;
  announcedKeys.push(tag);
  if (announcedKeys.length > MAX_ANNOUNCED_KEYS) {
    announcedKeys.shift();
  }
}

function isTabHidden(): boolean {
  return typeof document !== 'undefined' && document.hidden;
}

function releaseHold(token: number, delayMs: number): void {
  if (token !== activeToken || !state.holdActive) return;
  if (delayMs > 0) {
    if (releaseTimer !== null) return;
    releaseTimer = setTimeout(() => {
      releaseTimer = null;
      releaseHold(token, 0);
    }, delayMs);
    return;
  }
  clearTimers();
  state = { holdActive: false, kind: state.kind, roundKey: state.roundKey };
  emit();
}

function startFeedback(
  kind: DeclareFeedbackKind,
  roundKey: string,
  maxHoldMs: number,
  playAudio: (onEnded: () => void) => void,
): boolean {
  const tag = `${kind}:${roundKey}`;
  if (hasAnnounced(tag)) return false;
  markAnnounced(tag);

  const canPlayVoice =
    typeof window !== 'undefined' &&
    !soundEngine.isMuted() &&
    soundEngine.isVoiceEnabled() &&
    !isTabHidden();

  clearTimers();
  const token = ++activeToken;
  let endedSynchronously = false;

  if (canPlayVoice) {
    state = { holdActive: true, kind, roundKey };
    emit();
    safetyTimer = setTimeout(() => {
      releaseHold(token, 0);
    }, maxHoldMs);
  } else {
    state = { holdActive: false, kind, roundKey };
    emit();
  }

  playAudio(() => {
    endedSynchronously = true;
    if (canPlayVoice) {
      releaseHold(token, POST_VOICE_BEAT_MS);
    }
  });

  if (canPlayVoice && endedSynchronously && releaseTimer === null) {
    releaseHold(token, POST_VOICE_BEAT_MS);
  }

  return true;
}

/** Announce player's valid declaration with voice + short pre-result hold. */
export function triggerValidShowFeedback(roundKey: string): boolean {
  return startFeedback('VALID_SHOW', roundKey, VALID_SHOW_HOLD_MAX_MS, (onEnded) => {
    soundEngine.playValidShow(onEnded);
  });
}

/** Announce player's wrong declaration with error cue, voice, and pre-result hold. */
export function triggerWrongShowFeedback(roundKey: string): boolean {
  return startFeedback('WRONG_SHOW', roundKey, WRONG_SHOW_HOLD_MAX_MS, (onEnded) => {
    soundEngine.play('error');
    soundEngine.playWrongShow(onEnded);
  });
}

/** Clear active pre-result feedback (e.g. when leaving table). */
export function clearDeclareFeedback(resetHistory = false): void {
  activeToken += 1;
  clearTimers();
  if (resetHistory) {
    announcedKeys.length = 0;
  }
  if (state.holdActive || state.kind !== null || state.roundKey !== null) {
    state = INITIAL_STATE;
    emit();
  }
}

export function getDeclareFeedbackSnapshot(): DeclareFeedbackState {
  return state;
}

export function subscribeDeclareFeedback(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}
