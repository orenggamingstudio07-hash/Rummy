import { getApiBaseUrl } from './apiConfig';

export interface LobbyFeatureFlags {
  tournamentsEnabled: boolean;
  privateRoomsEnabled: boolean;
  loaded: boolean;
}

export interface PublicServerConfig {
  mockOperatorEnabled: boolean;
  mockOperatorKeyRequired: boolean;
  tournamentsEnabled: boolean;
  privateRoomsEnabled: boolean;
}

/**
 * Fetches public server configuration (/api/auth/config), including
 * admin-controlled user lobby visibility for Tournaments and Private Rooms.
 */
export async function fetchPublicServerConfig(
  timeoutMs = 4000,
  externalSignal?: AbortSignal,
): Promise<PublicServerConfig | null> {
  const controller = new AbortController();
  const onAbort = () => controller.abort();
  externalSignal?.addEventListener('abort', onAbort, { once: true });
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(`${getApiBaseUrl()}/api/auth/config`, {
      signal: controller.signal,
    });
    if (!res.ok) return null;
    const data = (await res.json()) as Record<string, unknown>;
    return {
      mockOperatorEnabled: Boolean(data?.mockOperatorEnabled),
      mockOperatorKeyRequired: Boolean(data?.mockOperatorKeyRequired),
      tournamentsEnabled: data?.tournamentsEnabled !== false,
      privateRoomsEnabled: data?.privateRoomsEnabled !== false,
    };
  } catch {
    return null;
  } finally {
    window.clearTimeout(timer);
    externalSignal?.removeEventListener('abort', onAbort);
  }
}
