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
  if (longer > 0) return `${duration(longer)} more time together than ${other.station.name}`;
  const fairer = other.longestReservedSeconds - better.longestReservedSeconds;
  if (fairer > 0) return `the same meeting duration as ${other.station.name}, with ${duration(fairer)} less maximum reserved travel time`;
  const fewer = other.totalChanges - better.totalChanges;
  if (fewer > 0) return `the same meeting duration and reserved travel time as ${other.station.name}, with ${plural(fewer, 'fewer change')}`;
  return `equal to ${other.station.name} in every way we compare, so the order is only alphabetical`;
}

/** How a station differs from the first one, in the order that decides the ranking. */
export function differences(best: Recommendation, other: Recommendation): string[] {
  const shorter = best.durationSeconds - other.durationSeconds;
  const reserved = other.longestReservedSeconds - best.longestReservedSeconds;
  const changes = other.totalChanges - best.totalChanges;
  return [
    shorter === 0 ? 'same meeting duration' : `${duration(shorter)} less together`,
    reserved === 0 ? 'same reserved travel time' : `${duration(reserved)} ${reserved > 0 ? 'more' : 'less'} reserved travel time`,
    changes === 0 ? 'same number of changes' : plural(Math.abs(changes), changes > 0 ? 'more change' : 'fewer change'),
  ];
}

export const changesText = (count: number) => (count === 0 ? 'Direct' : plural(count, 'change'));
export const stopsText = (count: number) => plural(count, 'stop');
