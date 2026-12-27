import { describe, expect, it } from 'vitest';
import { addDays, clock, clockOn, deadline, deadlineMinute, duration, formatDate, hourMarks, minuteOn, timeOf } from './time';

describe('times', () => {
  it('shows the clock time that the backend sent, whatever the time zone of the browser', () => {
    expect(clock('2027-01-15T18:30:00+05:30')).toBe('18:30');
    expect(formatDate('2027-01-15')).toBe('Friday, 15 January 2027');
  });

  it('adds the date when a time is after midnight', () => {
    expect(clockOn('2027-01-15T23:59:59+05:30', '2027-01-15')).toBe('23:59');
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
    [7230, '2 h'],
  ])('writes %i seconds as %s', (seconds, text) => {
    expect(duration(seconds)).toBe(text);
  });

  it('keeps the seconds of a long time when figures have to add up', () => {
    expect(duration(13_650, true)).toBe('3 h 47 min 30 s');
    expect(duration(13_650)).toBe('3 h 47 min');
  });

  it('never labels so many hours that they would overlap', () => {
    expect(hourMarks(1080, 1380)).toEqual([1080, 1140, 1200, 1260, 1320, 1380]);
    for (let until = 90; until <= 48 * 60; until += 45) expect(hourMarks(0, until).length).toBeLessThanOrEqual(7);
  });
});
