import React, { useState, useEffect, useCallback } from 'react';
import { Eye, EyeOff, Trophy, DoorOpen, CheckCircle, AlertTriangle } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';

export type LobbyFeatureKey = 'tournamentsEnabled' | 'privateRoomsEnabled';

export interface LobbyFeatureState {
  tournamentsEnabled: boolean;
  privateRoomsEnabled: boolean;
  updatedAt?: string | null;
  updatedBy?: string | null;
}

export function useLobbyFeatures() {
  const { user } = useAuth();
  const canEdit = user?.role === 'SUPER_ADMIN' || user?.role === 'GAME_OPERATOR';

  const [features, setFeatures] = useState<LobbyFeatureState>({
    tournamentsEnabled: true,
    privateRoomsEnabled: true,
    updatedAt: null,
    updatedBy: null,
  });
  const [loading, setLoading] = useState(true);
  const [savingKey, setSavingKey] = useState<LobbyFeatureKey | null>(null);
  const [feedback, setFeedback] = useState<{ kind: 'ok' | 'err'; text: string } | null>(null);

  const refreshFeatures = useCallback(async () => {
    try {
      const res = await api.get('/config/lobby-features');
      if (res.data?.success && res.data.features) {
        setFeatures(res.data.features);
      }
    } catch (err: any) {
      setFeedback({
        kind: 'err',
        text: err?.response?.data?.message || 'Failed to load user lobby visibility settings',
      });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    refreshFeatures();
  }, [refreshFeatures]);

  const toggleFeature = useCallback(
    async (key: LobbyFeatureKey, nextValue?: boolean) => {
      if (!canEdit) return;
      const target = typeof nextValue === 'boolean' ? nextValue : !features[key];
      setSavingKey(key);
      setFeedback(null);
      try {
        const res = await api.put('/config/lobby-features', { [key]: target });
        if (res.data?.success && res.data.features) {
          setFeatures(res.data.features);
        } else {
          setFeatures((prev) => ({ ...prev, [key]: target }));
        }
        const label = key === 'tournamentsEnabled' ? 'Tournaments' : 'Private Rooms';
        setFeedback({
          kind: 'ok',
          text: `${label} ${target ? 'ENABLED (visible on user side)' : 'DISABLED (hidden on user side)'}`,
        });
        window.setTimeout(() => setFeedback(null), 3500);
      } catch (err: any) {
        setFeedback({
          kind: 'err',
          text: err?.response?.data?.message || err?.message || 'Failed to update setting',
        });
      } finally {
        setSavingKey(null);
      }
    },
    [canEdit, features]
  );

  return { features, loading, savingKey, feedback, canEdit, refreshFeatures, toggleFeature };
}

const SwitchTrack: React.FC<{ enabled: boolean; busy: boolean }> = ({ enabled, busy }) => (
  <span
    aria-hidden
    style={{
      position: 'relative',
      display: 'inline-flex',
      alignItems: 'center',
      width: 42,
      height: 22,
      borderRadius: 999,
      padding: 2,
      background: enabled ? 'rgba(16, 185, 129, 0.85)' : 'rgba(244, 63, 94, 0.45)',
      border: enabled ? '1px solid rgba(52, 211, 153, 0.9)' : '1px solid rgba(251, 113, 133, 0.6)',
      opacity: busy ? 0.65 : 1,
      transition: 'background 0.2s ease',
      flexShrink: 0,
    }}
  >
    <span
      style={{
        width: 16,
        height: 16,
        borderRadius: '50%',
        background: '#fff',
        transform: enabled ? 'translateX(20px)' : 'translateX(0px)',
        transition: 'transform 0.2s ease',
        boxShadow: '0 1px 3px rgba(0,0,0,0.45)',
      }}
    />
  </span>
);

export const SingleFeatureVisibilitySwitch: React.FC<{
  featureKey: LobbyFeatureKey;
  label: string;
}> = ({ featureKey, label }) => {
  const { features, loading, savingKey, feedback, canEdit, toggleFeature } = useLobbyFeatures();
  const enabled = features[featureKey];
  const busy = loading || savingKey === featureKey;

  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
      <button
        type="button"
        onClick={() => toggleFeature(featureKey)}
        disabled={!canEdit || busy}
        title={
          canEdit
            ? `Click to ${enabled ? 'hide' : 'show'} ${label} on user lobby`
            : 'Read-only role cannot modify user lobby visibility'
        }
        style={{
          display: 'inline-flex',
          alignItems: 'center',
          gap: 10,
          padding: '6px 12px',
          borderRadius: 8,
          cursor: canEdit && !busy ? 'pointer' : 'not-allowed',
          background: enabled ? 'rgba(16, 185, 129, 0.12)' : 'rgba(244, 63, 94, 0.12)',
          border: enabled ? '1px solid rgba(16, 185, 129, 0.35)' : '1px solid rgba(244, 63, 94, 0.35)',
          color: '#fff',
          fontSize: 12,
          fontWeight: 600,
        }}
      >
        {enabled ? <Eye size={14} color="#34d399" /> : <EyeOff size={14} color="#fb7185" />}
        <span>User Side: {enabled ? 'Visible' : 'Hidden'}</span>
        <SwitchTrack enabled={enabled} busy={busy} />
      </button>
      {feedback && (
        <span style={{ fontSize: 11, color: feedback.kind === 'ok' ? '#34d399' : '#fda4af', fontWeight: 600 }}>
          {feedback.text}
        </span>
      )}
    </div>
  );
};

export const LobbyFeatureControlsPanel: React.FC = () => {
  const { features, loading, savingKey, feedback, canEdit, toggleFeature } = useLobbyFeatures();

  const items: Array<{
    key: LobbyFeatureKey;
    title: string;
    desc: string;
    icon: React.ReactNode;
  }> = [
    {
      key: 'tournamentsEnabled',
      title: 'Tournaments (User Lobby)',
      desc: 'Controls whether players can see the Tournaments tab/card, view tournament lists, and register for new tournaments.',
      icon: <Trophy size={17} color="var(--accent-gold)" />,
    },
    {
      key: 'privateRoomsEnabled',
      title: 'Private Room (User Lobby)',
      desc: 'Controls whether players can see the Private Room tab/card, create new rooms, or join rooms by code.',
      icon: <DoorOpen size={17} color="var(--accent-emerald)" />,
    },
  ];

  return (
    <div className="table-panel" style={{ padding: '16px', marginBottom: '18px' }}>
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          flexWrap: 'wrap',
          gap: '8px',
          marginBottom: '12px',
          borderBottom: '1px solid var(--border-subtle)',
          paddingBottom: '10px',
        }}
      >
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            <Eye size={16} color="var(--accent-emerald)" />
            <span style={{ fontSize: '14px', fontWeight: 700, color: '#fff' }}>
              User Lobby Feature Visibility
            </span>
          </div>
          <p style={{ fontSize: '12px', color: 'var(--text-muted)', marginTop: '2px' }}>
            Enable or disable Tournaments and Private Rooms on the user app in real time.
          </p>
        </div>
        {features.updatedAt && (
          <span style={{ fontSize: '11px', color: 'var(--text-dim)' }}>
            Last updated {new Date(features.updatedAt).toLocaleString('en-IN')}
            {features.updatedBy ? ` by ${features.updatedBy}` : ''}
          </span>
        )}
      </div>

      {feedback && (
        <div
          className={`admin-alert ${feedback.kind === 'ok' ? 'admin-alert-success' : 'admin-alert-error'}`}
          style={{ marginBottom: '12px' }}
        >
          {feedback.kind === 'ok' ? <CheckCircle size={14} /> : <AlertTriangle size={14} />}
          <span>{feedback.text}</span>
        </div>
      )}

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '12px' }}>
        {items.map((item) => {
          const enabled = features[item.key];
          const busy = loading || savingKey === item.key;
          return (
            <div
              key={item.key}
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: '14px',
                padding: '14px',
                borderRadius: '8px',
                background: 'rgba(255,255,255,0.03)',
                border: enabled
                  ? '1px solid rgba(16, 185, 129, 0.32)'
                  : '1px solid rgba(244, 63, 94, 0.32)',
              }}
            >
              <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap' }}>
                  {item.icon}
                  <span style={{ fontSize: '13.5px', fontWeight: 700, color: '#fff' }}>{item.title}</span>
                  <span className={`badge ${enabled ? 'badge-emerald' : 'badge-rose'}`} style={{ fontSize: '10px' }}>
                    {enabled ? 'ENABLED · VISIBLE' : 'DISABLED · HIDDEN'}
                  </span>
                </div>
                <p style={{ fontSize: '11.5px', color: 'var(--text-muted)', lineHeight: 1.4 }}>{item.desc}</p>
              </div>

              <button
                type="button"
                role="switch"
                aria-checked={enabled}
                aria-label={`Toggle ${item.title}`}
                onClick={() => toggleFeature(item.key)}
                disabled={!canEdit || busy}
                style={{
                  background: 'transparent',
                  border: 'none',
                  cursor: canEdit && !busy ? 'pointer' : 'not-allowed',
                  padding: 4,
                  display: 'flex',
                  alignItems: 'center',
                }}
              >
                <SwitchTrack enabled={enabled} busy={busy} />
              </button>
            </div>
          );
        })}
      </div>
    </div>
  );
};
