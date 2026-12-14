import type { CardInstance } from '../types/game';
import { resolveCardVoiceSlug, resolveVoiceClipUrl, VOICE_EXTRA_SLUGS } from '../utils/cardVoice';

/**
 * Lightweight Web Audio + sample sound engine with casino SFX and voice callouts.
 */

type SoundName =
  | 'click'
  | 'oldClick'
  | 'select'
  | 'draw'
  | 'pickOpen'
  | 'throw'
  | 'land'
  | 'discard'
  | 'drop'
  | 'pureSeq'
  | 'group'
  | 'sort'
  | 'turn'
  | 'win'
  | 'lose'
  | 'error'
  | 'match'
  | 'deal'
  | 'tick'
  | 'modal'
  | 'join'
  | 'declare';

type MusicTrackId = 'lobby' | 'table';

interface MusicTrackConfig {
  url: string;
  baseVolume: number;
  duckVolume: number;
  startOffsetSec: number;
}

const MUTE_KEY = 'rummy_sound_muted';
const VOICE_KEY = 'rummy_voice_enabled';
const BGM_KEY = 'rummy_bgm_enabled';

const MUSIC_TRACKS: Record<MusicTrackId, MusicTrackConfig> = {
  lobby: {
    url: '/sounds/lobby_music.mp3',
    baseVolume: 0.24,
    duckVolume: 0.08,
    startOffsetSec: 0.28,
  },
  table: {
    url: '/sounds/bg_music.mp3',
    baseVolume: 0.22,
    duckVolume: 0.07,
    startOffsetSec: 0.18,
  },
};

const SOUND_FILES = {
  'coin-click': ['/sounds/mixkit-arcade-game-jump-coin-216.wav'],
  'win': [
    encodeURI('/sounds/u_ss015dykrt-brass-fanfare-with-timpani-and-winchimes-reverberated-146260 (1).mp3'),
    '/sounds/u_ss015dykrt-brass-fanfare-with-timpani-and-winchimes-reverberated-146260 (1).mp3',
  ],
  'lose': ['/sounds/mixkit-player-losing-or-failing-2042.wav'],
  'deal-1': ['/sounds/card-deal.wav', '/sounds/card-deal.mp3'],
  'deal-2': ['/sounds/card-deal-2.wav', '/sounds/card-deal-2.mp3'],
  'slide-1': ['/sounds/card-slide.wav', '/sounds/card-slide.mp3'],
  'slide-2': ['/sounds/card-slide-2.wav', '/sounds/card-slide-2.mp3'],
  'fan': ['/sounds/card-fan.wav', '/sounds/card-fan.mp3'],
  'pickOpen': ['/sounds/card-pick-open.wav'],
  'drop': ['/sounds/card-drop.wav'],
  'pureSeq': ['/sounds/pure-sequence.wav'],
  'declare': ['/sounds/alphix-game-over-417465.mp3'],
} as const;

class SoundEngine {
  private ctx: AudioContext | null = null;
  private muted = false;
  private unlocked = false;
  private sampleBuffers: Map<string, AudioBuffer> = new Map();
  private samplesLoading = false;
  private noiseBuffer: AudioBuffer | null = null;
  private coinAudioPool: HTMLAudioElement[] = [];
  private coinAudioIndex = 0;
  private winAudio: HTMLAudioElement | null = null;
  private loseAudio: HTMLAudioElement | null = null;
  private declareAudio: HTMLAudioElement | null = null;
  private lastWinPlay = 0;
  private lastLosePlay = 0;
  private lastDeclarePlay = 0;
  private lastSoundTimes: Partial<Record<SoundName, number>> = {};
  private voiceEnabled = true;
  private bgMusicEnabled = true;
  private musicAudios: Partial<Record<MusicTrackId, HTMLAudioElement>> = {};
  private musicPlayTokens: Record<MusicTrackId, number> = { lobby: 0, table: 0 };
  private musicWanted: MusicTrackId | null = null;
  private musicVisibilityAttached = false;
  private musicUnlockRetryHandler: (() => void) | null = null;
  private musicReleaseTimers: Record<MusicTrackId, ReturnType<typeof setTimeout> | null> = {
    lobby: null,
    table: null,
  };
  private bgTempDuckUntilMs = 0;
  private bgDuckTimer: ReturnType<typeof setTimeout> | null = null;
  private voiceBuffers: Map<string, AudioBuffer> = new Map();
  private voiceLoading: Map<string, Promise<AudioBuffer | null>> = new Map();
  private voicePreloadStarted = false;
  private activeVoiceSource: AudioBufferSourceNode | null = null;
  private activeVoiceAudio: HTMLAudioElement | null = null;
  private activeVoiceBusy = false;
  private activeVoiceOnEnded: ((endedNaturally: boolean) => void) | null = null;
  private activeVoiceSlug: string | null = null;
  private declareVoiceActive = false;
  private voiceQueue: Array<{ slug: string; volume: number; onPlay?: () => void }> = [];
  private voiceToken = 0;

  constructor() {
    try {
      this.muted = localStorage.getItem(MUTE_KEY) === '1';
      this.voiceEnabled = localStorage.getItem(VOICE_KEY) !== '0';
      this.bgMusicEnabled = localStorage.getItem(BGM_KEY) !== '0';
    } catch {
      this.muted = false;
      this.voiceEnabled = true;
      this.bgMusicEnabled = true;
    }

    // Pre-initialize HTML5 audio fallback pool for instant zero-latency clicks & end-game sounds
    if (typeof Audio !== 'undefined') {
      try {
        for (let i = 0; i < 4; i++) {
          const a = new Audio('/sounds/mixkit-arcade-game-jump-coin-216.wav');
          a.volume = 0.65;
          this.coinAudioPool.push(a);
        }
        this.winAudio = new Audio(
          encodeURI('/sounds/u_ss015dykrt-brass-fanfare-with-timpani-and-winchimes-reverberated-146260 (1).mp3')
        );
        this.winAudio.volume = 0.8;
        this.loseAudio = new Audio('/sounds/mixkit-player-losing-or-failing-2042.wav');
        this.loseAudio.volume = 0.75;
        this.declareAudio = new Audio('/sounds/alphix-game-over-417465.mp3');
        this.declareAudio.volume = 0.85;
      } catch {
        // ignore
      }
    }

    // Automatically preload Web Audio sample buffers as soon as possible
    if (typeof window !== 'undefined') {
      setTimeout(() => this.preloadSamples(), 0);
    }
  }

  isMuted(): boolean {
    return this.muted;
  }

  setMuted(muted: boolean): void {
    this.muted = muted;
    if (muted) this.stopActiveVoice();
    this.syncMusic();
    try {
      localStorage.setItem(MUTE_KEY, muted ? '1' : '0');
    } catch {
      // ignore
    }
    if (!muted) this.play('click');
  }

  toggleMute(): boolean {
    this.setMuted(!this.muted);
    return this.muted;
  }

  isVoiceEnabled(): boolean {
    return this.voiceEnabled;
  }

  setVoiceEnabled(enabled: boolean): void {
    this.voiceEnabled = enabled;
    if (!enabled) this.stopActiveVoice();
    this.syncMusic();
    try {
      localStorage.setItem(VOICE_KEY, enabled ? '1' : '0');
    } catch {
      // ignore
    }
    if (enabled && !this.muted) this.play('click');
  }

  toggleVoice(): boolean {
    this.setVoiceEnabled(!this.voiceEnabled);
    return this.voiceEnabled;
  }

  isBgMusicEnabled(): boolean {
    return this.bgMusicEnabled;
  }

  setBgMusicEnabled(enabled: boolean): void {
    this.bgMusicEnabled = enabled;
    if (!enabled) {
      this.pauseMusicAudio('lobby', true);
      this.pauseMusicAudio('table', true);
    } else {
      this.syncMusic();
    }
    try {
      localStorage.setItem(BGM_KEY, enabled ? '1' : '0');
    } catch {
      // ignore
    }
    if (enabled && !this.muted) this.play('click');
  }

  toggleBgMusic(): boolean {
    this.setBgMusicEnabled(!this.bgMusicEnabled);
    return this.bgMusicEnabled;
  }

  private finishActiveVoiceCallback(endedNaturally: boolean): void {
    const cb = this.activeVoiceOnEnded;
    this.activeVoiceOnEnded = null;
    this.activeVoiceSlug = null;
    this.declareVoiceActive = false;
    if (cb) {
      try {
        cb(endedNaturally);
      } catch {
        // ignore listener errors
      }
    }
  }

  private stopActiveVoice(clearQueue = true): void {
    this.voiceToken++;
    this.activeVoiceBusy = false;
    if (clearQueue) {
      this.voiceQueue = [];
    }
    this.finishActiveVoiceCallback(false);
    if (this.activeVoiceSource) {
      try {
        this.activeVoiceSource.onended = null;
        this.activeVoiceSource.stop();
      } catch {
        // already ended
      }
      this.activeVoiceSource = null;
    }
    if (this.activeVoiceAudio) {
      try {
        this.activeVoiceAudio.onended = null;
        this.activeVoiceAudio.onerror = null;
        this.activeVoiceAudio.pause();
        this.activeVoiceAudio.currentTime = 0;
      } catch {
        // ignore
      }
      this.activeVoiceAudio = null;
    }
    this.syncMusic();
  }

  private flushQueuedVoice(): void {
    const next = this.voiceQueue.shift();
    if (next && !this.muted && this.voiceEnabled) {
      next.onPlay?.();
      this.playVoiceClip(next.slug, next.volume, false);
    }
  }

  private loadVoiceBuffer(slug: string, ctx: AudioContext): Promise<AudioBuffer | null> {
    const cached = this.voiceBuffers.get(slug);
    if (cached) return Promise.resolve(cached);
    const pending = this.voiceLoading.get(slug);
    if (pending) return pending;

    const task = fetch(resolveVoiceClipUrl(slug))
      .then((resp) => (resp.ok ? resp.arrayBuffer() : null))
      .then((buf) => (buf ? ctx.decodeAudioData(buf) : null))
      .then((decoded) => {
        if (decoded) this.voiceBuffers.set(slug, decoded);
        return decoded;
      })
      .catch(() => null)
      .finally(() => {
        this.voiceLoading.delete(slug);
      });

    this.voiceLoading.set(slug, task);
    return task;
  }

  /** Preload voice clips lazily once user has interacted at the table. */
  preloadVoicePack(): void {
    if (this.voicePreloadStarted || !this.voiceEnabled || this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    this.voicePreloadStarted = true;

    const extraSlugs: string[] = [...VOICE_EXTRA_SLUGS];
    const cardSlugs: string[] = [];
    const ranks = ['ace', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'jack', 'queen', 'king'];
    const suits = ['spades', 'hearts', 'diamonds', 'clubs'];
    for (const r of ranks) {
      for (const s of suits) {
        cardSlugs.push(`${r}_of_${s}`);
      }
    }

    const pumpBatch = (list: string[], cursor: number, batchSize: number, delayMs: number, onDone?: () => void) => {
      if (cursor >= list.length) {
        onDone?.();
        return;
      }
      const batch = list.slice(cursor, cursor + batchSize);
      const nextCursor = cursor + batchSize;
      void Promise.all(batch.map((slug) => this.loadVoiceBuffer(slug, ctx))).then(() => {
        if (nextCursor < list.length) {
          setTimeout(() => pumpBatch(list, nextCursor, batchSize, delayMs, onDone), delayMs);
        } else {
          onDone?.();
        }
      });
    };

    // Prioritize urgent dealer callouts (11 clips); stagger the 52 card callouts lazily after table entry
    setTimeout(() => {
      pumpBatch(extraSlugs, 0, 4, 150, () => {
        setTimeout(() => pumpBatch(cardSlugs, 0, 2, 250), 1500);
      });
    }, 120);
  }

  /** Queue a voice clip to play immediately if idle, or strictly in FIFO order after current clips. */
  queueVoiceClip(slug: string, volume = 0.74, onPlay?: () => void): void {
    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') return;
    if (this.activeVoiceBusy || this.activeVoiceSource || this.activeVoiceAudio) {
      if (this.voiceQueue.length >= 4) {
        this.voiceQueue.shift();
      }
      this.voiceQueue.push({ slug, volume, onPlay });
      return;
    }
    onPlay?.();
    this.playVoiceClip(slug, volume, false);
  }

  /** Play the "Your turn" chime + voice clip, queuing cleanly after any preceding card/drop voice. */
  playTurnPrompt(queueAfterVoice = false): void {
    if (this.muted || typeof window === 'undefined') return;
    const hasPendingVoice =
      this.voiceEnabled &&
      (this.activeVoiceBusy ||
        this.activeVoiceSource !== null ||
        this.activeVoiceAudio !== null ||
        this.voiceQueue.length > 0);
    if (!queueAfterVoice || !hasPendingVoice) {
      this.play('turn');
      return;
    }
    this.voiceQueue = this.voiceQueue.filter((item) => item.slug !== 'your_turn');
    this.queueVoiceClip('your_turn', 0.82, () => {
      if (this.muted) return;
      const ctx = this.ensureCtx();
      if (ctx) {
        if (ctx.state === 'suspended') void ctx.resume();
        this.chord(ctx, [440, 554], 0.16, 0.08);
      }
    });
  }

  /** Play a gentle last-seconds voice reminder to discard a card before timeout. */
  playDiscardReminder(): void {
    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') return;
    this.voiceQueue = this.voiceQueue.filter((item) => item.slug !== 'please_discard');
    this.queueVoiceClip('please_discard', 0.84);
  }

  /** Announce that the player showed a valid declaration ("Valid show! Rummy! Yes!"). */
  playValidShow(onEnded?: () => void): void {
    if (this.muted) {
      onEnded?.();
      return;
    }
    const ctx = this.ensureCtx();
    if (ctx) {
      if (ctx.state === 'suspended') void ctx.resume();
      this.chord(ctx, [523.25, 659.25, 783.99, 1046.5], 0.16, 0.055);
    }
    this.playVoiceClip('valid_show', 0.92, true, onEnded);
  }

  /** Announce that the player showed an invalid / wrong declaration. */
  playWrongShow(onEnded?: () => void): void {
    this.playVoiceClip('wrong_show', 0.9, true, onEnded);
  }

  /** Announce that timeout auto-play is running for the idle player on the table. */
  playAutoPlay(): void {
    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') return;
    this.voiceQueue = this.voiceQueue.filter((item) => item.slug !== 'auto_play');
    this.queueVoiceClip('auto_play', 0.88);
  }

  /** Eagerly fetch and decode the waiting-room welcome WAV so playback starts without fetch lag. */
  preloadArenaWelcome(): void {
    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    void this.loadVoiceBuffer('arena_welcome', ctx);
  }

  /** Play the waiting-room welcome voice once AudioContext is ready/unlocked. */
  playArenaWelcome(onEnded?: (endedNaturally: boolean) => void): boolean {
    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') {
      return false;
    }
    const ctx = this.ensureCtx();
    if (ctx && ctx.state !== 'running') {
      void ctx.resume().catch(() => {
        this.unlocked = false;
      });
      if (!this.unlocked) {
        return false;
      }
    }
    // Skip ~95ms of leading digital silence in arena_welcome.wav so speech begins immediately.
    this.playVoiceClip('arena_welcome', 0.86, true, onEnded, 0.095);
    return true;
  }

  /** True while the waiting-room welcome voice clip is actively playing or loading. */
  isArenaWelcomeActive(): boolean {
    return (
      this.activeVoiceSlug === 'arena_welcome' &&
      (this.activeVoiceBusy || this.activeVoiceSource !== null || this.activeVoiceAudio !== null)
    );
  }

  /** Stop the waiting-room welcome voice cleanly if it is currently playing or queued. */
  stopArenaWelcome(): void {
    if (this.activeVoiceSlug === 'arena_welcome') {
      this.stopActiveVoice();
    } else if (this.voiceQueue.length > 0) {
      this.voiceQueue = this.voiceQueue.filter((item) => item.slug !== 'arena_welcome');
    }
  }

  private ensureMusicAudio(trackId: MusicTrackId): HTMLAudioElement | null {
    if (typeof window === 'undefined' || typeof Audio === 'undefined') return null;
    if (!this.musicVisibilityAttached) {
      this.musicVisibilityAttached = true;
      const resync = () => this.syncMusic();
      if (typeof document !== 'undefined' && typeof document.addEventListener === 'function') {
        document.addEventListener('visibilitychange', resync);
      }
      if (typeof window.addEventListener === 'function') {
        window.addEventListener('focus', resync);
        window.addEventListener('pageshow', resync);
      }
    }
    let audio = this.musicAudios[trackId];
    if (!audio) {
      try {
        const cfg = MUSIC_TRACKS[trackId];
        audio = new Audio(cfg.url);
        audio.loop = true;
        audio.preload = 'auto';
        audio.volume = this.shouldDuckMusic() ? cfg.duckVolume : cfg.baseVolume;
        if (typeof audio.addEventListener === 'function') {
          audio.addEventListener('ended', () => {
            if (this.musicWanted === trackId && !this.muted && this.bgMusicEnabled) {
              this.seekMusicToStart(trackId, audio!);
              this.syncMusic();
            }
          });
        }
        this.musicAudios[trackId] = audio;
      } catch {
        return null;
      }
    }
    return audio;
  }

  private seekMusicToStart(trackId: MusicTrackId, audio: HTMLAudioElement): void {
    const startOffsetSec = MUSIC_TRACKS[trackId].startOffsetSec;
    const applyStartOffset = () => {
      try {
        if (
          audio.readyState >= 1 &&
          (!Number.isFinite(audio.duration) || startOffsetSec < audio.duration)
        ) {
          audio.currentTime = startOffsetSec;
        } else {
          audio.currentTime = 0;
        }
      } catch {
        // ignore seek errors before metadata is loaded
      }
    };
    applyStartOffset();
    if (audio.readyState === 0 && typeof audio.addEventListener === 'function') {
      audio.addEventListener(
        'loadedmetadata',
        () => {
          if (audio.currentTime < startOffsetSec) {
            applyStartOffset();
          }
        },
        { once: true },
      );
    }
  }

  private pauseMusicAudio(trackId: MusicTrackId, resetTime: boolean): void {
    this.musicPlayTokens[trackId]++;
    const audio = this.musicAudios[trackId];
    if (!audio) return;
    try {
      audio.pause();
      if (resetTime) {
        audio.currentTime = 0;
      }
    } catch {
      // ignore
    }
  }

  private shouldDuckMusic(): boolean {
    const tempDucked = typeof performance !== 'undefined' && performance.now() < this.bgTempDuckUntilMs;
    return (
      tempDucked ||
      this.activeVoiceBusy ||
      this.activeVoiceSource !== null ||
      this.activeVoiceAudio !== null
    );
  }

  private duckMusicBriefly(durationMs: number): void {
    if (typeof performance === 'undefined') return;
    const until = performance.now() + durationMs;
    if (until > this.bgTempDuckUntilMs) {
      this.bgTempDuckUntilMs = until;
    }
    if (this.bgDuckTimer !== null) {
      clearTimeout(this.bgDuckTimer);
    }
    this.bgDuckTimer = setTimeout(() => {
      this.bgDuckTimer = null;
      this.syncMusic();
    }, durationMs + 30);
    this.syncMusic();
  }

  private static readonly UNLOCK_EVENTS = [
    'click',
    'pointerup',
    'touchend',
    'mouseup',
    'pointerdown',
    'mousedown',
    'keydown',
  ] as const;

  private clearMusicUnlockRetry(): void {
    if (!this.musicUnlockRetryHandler || typeof window === 'undefined') return;
    for (const evt of SoundEngine.UNLOCK_EVENTS) {
      window.removeEventListener(evt, this.musicUnlockRetryHandler, true);
    }
    this.musicUnlockRetryHandler = null;
  }

  private armMusicUnlockRetry(): void {
    if (this.musicUnlockRetryHandler || typeof window === 'undefined') return;
    // Keep capture listeners active until audio.play() resolves; pointerdown alone is not
    // accepted as a media activation gesture on all mobile/desktop Chromium builds.
    const retry = () => {
      this.unlock();
    };
    this.musicUnlockRetryHandler = retry;
    for (const evt of SoundEngine.UNLOCK_EVENTS) {
      window.addEventListener(evt, retry, { capture: true, passive: true });
    }
  }

  private syncMusic(): void {
    const tabHidden = typeof document !== 'undefined' && document.hidden;
    const welcomeActive = this.isArenaWelcomeActive();
    const canPlayAny =
      typeof window !== 'undefined' &&
      this.musicWanted !== null &&
      !this.muted &&
      this.bgMusicEnabled &&
      !tabHidden;

    if (!canPlayAny) {
      this.pauseMusicAudio('lobby', false);
      this.pauseMusicAudio('table', false);
      if (this.musicWanted === null) {
        this.clearMusicUnlockRetry();
      }
      return;
    }

    const activeTrack = this.musicWanted!;
    const otherTrack: MusicTrackId = activeTrack === 'lobby' ? 'table' : 'lobby';
    this.pauseMusicAudio(otherTrack, true);

    if (activeTrack === 'table' && welcomeActive) {
      this.pauseMusicAudio('table', false);
      return;
    }

    const audio = this.ensureMusicAudio(activeTrack);
    if (!audio) return;
    const cfg = MUSIC_TRACKS[activeTrack];
    audio.volume = this.shouldDuckMusic() ? cfg.duckVolume : cfg.baseVolume;

    if (audio.paused) {
      if (!audio.currentTime || audio.currentTime < cfg.startOffsetSec) {
        this.seekMusicToStart(activeTrack, audio);
      }
      const token = ++this.musicPlayTokens[activeTrack];
      try {
        const playRes = audio.play();
        if (playRes && typeof playRes.then === 'function') {
          void playRes.then(
            () => {
              if (token === this.musicPlayTokens[activeTrack] && !audio.paused) {
                this.clearMusicUnlockRetry();
              }
            },
            () => {
              // Ignore stale rejections superseded by pause()/play(); otherwise arm gesture retry.
              if (
                token === this.musicPlayTokens[activeTrack] &&
                this.musicWanted === activeTrack &&
                !this.muted &&
                this.bgMusicEnabled
              ) {
                this.armMusicUnlockRetry();
              }
            },
          );
        } else {
          this.clearMusicUnlockRetry();
        }
      } catch {
        this.armMusicUnlockRetry();
      }
    } else {
      this.clearMusicUnlockRetry();
    }
  }

  private preloadMusicTrack(trackId: MusicTrackId): void {
    if (this.muted || !this.bgMusicEnabled || typeof window === 'undefined') return;
    const audio = this.ensureMusicAudio(trackId);
    if (!audio) return;
    if (audio.readyState === 0 && typeof audio.load === 'function') {
      try {
        audio.load();
      } catch {
        // ignore in environments without media loader
      }
    }
  }

  private startMusicTrack(trackId: MusicTrackId): void {
    this.cancelMusicRelease('lobby');
    this.cancelMusicRelease('table');
    const prev = this.musicWanted;
    this.musicWanted = trackId;
    if (prev !== null && prev !== trackId) {
      this.pauseMusicAudio(prev, true);
    }
    this.syncMusic();
  }

  private stopMusicTrack(trackId: MusicTrackId, resetTime = true): void {
    this.cancelMusicRelease(trackId);
    if (this.musicWanted === trackId) {
      this.musicWanted = null;
      this.clearMusicUnlockRetry();
    }
    this.pauseMusicAudio(trackId, resetTime);
  }

  private cancelMusicRelease(trackId: MusicTrackId): void {
    const timer = this.musicReleaseTimers[trackId];
    if (timer !== null) {
      clearTimeout(timer);
      this.musicReleaseTimers[trackId] = null;
    }
  }

  private releaseMusicTrack(trackId: MusicTrackId): void {
    this.cancelMusicRelease(trackId);
    if (this.musicWanted !== trackId) return;
    this.musicReleaseTimers[trackId] = setTimeout(() => {
      this.musicReleaseTimers[trackId] = null;
      this.stopMusicTrack(trackId, true);
    }, 0);
  }

  /** Eagerly fetch the looping lobby background music track so playback starts right away. */
  preloadLobbyMusic(): void {
    this.preloadMusicTrack('lobby');
  }

  /** Start looping lobby & stake-setup background music until Play Now is clicked. */
  startLobbyMusic(): void {
    this.startMusicTrack('lobby');
  }

  /**
   * Defer unmount stop by one tick so React StrictMode double-mount cleanup does not abort
   * pending autoplay while leaving/unmounting still stops lobby music cleanly.
   */
  releaseLobbyMusic(): void {
    this.releaseMusicTrack('lobby');
  }

  /** Stop lobby background music and optionally rewind for the next lobby session. */
  stopLobbyMusic(resetTime = true): void {
    this.stopMusicTrack('lobby', resetTime);
  }

  /** Eagerly fetch the looping table background music track so playback begins without delay. */
  preloadBgMusic(): void {
    this.preloadMusicTrack('table');
  }

  /** Start looping table background music (deferred automatically if welcome audio is still active). */
  startBgMusic(): void {
    this.startMusicTrack('table');
  }

  /**
   * Defer unmount stop by one tick so React StrictMode remounts on GameBoard do not abort
   * table background music while navigating back to the lobby stops it cleanly.
   */
  releaseBgMusic(): void {
    this.releaseMusicTrack('table');
  }

  /** Stop table background music and optionally rewind for the next game. */
  stopBgMusic(resetTime = true): void {
    this.stopMusicTrack('table', resetTime);
  }

  /** Play a pre-recorded dealer voice clip cleanly (optionally clearing pending queued clips). */
  playVoiceClip(
    slug: string,
    volume = 0.74,
    clearQueue = true,
    onEnded?: (endedNaturally: boolean) => void,
    startOffsetSec = 0
  ): void {
    let settled = false;
    const notifyEnded = (endedNaturally = true) => {
      if (settled) return;
      settled = true;
      if (this.activeVoiceOnEnded === notifyEnded) {
        this.activeVoiceOnEnded = null;
        this.activeVoiceSlug = null;
        this.declareVoiceActive = false;
      }
      onEnded?.(endedNaturally);
    };

    if (this.muted || !this.voiceEnabled || typeof window === 'undefined') {
      notifyEnded(false);
      return;
    }
    this.stopActiveVoice(clearQueue);
    this.activeVoiceOnEnded = notifyEnded;
    this.activeVoiceSlug = slug;
    this.declareVoiceActive = slug === 'valid_show' || slug === 'wrong_show';

    const token = ++this.voiceToken;
    this.activeVoiceBusy = true;
    this.syncMusic();
    const ctx = this.ensureCtx();

    if (ctx) {
      if (ctx.state !== 'running') void ctx.resume().catch(() => { });
      const cached = this.voiceBuffers.get(slug);
      if (cached) {
        const src = this.playBuffer(cached, { volume, offsetSec: startOffsetSec });
        if (src) {
          this.activeVoiceSource = src;
          this.syncMusic();
          src.onended = () => {
            if (this.activeVoiceSource === src) this.activeVoiceSource = null;
            if (token === this.voiceToken) {
              this.activeVoiceBusy = false;
            }
            notifyEnded(token === this.voiceToken && !this.muted && this.voiceEnabled);
            if (token === this.voiceToken) {
              this.flushQueuedVoice();
            }
            this.syncMusic();
          };
        } else {
          if (token === this.voiceToken) {
            this.activeVoiceBusy = false;
          }
          notifyEnded(!this.muted && this.voiceEnabled);
          this.flushQueuedVoice();
          this.syncMusic();
        }
        return;
      }

      void this.loadVoiceBuffer(slug, ctx).then((decoded) => {
        if (!decoded || token !== this.voiceToken || this.muted || !this.voiceEnabled) {
          if (token === this.voiceToken) {
            this.activeVoiceBusy = false;
          }
          notifyEnded(token === this.voiceToken && !this.muted && this.voiceEnabled);
          if (token === this.voiceToken) {
            this.flushQueuedVoice();
          }
          this.syncMusic();
          return;
        }
        const src = this.playBuffer(decoded, { volume, offsetSec: startOffsetSec });
        if (src) {
          this.activeVoiceSource = src;
          this.syncMusic();
          src.onended = () => {
            if (this.activeVoiceSource === src) this.activeVoiceSource = null;
            if (token === this.voiceToken) {
              this.activeVoiceBusy = false;
            }
            notifyEnded(token === this.voiceToken && !this.muted && this.voiceEnabled);
            if (token === this.voiceToken) {
              this.flushQueuedVoice();
            }
            this.syncMusic();
          };
        } else {
          if (token === this.voiceToken) {
            this.activeVoiceBusy = false;
          }
          notifyEnded(!this.muted && this.voiceEnabled);
          this.flushQueuedVoice();
          this.syncMusic();
        }
      });
      return;
    }

    if (typeof Audio !== 'undefined') {
      try {
        const audio = new Audio(resolveVoiceClipUrl(slug));
        audio.volume = Math.max(0, Math.min(1, volume));
        if (startOffsetSec > 0) {
          const applyOffset = () => {
            try {
              if (audio.readyState >= 1 && (!Number.isFinite(audio.duration) || startOffsetSec < audio.duration)) {
                audio.currentTime = startOffsetSec;
              }
            } catch {
              // ignore seek errors before metadata is ready
            }
          };
          audio.addEventListener('loadedmetadata', applyOffset, { once: true });
          applyOffset();
        }
        this.activeVoiceAudio = audio;
        this.syncMusic();
        const finishAudio = () => {
          if (this.activeVoiceAudio === audio) this.activeVoiceAudio = null;
          if (token === this.voiceToken) {
            this.activeVoiceBusy = false;
          }
          notifyEnded(token === this.voiceToken && !this.muted && this.voiceEnabled);
          if (token === this.voiceToken) {
            this.flushQueuedVoice();
          }
          this.syncMusic();
        };
        audio.onended = finishAudio;
        audio.onerror = finishAudio;
        void audio.play().catch(finishAudio);
      } catch {
        this.activeVoiceBusy = false;
        notifyEnded(true);
        this.syncMusic();
      }
    } else {
      this.activeVoiceBusy = false;
      notifyEnded(true);
      this.syncMusic();
    }
  }

  /** Speak the thrown/discarded card aloud (e.g. "Ace of Spades", "Joker"). */
  playCardCallout(card: CardInstance | null | undefined, waitIfBusy = false): void {
    const slug = resolveCardVoiceSlug(card);
    if (slug) {
      if (waitIfBusy || this.declareVoiceActive) {
        this.queueVoiceClip(slug, 0.72);
      } else {
        this.playVoiceClip(slug, 0.76);
      }
    }
  }

  /** Call on first user gesture (or subsequent play actions) so browsers keep audio active. */
  unlock(): void {
    const ctx = this.ensureCtx();
    if (ctx) {
      if (ctx.state !== 'running') {
        void ctx.resume().catch(() => { });
      }
      if (!this.unlocked) {
        // Silent blip to unlock
        const osc = ctx.createOscillator();
        const gain = ctx.createGain();
        gain.gain.value = 0.0001;
        osc.connect(gain);
        gain.connect(ctx.destination);
        osc.start();
        osc.stop(ctx.currentTime + 0.01);
        this.unlocked = true;
      }

      this.preloadSamples();
      this.preloadArenaWelcome();
    }

    this.preloadBgMusic();
    this.preloadLobbyMusic();
    this.syncMusic();
  }

  /** Preload realistic casino card audio buffers */
  private preloadSamples(): void {
    this.preloadBgMusic();
    this.preloadLobbyMusic();
    const ctx = this.ensureCtx();
    if (!ctx) return;
    this.preloadArenaWelcome();
    if (this.samplesLoading || this.sampleBuffers.size > 0) return;
    this.samplesLoading = true;

    const loadEntry = async (key: string, urls: readonly string[]) => {
      for (const url of urls) {
        try {
          const resp = await fetch(url);
          if (!resp.ok) continue;
          const arrayBuffer = await resp.arrayBuffer();
          const audioBuffer = await ctx.decodeAudioData(arrayBuffer);
          this.sampleBuffers.set(key, audioBuffer);
          return;
        } catch {
          // try next format
        }
      }
    };

    void Promise.all(
      Object.entries(SOUND_FILES).map(([key, urls]) => loadEntry(key, urls))
    ).finally(() => {
      this.samplesLoading = false;
    });
  }

  /**
   * Play authentic playing card deal / flick sound.
   * Plays with micro-variations in pitch, volume, and timbre for natural organic dealing rhythm.
   */
  playCardDeal(cardIndex = 0): void {
    if (this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    if (ctx.state === 'suspended') void ctx.resume();

    // Check if real recorded card deal samples are ready
    const key = cardIndex % 2 === 0 ? 'deal-1' : 'deal-2';
    const sample = this.sampleBuffers.get(key) || this.sampleBuffers.get('deal-1');

    if (sample) {
      this.playBuffer(sample, {
        playbackRate: 0.94 + Math.random() * 0.12,
        volume: 0.65 + (Math.random() - 0.5) * 0.1,
      });
      return;
    }

    // High quality procedural synthesized card flick fallback
    this.synthCardFlick(ctx, cardIndex);
  }

  /** Play smooth card slide / draw sound */
  playCardSlide(): void {
    if (this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    if (ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('slide-1');
    if (sample) {
      this.playBuffer(sample, {
        playbackRate: 0.96 + Math.random() * 0.08,
        volume: 0.7,
      });
      return;
    }

    this.synthCardSlide(ctx);
  }

  /** Play crisp card placement / discard sound (matches draw slide sound) */
  playCardPlace(): void {
    this.playCardSlide();
  }

  private playSampleOrSynth(key: keyof typeof SOUND_FILES, volume: number, fallback: () => void): void {
    const sample = this.sampleBuffers.get(key);
    if (sample) {
      this.playBuffer(sample, {
        playbackRate: 0.96 + Math.random() * 0.08,
        volume,
      });
      return;
    }
    fallback();
  }

  /** Play card fan / shuffle flourish (e.g. when dealing completes) */
  playCardFan(): void {
    if (this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    if (ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('fan');
    if (sample) {
      this.playBuffer(sample, {
        playbackRate: 1.0,
        volume: 0.8,
      });
      return;
    }

    this.arpeggio(ctx, [380, 440, 520, 600, 680], 0.03, 0.06);
  }

  private playBuffer(
    buffer: AudioBuffer,
    opts: { playbackRate?: number; volume?: number; offsetSec?: number } = {}
  ): AudioBufferSourceNode | null {
    if (!this.ctx) return null;
    const src = this.ctx.createBufferSource();
    const gain = this.ctx.createGain();
    src.buffer = buffer;
    if (opts.playbackRate) {
      src.playbackRate.value = opts.playbackRate;
    }
    gain.gain.value = Math.max(0, Math.min(1, opts.volume ?? 0.7));
    src.connect(gain);
    gain.connect(this.ctx.destination);
    const offset =
      typeof opts.offsetSec === 'number' &&
        Number.isFinite(opts.offsetSec) &&
        opts.offsetSec > 0 &&
        opts.offsetSec < buffer.duration
        ? opts.offsetSec
        : 0;
    src.start(0, offset);
    return src;
  }

  private getNoiseBuffer(ctx: AudioContext): AudioBuffer {
    if (this.noiseBuffer && this.noiseBuffer.sampleRate === ctx.sampleRate) {
      return this.noiseBuffer;
    }
    const len = Math.floor(ctx.sampleRate * 0.4);
    const buf = ctx.createBuffer(1, len, ctx.sampleRate);
    const data = buf.getChannelData(0);
    for (let i = 0; i < len; i++) {
      data[i] = Math.random() * 2 - 1;
    }
    this.noiseBuffer = buf;
    return buf;
  }

  /** Procedural synthesis of card flick / deal */
  private synthCardFlick(ctx: AudioContext, cardIndex: number): void {
    const t0 = ctx.currentTime;
    const dur = 0.065 + Math.random() * 0.015;
    const pitchJitter = ((cardIndex % 5) - 2) * 90 + (Math.random() - 0.5) * 60;
    const baseFreq = 3800 + pitchJitter;

    // 1. Friction noise layer (card leaving deck)
    const noise = ctx.createBufferSource();
    noise.buffer = this.getNoiseBuffer(ctx);
    noise.loop = true;
    noise.loopStart = Math.random() * 0.1;
    noise.loopEnd = noise.loopStart + 0.15;

    const bpf = ctx.createBiquadFilter();
    bpf.type = 'bandpass';
    bpf.frequency.setValueAtTime(baseFreq, t0);
    bpf.frequency.exponentialRampToValueAtTime(Math.max(baseFreq * 0.55, 1200), t0 + dur);
    bpf.Q.value = 2.4;

    const noiseGain = ctx.createGain();
    const peakVol = 0.22 + (Math.random() - 0.5) * 0.04;
    noiseGain.gain.setValueAtTime(0.0001, t0);
    noiseGain.gain.linearRampToValueAtTime(peakVol, t0 + 0.002);
    noiseGain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);

    noise.connect(bpf);
    bpf.connect(noiseGain);
    noiseGain.connect(ctx.destination);

    noise.start(t0);
    noise.stop(t0 + dur + 0.02);

    // 2. Card snap body transient
    const snapOsc = ctx.createOscillator();
    const snapGain = ctx.createGain();
    snapOsc.type = 'triangle';
    const snapFreq = 270 + (Math.random() - 0.5) * 35;
    snapOsc.frequency.setValueAtTime(snapFreq, t0);
    snapOsc.frequency.exponentialRampToValueAtTime(55, t0 + 0.02);

    snapGain.gain.setValueAtTime(0.0001, t0);
    snapGain.gain.linearRampToValueAtTime(0.14, t0 + 0.002);
    snapGain.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.022);

    snapOsc.connect(snapGain);
    snapGain.connect(ctx.destination);

    snapOsc.start(t0);
    snapOsc.stop(t0 + 0.025);
  }

  /** Procedural synthesis of card sliding on felt */
  private synthCardSlide(ctx: AudioContext): void {
    const t0 = ctx.currentTime;
    const dur = 0.14;

    const noise = ctx.createBufferSource();
    noise.buffer = this.getNoiseBuffer(ctx);
    noise.loop = true;

    const lpf = ctx.createBiquadFilter();
    lpf.type = 'lowpass';
    lpf.frequency.setValueAtTime(2400, t0);
    lpf.frequency.linearRampToValueAtTime(1400, t0 + dur);

    const gain = ctx.createGain();
    gain.gain.setValueAtTime(0.0001, t0);
    gain.gain.linearRampToValueAtTime(0.15, t0 + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);

    noise.connect(lpf);
    lpf.connect(gain);
    gain.connect(ctx.destination);

    noise.start(t0);
    noise.stop(t0 + dur + 0.02);
  }

  /**
   * Play arcade coin sound for button clicks.
   * Uses decoded Web Audio buffer from /sounds/mixkit-arcade-game-jump-coin-216.wav
   * with HTML5 audio fallback for instantaneous response.
   */
  playButtonClick(): void {
    if (this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) {
      this.playCoinFallback();
      return;
    }
    if (ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('coin-click');
    if (sample) {
      this.playBuffer(sample, {
        volume: 0.65,
        playbackRate: 1.0,
      });
      return;
    }

    if (this.playCoinFallback()) {
      return;
    }

    this.tone(ctx, 880, 0.04, 'sine', 0.08);
  }

  private playCoinFallback(): boolean {
    if (typeof Audio === 'undefined') return false;
    try {
      if (this.coinAudioPool.length === 0) {
        for (let i = 0; i < 4; i++) {
          const a = new Audio('/sounds/mixkit-arcade-game-jump-coin-216.wav');
          a.volume = 0.65;
          this.coinAudioPool.push(a);
        }
      }
      const audio = this.coinAudioPool[this.coinAudioIndex % this.coinAudioPool.length];
      this.coinAudioIndex++;
      audio.currentTime = 0;
      void audio.play().catch(() => { });
      return true;
    } catch {
      return false;
    }
  }

  /** Old classic subtle sine click */
  playOldClick(): void {
    if (this.muted) return;
    const ctx = this.ensureCtx();
    if (!ctx) return;
    if (ctx.state === 'suspended') void ctx.resume();
    this.tone(ctx, 880, 0.04, 'sine', 0.08);
  }

  /**
   * Play brass fanfare with timpani and winchimes when player wins.
   * Source: /sounds/u_ss015dykrt-brass-fanfare-with-timpani-and-winchimes-reverberated-146260 (1).mp3
   */
  playWin(): void {
    if (this.muted) return;
    const now = performance.now();
    if (now - this.lastWinPlay < 2500) return;
    this.lastWinPlay = now;
    if (!this.declareVoiceActive) this.stopActiveVoice(true);
    this.duckMusicBriefly(2400);

    const ctx = this.ensureCtx();
    if (ctx && ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('win');
    if (sample && ctx) {
      this.playBuffer(sample, { volume: 0.82, playbackRate: 1.0 });
      return;
    }

    if (this.winAudio) {
      try {
        this.winAudio.currentTime = 0;
        void this.winAudio.play().catch(() => { });
        return;
      } catch {
        // fallback
      }
    }

    if (ctx) {
      this.arpeggio(ctx, [523, 659, 784, 1046], 0.09, 0.1);
    }
  }

  /**
   * Play brass fail sound when player loses.
   * Source: /sounds/floraphonic-brass-fail-8-a-207130.mp3
   */
  playLose(): void {
    if (this.muted) return;
    const now = performance.now();
    if (now - this.lastLosePlay < 2500) return;
    this.lastLosePlay = now;
    if (!this.declareVoiceActive) this.stopActiveVoice(true);
    this.duckMusicBriefly(2200);

    const ctx = this.ensureCtx();
    if (ctx && ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('lose');
    if (sample && ctx) {
      this.playBuffer(sample, { volume: 0.78, playbackRate: 1.0 });
      return;
    }

    if (this.loseAudio) {
      try {
        this.loseAudio.currentTime = 0;
        void this.loseAudio.play().catch(() => { });
        return;
      } catch {
        // fallback
      }
    }

    if (ctx) {
      this.sweep(ctx, 400, 180, 0.25, 0.1);
    }
  }

  /**
   * Play game over / match declared sound.
   * Plays when a player declares the match (for both the declaring player and opponents).
   * Source: /sounds/alphix-game-over-417465.mp3
   */
  playDeclare(): void {
    if (this.muted) return;
    const now = performance.now();
    if (now - this.lastDeclarePlay < 3000) return;
    this.lastDeclarePlay = now;
    if (!this.declareVoiceActive) this.stopActiveVoice(true);
    this.duckMusicBriefly(2200);

    const ctx = this.ensureCtx();
    if (ctx && ctx.state === 'suspended') void ctx.resume();

    const sample = this.sampleBuffers.get('declare');
    if (sample && ctx) {
      this.playBuffer(sample, { volume: 0.85, playbackRate: 1.0 });
      return;
    }

    if (this.declareAudio) {
      try {
        this.declareAudio.currentTime = 0;
        void this.declareAudio.play().catch(() => { });
        return;
      } catch {
        // fallback
      }
    }

    if (ctx) {
      this.arpeggio(ctx, [523, 659, 784, 1046], 0.08, 0.1);
    }
  }

  play(name: SoundName): void {
    if (this.muted) return;
    if (this.musicWanted !== null && this.musicAudios[this.musicWanted]?.paused !== false) {
      this.syncMusic();
    }
    const now = performance.now();
    // Debounce rapid identical sound triggers
    const lastTime = this.lastSoundTimes[name] ?? 0;
    const cooldown =
      name === 'turn'
        ? 350
        : name === 'draw' || name === 'discard' || name === 'throw' || name === 'land' || name === 'pickOpen'
          ? 120
          : name === 'tick'
            ? 30
            : 40;
    if (now - lastTime < cooldown) return;
    this.lastSoundTimes[name] = now;

    const ctx = this.ensureCtx();
    if (!ctx) return;
    if (ctx.state === 'suspended') void ctx.resume();

    switch (name) {
      case 'click':
        this.playButtonClick();
        break;
      case 'oldClick':
        this.playOldClick();
        break;
      case 'select':
        this.tone(ctx, 660, 0.05, 'triangle', 0.07);
        break;
      case 'draw':
      case 'throw':
      case 'land':
      case 'discard':
        this.playCardSlide();
        break;
      case 'pickOpen':
        this.playSampleOrSynth('pickOpen', 0.72, () => this.playCardSlide());
        break;
      case 'drop':
        this.playSampleOrSynth('drop', 0.78, () => this.sweep(ctx, 260, 110, 0.18, 0.1));
        break;
      case 'pureSeq':
        this.playSampleOrSynth('pureSeq', 0.75, () => this.arpeggio(ctx, [587, 784, 988, 1175], 0.05, 0.08));
        break;
      case 'group':
        this.chord(ctx, [523, 659, 784], 0.14, 0.07);
        break;
      case 'sort':
        this.playCardFan();
        break;
      case 'turn':
        this.chord(ctx, [440, 554], 0.16, 0.08);
        this.playVoiceClip('your_turn', 0.82);
        break;
      case 'win':
        this.playWin();
        break;
      case 'lose':
        this.playLose();
        break;
      case 'declare':
        this.playDeclare();
        break;
      case 'error':
        this.tone(ctx, 180, 0.16, 'sawtooth', 0.06);
        break;
      case 'match':
        this.arpeggio(ctx, [392, 494, 587, 784], 0.08, 0.09);
        break;
      case 'deal':
        this.playCardDeal();
        break;
      case 'tick':
        this.tone(ctx, 1200, 0.02, 'square', 0.03);
        break;
      case 'modal':
        this.tone(ctx, 520, 0.08, 'sine', 0.07);
        break;
      case 'join':
        this.arpeggio(ctx, [523.25, 659.25, 783.99], 0.055, 0.09);
        break;
    }
  }

  private ensureCtx(): AudioContext | null {
    if (typeof window === 'undefined') return null;
    try {
      if (!this.ctx) {
        const AC =
          window.AudioContext ||
          (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
        this.ctx = new AC();
      }
      return this.ctx;
    } catch {
      return null;
    }
  }

  private tone(
    ctx: AudioContext,
    freq: number,
    dur: number,
    type: OscillatorType,
    vol: number
  ): void {
    const t0 = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.value = freq;
    gain.gain.setValueAtTime(0.0001, t0);
    gain.gain.exponentialRampToValueAtTime(vol, t0 + 0.01);
    gain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(t0);
    osc.stop(t0 + dur + 0.02);
  }

  private sweep(
    ctx: AudioContext,
    from: number,
    to: number,
    dur: number,
    vol: number
  ): void {
    const t0 = ctx.currentTime;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(from, t0);
    osc.frequency.exponentialRampToValueAtTime(Math.max(to, 1), t0 + dur);
    gain.gain.setValueAtTime(0.0001, t0);
    gain.gain.exponentialRampToValueAtTime(vol, t0 + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(t0);
    osc.stop(t0 + dur + 0.02);
  }

  private chord(ctx: AudioContext, freqs: number[], dur: number, vol: number): void {
    freqs.forEach((f, i) => {
      setTimeout(() => this.tone(ctx, f, dur, 'sine', vol * 0.7), i * 20);
    });
  }

  private arpeggio(
    ctx: AudioContext,
    freqs: number[],
    step: number,
    vol: number
  ): void {
    freqs.forEach((f, i) => {
      setTimeout(() => this.tone(ctx, f, step * 2.2, 'triangle', vol), i * step * 1000);
    });
  }
}

export const soundEngine = new SoundEngine();

/** Unlock audio on first pointer/key interaction. */
export function installSoundUnlock(): void {
  const events = ['click', 'pointerup', 'touchend', 'keydown'] as const;
  const unlock = () => {
    soundEngine.unlock();
    for (const evt of events) {
      window.removeEventListener(evt, unlock, true);
    }
  };
  for (const evt of events) {
    window.addEventListener(evt, unlock, { capture: true, passive: true });
  }
}
