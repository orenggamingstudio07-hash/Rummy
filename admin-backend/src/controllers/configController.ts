import { Request, Response } from 'express';
import axios from 'axios';
import mongoose from 'mongoose';
import { AuditLog } from '../models/AuditLog';
import { PlatformSettings } from '../models/PlatformSettings';
import { AdminAuthRequest } from '../middleware/authMiddleware';
import { ENV } from '../config/env';

// In-memory / MongoDB config store for dynamic game parameters
const DEFAULT_CONFIGS: Record<string, any> = {
  POINTS_13: {
    variantName: 'Points Rummy (13 Cards)',
    cardsPerPlayer: 13,
    turnTimeoutSeconds: 15,
    extraTimeSeconds: 10,
    declareTimeoutSeconds: 30,
    firstDropPenalty: 20,
    middleDropPenalty: 40,
    wrongDeclarePenalty: 80,
    rakePercentage: 10.0,
    enabledStakeTiers: [1, 2, 5, 10, 25, 50],
  },
  DEALS_2: {
    variantName: 'Deals Rummy (Best of 2)',
    totalDeals: 2,
    cardsPerPlayer: 13,
    turnTimeoutSeconds: 15,
    declareTimeoutSeconds: 30,
    interDealCountdownSeconds: 5,
    firstDropPenalty: 20,
    middleDropPenalty: 40,
    wrongDeclarePenalty: 80,
    rakePercentage: 10.0,
  },
  DEALS_3: {
    variantName: 'Deals Rummy (Best of 3)',
    totalDeals: 3,
    cardsPerPlayer: 13,
    turnTimeoutSeconds: 15,
    declareTimeoutSeconds: 30,
    interDealCountdownSeconds: 5,
    firstDropPenalty: 20,
    middleDropPenalty: 40,
    wrongDeclarePenalty: 80,
    rakePercentage: 10.0,
  },
  POOL_101: {
    variantName: 'Pool Rummy (101 Pool)',
    eliminationThreshold: 101,
    cardsPerPlayer: 13,
    turnTimeoutSeconds: 15,
    firstDropPenalty: 20,
    middleDropPenalty: 40,
    wrongDeclarePenalty: 80,
    rejoinAllowed: true,
    rejoinMaxScore: 79,
    rakePercentage: 10.0,
  },
  POOL_201: {
    variantName: 'Pool Rummy (201 Pool)',
    eliminationThreshold: 201,
    cardsPerPlayer: 13,
    turnTimeoutSeconds: 15,
    firstDropPenalty: 25,
    middleDropPenalty: 50,
    wrongDeclarePenalty: 80,
    rejoinAllowed: true,
    rejoinMaxScore: 174,
    rakePercentage: 10.0,
  },
  RUMMY_21: {
    variantName: '21-Card Rummy',
    cardsPerPlayer: 21,
    turnTimeoutSeconds: 20,
    declareTimeoutSeconds: 45,
    firstDropPenalty: 30,
    middleDropPenalty: 60,
    wrongDeclarePenalty: 120,
    rakePercentage: 10.0,
  },
};

const liveOverrides: Record<string, any> = {};

const LOBBY_FEATURES_ID = 'lobby_features';

interface LobbyFeatureState {
  tournamentsEnabled: boolean;
  privateRoomsEnabled: boolean;
  updatedAt: string | null;
  updatedBy: string | null;
}

let inMemoryLobbyFeatures: LobbyFeatureState = {
  tournamentsEnabled: true,
  privateRoomsEnabled: true,
  updatedAt: null,
  updatedBy: null,
};

async function readLobbyFeaturesState(): Promise<LobbyFeatureState> {
  if (mongoose.connection.readyState === 1) {
    try {
      const doc = await PlatformSettings.findById(LOBBY_FEATURES_ID).lean();
      if (doc) {
        const state: LobbyFeatureState = {
          tournamentsEnabled: doc.tournamentsEnabled !== false,
          privateRoomsEnabled: doc.privateRoomsEnabled !== false,
          updatedAt: doc.updatedAt ? new Date(doc.updatedAt).toISOString() : null,
          updatedBy: doc.updatedBy ?? null,
        };
        inMemoryLobbyFeatures = state;
        return state;
      }
    } catch {
      // Fall back to game-service or memory
    }
  }

  try {
    const resp = await axios.get(`${ENV.GAME_SERVICE_URL}/api/admin/lobby-features`, {
      headers: { 'X-Admin-Key': ENV.ADMIN_API_KEY },
      timeout: 2000,
    });
    if (resp.data) {
      inMemoryLobbyFeatures = {
        tournamentsEnabled: resp.data.tournamentsEnabled !== false,
        privateRoomsEnabled: resp.data.privateRoomsEnabled !== false,
        updatedAt: resp.data.updatedAt ?? null,
        updatedBy: resp.data.updatedBy ?? null,
      };
      return inMemoryLobbyFeatures;
    }
  } catch {
    // Offline fallback
  }

  return inMemoryLobbyFeatures;
}

export async function getLobbyFeatures(req: Request, res: Response): Promise<void> {
  try {
    const features = await readLobbyFeaturesState();
    res.json({ success: true, features });
  } catch (err: any) {
    res.status(500).json({ success: false, message: err.message });
  }
}

export async function updateLobbyFeatures(req: AdminAuthRequest, res: Response): Promise<void> {
  try {
    const { tournamentsEnabled, privateRoomsEnabled } = req.body ?? {};
    const hasTournaments = typeof tournamentsEnabled === 'boolean';
    const hasPrivateRooms = typeof privateRoomsEnabled === 'boolean';
    if (!hasTournaments && !hasPrivateRooms) {
      res.status(400).json({
        success: false,
        message: 'Provide boolean tournamentsEnabled and/or privateRoomsEnabled',
      });
      return;
    }

    const current = await readLobbyFeaturesState();
    const nextState: LobbyFeatureState = {
      tournamentsEnabled: hasTournaments ? tournamentsEnabled : current.tournamentsEnabled,
      privateRoomsEnabled: hasPrivateRooms ? privateRoomsEnabled : current.privateRoomsEnabled,
      updatedAt: new Date().toISOString(),
      updatedBy: req.adminUser?.username ?? 'admin',
    };

    if (mongoose.connection.readyState === 1) {
      await PlatformSettings.findOneAndUpdate(
        { _id: LOBBY_FEATURES_ID },
        {
          $set: {
            tournamentsEnabled: nextState.tournamentsEnabled,
            privateRoomsEnabled: nextState.privateRoomsEnabled,
            updatedAt: new Date(nextState.updatedAt!),
            updatedBy: nextState.updatedBy ?? undefined,
          },
        },
        { upsert: true, new: true }
      );
    }

    inMemoryLobbyFeatures = nextState;

    try {
      await axios.put(
        `${ENV.GAME_SERVICE_URL}/api/admin/lobby-features`,
        {
          tournamentsEnabled: nextState.tournamentsEnabled,
          privateRoomsEnabled: nextState.privateRoomsEnabled,
          updatedBy: nextState.updatedBy,
        },
        {
          headers: { 'X-Admin-Key': ENV.ADMIN_API_KEY },
          timeout: 2500,
        }
      );
    } catch {
      // MongoDB persistence still ensures multi-node game-service convergence within cache TTL
    }

    if (req.adminUser && mongoose.connection.readyState === 1) {
      await AuditLog.create({
        adminId: req.adminUser.id,
        adminUsername: req.adminUser.username,
        action: 'UPDATE_LOBBY_FEATURES',
        resource: 'PLATFORM:LOBBY_FEATURES',
        details: {
          tournamentsEnabled: nextState.tournamentsEnabled,
          privateRoomsEnabled: nextState.privateRoomsEnabled,
        },
        ipAddress: req.ip,
      });
    }

    res.json({
      success: true,
      message: 'User lobby feature visibility updated',
      features: nextState,
    });
  } catch (err: any) {
    res.status(500).json({ success: false, message: err.message });
  }
}

export async function getRulesetConfigs(req: Request, res: Response): Promise<void> {
  const merged: Record<string, any> = {};
  for (const [key, val] of Object.entries(DEFAULT_CONFIGS)) {
    merged[key] = { ...val, ...(liveOverrides[key] || {}) };
  }
  res.json({ success: true, configs: merged });
}

export async function updateRulesetConfig(req: AdminAuthRequest, res: Response): Promise<void> {
  try {
    const { variantId } = req.params;
    const vId = String(variantId || '').toUpperCase();
    const updates = req.body;

    if (!DEFAULT_CONFIGS[vId]) {
      res.status(404).json({ success: false, message: `Unknown variant ruleset: ${variantId}` });
      return;
    }

    liveOverrides[vId] = { ...(liveOverrides[vId] || {}), ...updates };

    if (req.adminUser) {
      await AuditLog.create({
        adminId: req.adminUser.id,
        adminUsername: req.adminUser.username,
        action: 'UPDATE_RULESET_CONFIG',
        resource: `RULESET:${vId}`,
        details: updates,
      });
    }

    res.json({
      success: true,
      message: `Config updated for ${vId}`,
      config: { ...DEFAULT_CONFIGS[vId], ...liveOverrides[vId] },
    });
  } catch (err: any) {
    res.status(500).json({ success: false, message: err.message });
  }
}
