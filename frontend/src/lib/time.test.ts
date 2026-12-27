import { describe, expect, it } from 'vitest';
import {
  addDays,
  clock,
  clockOn,
  deadline,
  deadlineMinute,
  duration,
  endsAfter,
  formatDate,
  formatMoment,
  hourMarks,
  minuteOn,
  secondsToSpare,
  timeOf,
} from './time';

describe('times', () => {
  it('shows the clock time that the backend sent, whatever the time zone of the browser', () => {
    expect(clock('2027-01-15T18:30:00+05:30')).toBe('18:30');
    expect(formatDate('2027-01-15')).toBe('Friday, 15 January 2027');
  });

  it('adds the date when a time is after midnight', () => {
    expect(clockOn('2027-01-15T23:59:59+05:30', '2027-01-15')).toBe('23:59:59');
    expect(clockOn('2027-01-16T00:00:00+05:30', '2027-01-15')).toBe('00:00 (Sat 16 Jan)');
  });

  it('places moments and deadlines on one axis that continues past midnight', () => {
    expect(minuteOn('2027-01-16T00:40:30+05:30', '2027-01-15')).toBe(1480.5);
    expect(deadlineMinute({ homeBy: '00:40', homeByNextDay: true })).toBe(1480);
    expect(deadline({ homeBy: '00:40', homeByNextDay: true }, '2027-12-31')).toBe('00:40 (Sat 1 Jan)');
    expect(timeOf(1480)).toBe('00:40');
  });

  it('crosses the end of a month and of a leap February', () => {
    expect(addDays('2027-12-31', 1)).toBe('2028-01-01');
    expect(addDays('2028-02-28', 1)).toBe('2028-02-29');
  });

  it.each([
    [0, '0 min'],
    [30, '30 s'],
    [90, '1 min 30 s'],
    [3600, '1 h'],
    [5400, '1 h 30 min'],
    [7230, '2 h 0 min 30 s'],
    [3601, '1 h 0 min 1 s'],
    [3599, '59 min 59 s'],
  ])('writes %i seconds as %s', (seconds, text) => {
    expect(duration(seconds)).toBe(text);
  });

  // Three meetings of the sample timetable, which looked contradictory while their seconds were hidden.
  it.each([
    ['2027-03-19T18:44:00+05:30', '2027-03-19T22:44:30+05:30', '18:44', '22:44:30', '4 h 0 min 30 s'],
    ['2027-03-19T18:48:30+05:30', '2027-03-19T22:49:00+05:30', '18:48:30', '22:49', '4 h 0 min 30 s'],
    ['2027-03-19T18:40:30+05:30', '2027-03-19T22:40:00+05:30', '18:40:30', '22:40', '3 h 59 min 30 s'],
  ])('shows a start, an end and a length that add up (%s)', (start, end, shownStart, shownEnd, length) => {
    expect([clock(start), clock(end)]).toEqual([shownStart, shownEnd]);
    expect(duration((Date.parse(end) - Date.parse(start)) / 1000)).toBe(length);
  });

  it('counts what is left before a deadline to the second, also after midnight', () => {
    const evening = { homeBy: '23:15', homeByNextDay: false };
    expect(secondsToSpare('2027-03-19T23:06:30+05:30', evening, '2027-03-19')).toBe(510);
    expect(secondsToSpare('2027-03-19T23:15:00+05:30', evening, '2027-03-19')).toBe(0);
    expect(secondsToSpare('2027-03-19T23:15:01+05:30', evening, '2027-03-19')).toBe(-1);
    const night = { homeBy: '00:30', homeByNextDay: true };
    expect(secondsToSpare('2027-03-19T23:59:59+05:30', night, '2027-03-19')).toBe(1801);
    expect(secondsToSpare('2027-03-20T00:29:30+05:30', night, '2027-03-19')).toBe(30);
  });

  it('gives the end of a plan in the time zone of the timetable', () => {
    // Still the 29th in UTC, and already the 30th in Delhi.
    expect(formatMoment('2026-12-29T18:45:10.123456Z')).toBe('Wed 30 Dec at 00:15');
    expect(endsAfter('2026-12-29', '2026-12-29T18:29:59Z')).toBe(true);
    expect(endsAfter('2026-12-29', '2026-12-29T18:30:00Z')).toBe(false);
  });

  it('never labels so many hours that they would overlap', () => {
    expect(hourMarks(1080, 1380)).toEqual([1080, 1140, 1200, 1260, 1320, 1380]);
    for (let until = 90; until <= 48 * 60; until += 45) expect(hourMarks(0, until).length).toBeLessThanOrEqual(7);
  });
});
