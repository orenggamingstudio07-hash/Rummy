import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

class MockStorage implements Storage {
  private store: Record<string, string> = {};
  get length() {
    return Object.keys(this.store).length;
  }
  clear() {
    this.store = {};
  }
  getItem(key: string) {
    return this.store[key] ?? null;
  }
  setItem(key: string, value: string) {
    this.store[key] = String(value);
  }
  removeItem(key: string) {
    delete this.store[key];
  }
  key(index: number) {
    return Object.keys(this.store)[index] ?? null;
  }
}

if (typeof globalThis.localStorage === 'undefined') {
  (globalThis as unknown as { localStorage: Storage }).localStorage = new MockStorage();
}
if (typeof globalThis.sessionStorage === 'undefined') {
  (globalThis as unknown as { sessionStorage: Storage }).sessionStorage = new MockStorage();
}
if (typeof globalThis.window === 'undefined') {
  (globalThis as unknown as { window: typeof globalThis }).window = globalThis;
}
if (typeof (globalThis.window as unknown as { location?: unknown }).location === 'undefined') {
  (globalThis.window as unknown as { location: { protocol: string; hostname: string; origin: string; search: string } }).location = {
    protocol: 'http:',
    hostname: 'localhost',
    origin: 'http://localhost:5173',
    search: '',
  };
}

const { fetchPublicServerConfig } = await import('./lobbyFeatures');
const { useGameStore } = await import('../store/useGameStore');

describe('fetchPublicServerConfig and store lobbyFeatures', () => {
  beforeEach(() => {
    useGameStore.getState().setLobbyFeatures({
      tournamentsEnabled: false,
      privateRoomsEnabled: false,
      loaded: false,
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('parses admin feature toggles from /api/auth/config cleanly', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          mockOperatorEnabled: true,
          mockOperatorKeyRequired: false,
          tournamentsEnabled: false,
          privateRoomsEnabled: true,
        }),
        { status: 200 },
      ),
    );

    const cfg = await fetchPublicServerConfig();
    expect(cfg).toEqual({
      mockOperatorEnabled: true,
      mockOperatorKeyRequired: false,
      tournamentsEnabled: false,
      privateRoomsEnabled: true,
    });
  });

  it('defaults feature flags to true only when server omits them on valid response', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ mockOperatorEnabled: false }), { status: 200 }),
    );

    const cfg = await fetchPublicServerConfig();
    expect(cfg).toEqual({
      mockOperatorEnabled: false,
      mockOperatorKeyRequired: false,
      tournamentsEnabled: true,
      privateRoomsEnabled: true,
    });
  });

  it('updates store lobbyFeatures idempotently', () => {
    const firstRef = useGameStore.getState().lobbyFeatures;
    useGameStore.getState().setLobbyFeatures({
      tournamentsEnabled: true,
      privateRoomsEnabled: false,
      loaded: true,
    });
    const updatedRef = useGameStore.getState().lobbyFeatures;
    expect(updatedRef).toEqual({
      tournamentsEnabled: true,
      privateRoomsEnabled: false,
      loaded: true,
    });
    expect(updatedRef).not.toBe(firstRef);

    useGameStore.getState().setLobbyFeatures({
      tournamentsEnabled: true,
      privateRoomsEnabled: false,
      loaded: true,
    });
    expect(useGameStore.getState().lobbyFeatures).toBe(updatedRef);
  });
});
