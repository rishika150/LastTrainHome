import { expect, it } from 'vitest';
import { parseInvitation } from './invitation';

const ID = '3f2b8c1e-0f7a-4b8e-9b56-2f3c1d4e5a6b';
const SECRET = 'A'.repeat(42) + '_';

it('reads a whole link, only its last part, and text around it', () => {
  const expected = { groupId: ID, secret: SECRET };
  expect(parseInvitation(`https://example.org/join#${ID}.${SECRET}`)).toEqual(expected);
  expect(parseInvitation(`#${ID}.${SECRET}`)).toEqual(expected);
  expect(parseInvitation(`Join us: https://example.org/join#${ID}.${SECRET}\n`)).toEqual(expected);
});

it.each(['', 'https://example.org/join', `#${ID}`, `#${ID}.${SECRET.slice(1)}`, `#${ID}.${SECRET}x`])('refuses "%s"', (text) => {
  expect(parseInvitation(text)).toBeNull();
});
