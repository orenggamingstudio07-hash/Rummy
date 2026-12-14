import { describe, it, expect } from 'vitest';
import { getAvatarForPlayer, isBoyCharacterId, resolveOpponentAvatarPhoto } from './avatarUtils';

describe('avatarUtils bot gender rules', () => {
  it('forces boy photos and male character fallbacks when maleOnly is true', () => {
    const samples = [
      'Kevin Varghese',
      'Satyajit Kar',
      'rohan_47',
      'patil_108',
      '412_rahul',
      'BOT_a1b2',
      'Vikram Dutta',
      'mehta_112',
      'turbo_306',
    ];
    for (const id of samples) {
      const av = getAvatarForPlayer(id, true);
      expect(av.photo).toMatch(/^\/avatars\/boys\/boy-\d{2}\.webp$/);
      expect(av.photo).not.toContain('/girls/');
      expect(av.id).not.toBe('diva');
      expect(av.id).not.toBe('ace_queen');
    }
  });

  it('rejects girl character avatarIds for bots while preserving chosen avatars for humans', () => {
    expect(isBoyCharacterId('boy-03')).toBe(true);
    expect(isBoyCharacterId('girl-03')).toBe(false);

    const botWithGirlAvatar = resolveOpponentAvatarPhoto('rohan_47', 'BOT_1', 'girl-05', true);
    expect(botWithGirlAvatar).toMatch(/^\/avatars\/boys\/boy-\d{2}\.webp$/);

    const botWithBoyAvatar = resolveOpponentAvatarPhoto('rohan_47', 'BOT_1', 'boy-09', true);
    expect(botWithBoyAvatar).toBe('/avatars/boys/boy-09.webp');

    const humanWithGirlAvatar = resolveOpponentAvatarPhoto('Priya', 'USR_1', 'girl-05', false);
    expect(humanWithGirlAvatar).toBe('/avatars/girls/girl-05.webp');
  });
});
