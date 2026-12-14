import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

interface FakeSourceNode {
  buffer: AudioBuffer | null;
  playbackRate: { value: number };
  onended: (() => void) | null;
  connect: ReturnType<typeof vi.fn>;
  start: ReturnType<typeof vi.fn>;
  stop: ReturnType<typeof vi.fn>;
}

interface FakeAudioElement {
  src: string;
  loop: boolean;
  preload: string;
  volume: number;
  paused: boolean;
  currentTime: number;
  readyState: number;
  duration: number;
  onended: (() => void) | null;
  onerror: (() => void) | null;
  play: ReturnType<typeof vi.fn>;
  pause: ReturnType<typeof vi.fn>;
  load: ReturnType<typeof vi.fn>;
  addEventListener: ReturnType<typeof vi.fn>;
  dispatchAudioEvent?: (evt: string) => void;
}

describe('SoundEngine background music & welcome handoff', () => {
  const createdAudio: FakeAudioElement[] = [];
  const createdSources: FakeSourceNode[] = [];
  const storage = new Map<string, string>();
  let originalFetch: typeof fetch;

  beforeEach(async () => {
    vi.resetModules();
    createdAudio.length = 0;
    createdSources.length = 0;
    storage.clear();

    originalFetch = globalThis.fetch;
    globalThis.fetch = vi.fn().mockResolvedValue({
      ok: true,
      arrayBuffer: async () => new ArrayBuffer(16),
    } as unknown as Response);

    vi.stubGlobal('localStorage', {
      getItem: (k: string) => storage.get(k) ?? null,
      setItem: (k: string, v: string) => {
        storage.set(k, v);
      },
    });

    class FakeAudio implements FakeAudioElement {
      src: string;
      loop = false;
      preload = 'none';
      volume = 1;
      paused = true;
      currentTime = 0;
      readyState = 4;
      duration = 120;
      onended: (() => void) | null = null;
      onerror: (() => void) | null = null;
      play = vi.fn(async () => {
        this.paused = false;
      });
      pause = vi.fn(() => {
        this.paused = true;
      });
      load = vi.fn();
      private listeners = new Map<string, Set<() => void>>();
      addEventListener = vi.fn((evt: string, fn: () => void) => {
        if (!this.listeners.has(evt)) this.listeners.set(evt, new Set());
        this.listeners.get(evt)!.add(fn);
      });
      dispatchAudioEvent = (evt: string) => {
        if (evt === 'ended') {
          this.paused = true;
          this.currentTime = this.duration;
        }
        for (const fn of [...(this.listeners.get(evt) ?? [])]) {
          fn();
        }
      };

      constructor(src = '') {
        this.src = src;
        createdAudio.push(this);
      }
    }

    class FakeAudioContext {
      state = 'running';
      currentTime = 0;
      destination = {};
      resume = vi.fn(async () => {
        this.state = 'running';
      });
      decodeAudioData = vi.fn(async () => ({ duration: 7.9 } as AudioBuffer));
      createGain = vi.fn(() => ({
        gain: {
          value: 1,
          setValueAtTime: vi.fn(),
          linearRampToValueAtTime: vi.fn(),
          exponentialRampToValueAtTime: vi.fn(),
        },
        connect: vi.fn(),
      }));
      createOscillator = vi.fn(() => ({
        type: 'sine',
        frequency: { value: 440, setValueAtTime: vi.fn(), exponentialRampToValueAtTime: vi.fn() },
        connect: vi.fn(),
        start: vi.fn(),
        stop: vi.fn(),
      }));
      createBufferSource = vi.fn(() => {
        const node: FakeSourceNode = {
          buffer: null,
          playbackRate: { value: 1 },
          onended: null,
          connect: vi.fn(),
          start: vi.fn(),
          stop: vi.fn(() => {
            node.onended?.();
          }),
        };
        createdSources.push(node);
        return node;
      });
    }

    const windowListeners = new Map<string, Set<() => void>>();
    vi.stubGlobal('Audio', FakeAudio);
    vi.stubGlobal('window', {
      AudioContext: FakeAudioContext,
      addEventListener: vi.fn((evt: string, fn: () => void) => {
        if (!windowListeners.has(evt)) windowListeners.set(evt, new Set());
        windowListeners.get(evt)!.add(fn);
      }),
      removeEventListener: vi.fn((evt: string, fn: () => void) => {
        windowListeners.get(evt)?.delete(fn);
      }),
      __dispatch: (evt: string) => {
        for (const fn of [...(windowListeners.get(evt) ?? [])]) {
          fn();
        }
      },
    });
    vi.stubGlobal('document', {
      hidden: false,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    });
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  const findBgAudio = () => createdAudio.find((a) => a.src.includes('bg_music.mp3'));
  const findLobbyAudio = () => createdAudio.find((a) => a.src.includes('lobby_music.mp3'));
  const flushMicrotasks = async () => {
    for (let i = 0; i < 10; i++) {
      await Promise.resolve();
    }
  };

  it('starts background music immediately after arena_welcome ends naturally, and ignores canceled welcome', async () => {
    const { soundEngine } = await import('./soundEngine');
    soundEngine.unlock();

    const endedFlags: boolean[] = [];
    expect(
      soundEngine.playArenaWelcome((naturally) => {
        endedFlags.push(naturally);
        if (naturally) soundEngine.startBgMusic();
      }),
    ).toBe(true);

    await flushMicrotasks();

    expect(soundEngine.isArenaWelcomeActive()).toBe(true);
    // Canceling via stopArenaWelcome must pass endedNaturally=false and never start BGM
    soundEngine.stopArenaWelcome();
    expect(endedFlags).toEqual([false]);
    expect(findBgAudio()?.paused ?? true).toBe(true);

    // Play welcome again and let it finish naturally
    endedFlags.length = 0;
    expect(
      soundEngine.playArenaWelcome((naturally) => {
        endedFlags.push(naturally);
        if (naturally) soundEngine.startBgMusic();
      }),
    ).toBe(true);

    await flushMicrotasks();

    const welcomeNode = createdSources[createdSources.length - 1];
    expect(welcomeNode).toBeDefined();
    expect(soundEngine.isArenaWelcomeActive()).toBe(true);
    // BGM stays paused while welcome speaks
    expect(findBgAudio()?.paused ?? true).toBe(true);

    // Natural end of arena_welcome triggers BGM immediately
    welcomeNode.onended?.();
    expect(endedFlags).toEqual([true]);

    const bg = findBgAudio();
    expect(bg).toBeDefined();
    expect(bg!.loop).toBe(true);
    expect(bg!.paused).toBe(false);
    expect(bg!.volume).toBeCloseTo(0.22, 2);
  });

  it('ducks BGM during dealer voice clips and respects mute, toggleBgMusic, and stopBgMusic', async () => {
    const { soundEngine } = await import('./soundEngine');
    soundEngine.unlock();
    soundEngine.startBgMusic();

    const bg = findBgAudio()!;
    expect(bg.paused).toBe(false);
    expect(bg.volume).toBeCloseTo(0.22, 2);

    // Playing a voice clip ducks BGM down cleanly
    const prevSourceCount = createdSources.length;
    soundEngine.playVoiceClip('your_turn');
    await vi.waitFor(() => {
      expect(createdSources.length).toBeGreaterThan(prevSourceCount);
    });
    expect(bg.volume).toBeCloseTo(0.07, 2);

    const voiceNode = createdSources[createdSources.length - 1];
    expect(voiceNode).toBeDefined();
    voiceNode.onended?.();
    expect(bg.volume).toBeCloseTo(0.22, 2);

    // Mute pauses BGM without losing state; unmute resumes it
    soundEngine.setMuted(true);
    expect(bg.paused).toBe(true);
    soundEngine.setMuted(false);
    expect(bg.paused).toBe(false);

    // Independent Background Music toggle stops & restarts BGM
    expect(soundEngine.toggleBgMusic()).toBe(false);
    expect(bg.paused).toBe(true);
    expect(bg.currentTime).toBe(0);
    expect(soundEngine.toggleBgMusic()).toBe(true);
    expect(bg.paused).toBe(false);

    // Stopping on COMPLETED/leave pauses and rewinds BGM
    soundEngine.stopBgMusic(true);
    expect(bg.paused).toBe(true);
    expect(bg.currentTime).toBe(0);
  });

  it('plays lobby music on arrival, survives StrictMode cleanup, keeps retry active until click succeeds, and stops on Play Now', async () => {
    const { soundEngine } = await import('./soundEngine');
    soundEngine.startLobbyMusic();

    const lobby = findLobbyAudio()!;
    expect(lobby).toBeDefined();
    expect(lobby.loop).toBe(true);
    expect(lobby.volume).toBeCloseTo(0.24, 2);
    expect(lobby.paused).toBe(false);

    // StrictMode cleanup followed synchronously by remount must NOT pause or restart lobby audio
    const pauseCallsBefore = lobby.pause.mock.calls.length;
    soundEngine.releaseLobbyMusic();
    soundEngine.startLobbyMusic();
    await new Promise((r) => setTimeout(r, 10));
    expect(lobby.pause.mock.calls.length).toBe(pauseCallsBefore);
    expect(lobby.paused).toBe(false);

    // Real unmount release stops & rewinds on next tick
    soundEngine.releaseLobbyMusic();
    await new Promise((r) => setTimeout(r, 10));
    expect(lobby.paused).toBe(true);
    expect(lobby.currentTime).toBe(0);

    // Clicking PLAY NOW stops & rewinds lobby music immediately
    soundEngine.startLobbyMusic();
    expect(lobby.paused).toBe(false);
    soundEngine.stopLobbyMusic(true);
    expect(lobby.paused).toBe(true);
    expect(lobby.currentTime).toBe(0);

    // Autoplay blocked on initial load AND rejected on pointerdown -> retry stays armed until click succeeds!
    lobby.play
      .mockImplementationOnce(async () => {
        throw new DOMException('play() blocked on load', 'NotAllowedError');
      })
      .mockImplementationOnce(async () => {
        throw new DOMException('pointerdown not trusted', 'NotAllowedError');
      });
    soundEngine.startLobbyMusic();
    await flushMicrotasks();
    expect(lobby.paused).toBe(true);

    const win = window as unknown as { __dispatch: (evt: string) => void };
    win.__dispatch('pointerdown');
    await flushMicrotasks();
    expect(lobby.paused).toBe(true);

    win.__dispatch('click');
    await flushMicrotasks();
    expect(lobby.paused).toBe(false);

    // Starting table BGM automatically stops & rewinds lobby track
    soundEngine.startBgMusic();
    expect(lobby.paused).toBe(true);
    expect(lobby.currentTime).toBe(0);
    expect(findBgAudio()!.paused).toBe(false);
  });

  it('starts table BGM immediately after welcome ends OR is preempted mid-game, loops until COMPLETED, and restarts next game', async () => {
    const { soundEngine } = await import('./soundEngine');
    soundEngine.unlock();

    // Start welcome AND arm table BGM (GameBoard pattern)
    expect(soundEngine.playArenaWelcome()).toBe(true);
    soundEngine.startBgMusic();
    await flushMicrotasks();

    // Deferred while welcome speaks
    expect(soundEngine.isArenaWelcomeActive()).toBe(true);
    expect(findBgAudio()?.paused ?? true).toBe(true);

    // If an in-game voice (e.g. your_turn) preempts welcome mid-game, table BGM starts immediately!
    const prevSourceCount = createdSources.length;
    soundEngine.playVoiceClip('your_turn');
    await vi.waitFor(() => {
      expect(createdSources.length).toBeGreaterThan(prevSourceCount);
    });

    const bg = findBgAudio()!;
    expect(bg).toBeDefined();
    expect(bg.paused).toBe(false);
    expect(bg.volume).toBeCloseTo(0.07, 2);

    // Voice ends -> full table BGM volume
    createdSources[createdSources.length - 1].onended?.();
    expect(bg.volume).toBeCloseTo(0.22, 2);

    // StrictMode release + remount keeps BGM playing uninterrupted
    const pausesBefore = bg.pause.mock.calls.length;
    soundEngine.releaseBgMusic();
    soundEngine.startBgMusic();
    await new Promise((r) => setTimeout(r, 10));
    expect(bg.pause.mock.calls.length).toBe(pausesBefore);
    expect(bg.paused).toBe(false);

    // Reaching track end mid-game automatically loops & restarts from startOffset
    bg.dispatchAudioEvent?.('ended');
    expect(bg.paused).toBe(false);
    expect(bg.currentTime).toBeCloseTo(0.18, 2);

    // Game ends (COMPLETED) -> stops & rewinds; next game starts cleanly again
    soundEngine.stopBgMusic(true);
    expect(bg.paused).toBe(true);
    expect(bg.currentTime).toBe(0);

    soundEngine.startBgMusic();
    expect(bg.paused).toBe(false);
  });
});
