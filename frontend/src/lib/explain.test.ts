import { expect, it } from 'vitest';
import { recommendation } from '../test-data';
import { names, whyBefore } from './explain';

const other = recommendation({ station: { id: 'LAKE', name: 'Lake' } });

it('names the first difference in the order that the ranking uses', () => {
  const better = { durationSeconds: 5460, longestReservedSeconds: 3000, totalChanges: 0 };
  expect(whyBefore(recommendation(better), other)).toBe('1 min longer together than Lake');
  expect(whyBefore(recommendation({ ...better, durationSeconds: 5400 }), other)).toContain('nobody gives up more than 50 min');
  expect(whyBefore(recommendation({ totalChanges: 1 }), other)).toContain('1 fewer change');
  expect(whyBefore(recommendation(), other)).toContain('only alphabetical');
});

it('joins names as people would', () => {
  expect([[], ['Asha'], ['Asha', 'Bilal'], ['Asha', 'Bilal', 'Chitra']].map(names)).toEqual(['', 'Asha', 'Asha and Bilal', 'Asha, Bilal and Chitra']);
});
