import { expect, it } from 'vitest';
import { recommendation } from '../test-data';
import { differences, names, whyBefore } from './explain';

const other = recommendation({ station: { id: 'LAKE', name: 'Lake' } });

it('names the first difference in the order that the ranking uses', () => {
  const better = { durationSeconds: 5460, longestReservedSeconds: 3000, totalChanges: 0 };
  expect(whyBefore(recommendation(better), other)).toBe('1 min more time together than Lake');
  expect(whyBefore(recommendation({ ...better, durationSeconds: 5400 }), other)).toContain('with 10 min less maximum reserved travel time');
  expect(whyBefore(recommendation({ totalChanges: 1 }), other)).toContain('1 fewer change');
  expect(whyBefore(recommendation(), other)).toContain('only alphabetical');
});

it('says exactly how a station differs from the best one, also by seconds', () => {
  const best = recommendation({ durationSeconds: 14_430, longestReservedSeconds: 3870, totalChanges: 3 });
  const museum = recommendation({ durationSeconds: 14_430, longestReservedSeconds: 3990, totalChanges: 2 });
  const hostel = recommendation({ durationSeconds: 14_370, longestReservedSeconds: 3840, totalChanges: 3 });
  expect(differences(best, museum)).toEqual(['same meeting duration', '2 min more reserved travel time', '1 fewer change']);
  expect(differences(best, hostel)).toEqual(['1 min less together', '30 s less reserved travel time', 'same number of changes']);
});

it('joins names as people would', () => {
  expect([[], ['Asha'], ['Asha', 'Bilal'], ['Asha', 'Bilal', 'Chitra']].map(names)).toEqual(['', 'Asha', 'Asha and Bilal', 'Asha, Bilal and Chitra']);
});
