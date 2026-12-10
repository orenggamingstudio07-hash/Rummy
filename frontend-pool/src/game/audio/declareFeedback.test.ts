import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { soundEngine } from './soundEngine';
import {
  clearDeclareFeedback,
  getDeclareFeedbackSnapshot,
  triggerValidShowFeedback,
  triggerWrongShowFeedback,
} from './declareFeedback';

describe('declareFeedback pre-result audio and hold gate', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    clearDeclareFeedback(true);
    vi.stubGlobal('window', globalThis);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    vi.useRealTimers();
    clearDeclareFeedback(true);
  });

  it('plays valid_show voice and holds result modal briefly until audio completes', () => {
    vi.spyOn(soundEngine, 'isMuted').mockReturnValue(false);
    vi.spyOn(soundEngine, 'isVoiceEnabled').mockReturnValue(true);

    let capturedOnEnded: (() => void) | undefined;
    const playValidSpy = vi
      .spyOn(soundEngine, 'playValidShow')
      .mockImplementation((onEnded) => {
        capturedOnEnded = onEnded;
      });

    expect(triggerValidShowFeedback('T1:G1:1')).toBe(true);
    // Deduplicates repeat triggers for the same round
    expect(triggerValidShowFeedback('T1:G1:1')).toBe(false);
    expect(playValidSpy).toHaveBeenCalledTimes(1);

    expect(getDeclareFeedbackSnapshot()).toEqual({
      holdActive: true,
      kind: 'VALID_SHOW',
      roundKey: 'T1:G1:1',
    });

    // When the clip finishes, hold clears after a brief post-voice beat
    capturedOnEnded?.();
    expect(getDeclareFeedbackSnapshot().holdActive).toBe(true);
    vi.advanceTimersByTime(200);
    expect(getDeclareFeedbackSnapshot().holdActive).toBe(false);
  });

  it('plays error + wrong_show voice and holds result modal for wrong show in 2-player', () => {
    vi.spyOn(soundEngine, 'isMuted').mockReturnValue(false);
    vi.spyOn(soundEngine, 'isVoiceEnabled').mockReturnValue(true);
    const playSpy = vi.spyOn(soundEngine, 'play').mockImplementation(() => {});

    let capturedOnEnded: (() => void) | undefined;
    const playWrongSpy = vi
      .spyOn(soundEngine, 'playWrongShow')
      .mockImplementation((onEnded) => {
        capturedOnEnded = onEnded;
      });

    expect(triggerWrongShowFeedback('T1:G1:1')).toBe(true);
    expect(playSpy).toHaveBeenCalledWith('error');
    expect(playWrongSpy).toHaveBeenCalledTimes(1);
    expect(getDeclareFeedbackSnapshot()).toEqual({
      holdActive: true,
      kind: 'WRONG_SHOW',
      roundKey: 'T1:G1:1',
    });

    // Safety fallback releases even if browser audio callback stalls
    vi.advanceTimersByTime(2800);
    expect(getDeclareFeedbackSnapshot().holdActive).toBe(false);
    expect(capturedOnEnded).toBeDefined();
  });

  it('does not block result modal when sound is muted or voice callouts are off', () => {
    vi.spyOn(soundEngine, 'isMuted').mockReturnValue(true);
    vi.spyOn(soundEngine, 'isVoiceEnabled').mockReturnValue(true);
    const playValidSpy = vi.spyOn(soundEngine, 'playValidShow').mockImplementation(() => {});

    expect(triggerValidShowFeedback('T2:G2:1')).toBe(true);
    expect(playValidSpy).toHaveBeenCalledTimes(1);
    expect(getDeclareFeedbackSnapshot().holdActive).toBe(false);
  });
});
