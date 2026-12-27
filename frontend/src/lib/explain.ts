import type { Recommendation } from '../api/types';
import { duration } from './time';

const plural = (count: number, word: string) => `${count} ${word}${count === 1 ? '' : 's'}`;

/** Lists names as "Asha", "Asha and Bilal" or "Asha, Bilal and Chen". */
export function names(list: string[]): string {
  return list.length < 2 ? (list[0] ?? '') : `${list.slice(0, -1).join(', ')} and ${list.at(-1) ?? ''}`;
}

export function namesOf(recommendation: Recommendation, memberIds: string[]): string {
  return names(recommendation.itineraries.filter((each) => memberIds.includes(each.memberId)).map((each) => each.name));
}

/**
 * Says why the backend put one station before the next. It compares the returned values in the
 * order that the backend ranks by, and does not rank anything itself.
 */
export function whyBefore(better: Recommendation, other: Recommendation): string {
  const longer = better.durationSeconds - other.durationSeconds;
  if (longer > 0) return `${duration(longer)} longer together than ${other.station.name}`;
  const fairer = other.longestReservedSeconds - better.longestReservedSeconds;
  if (fairer > 0) {
    return `the same time together as ${other.station.name}, but nobody gives up more than ${duration(better.longestReservedSeconds)} to travel`;
  }
  const fewer = other.totalChanges - better.totalChanges;
  if (fewer > 0) return `the same time and travel as ${other.station.name}, with ${plural(fewer, 'fewer change')}`;
  return `equal to ${other.station.name} in every way we compare, so the order is only alphabetical`;
}

export const changesText = (count: number) => (count === 0 ? 'Direct' : plural(count, 'change'));
export const stopsText = (count: number) => plural(count, 'stop');
