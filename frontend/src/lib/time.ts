import type { MemberDetails } from '../api/types';

const DAY_MINUTES = 24 * 60;

/** Reads "2027-01-15" as that calendar day, whatever the time zone of the browser. */
function day(date: string): Date {
  return new Date(`${date}T00:00:00Z`);
}

const longDate = new Intl.DateTimeFormat('en-GB', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' });
const shortDate = new Intl.DateTimeFormat('en-GB', { weekday: 'short', day: 'numeric', month: 'short', timeZone: 'UTC' });

export const formatDate = (date: string) => longDate.format(day(date));
export const formatShortDate = (date: string) => shortDate.format(day(date)).replace(',', '');

export function addDays(date: string, days: number): string {
  const result = day(date);
  result.setUTCDate(result.getUTCDate() + days);
  return result.toISOString().slice(0, 10);
}

/**
 * The backend sends times with their own offset, so the written clock time is the local one. Times are
 * never rounded. Seconds appear when there are any, because otherwise start, end and length would not
 * add up, and a train would seem to leave earlier or arrive sooner than it does.
 */
export const clock = (moment: string) => (moment.slice(16, 19) === ':00' ? moment.slice(11, 16) : moment.slice(11, 19));
export const dateOf = (moment: string) => moment.slice(0, 10);

/** "00:40 (Sat 16 Jan)" when the moment is not on the travel date, and "18:30" when it is. */
export function clockOn(moment: string, travelDate: string): string {
  return dateOf(moment) === travelDate ? clock(moment) : `${clock(moment)} (${formatShortDate(dateOf(moment))})`;
}

const secondsBetween = (from: string, until: string) => (Date.parse(until) - Date.parse(from)) / 1000;

/** "1 h 30 min", "45 min", "2 h" or, when there are seconds, "4 h 30 s". Nothing is rounded away. */
export function duration(seconds: number): string {
  const total = Math.abs(Math.round(seconds));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const rest = total % 60;
  const parts = [];
  if (hours) parts.push(`${hours} h`);
  if (minutes) parts.push(`${minutes} min`);
  if (rest) parts.push(`${rest} s`);
  return parts.join(' ') || '0 min';
}

/** What is left between an arrival and a deadline. It is negative when the deadline has passed. */
export function secondsToSpare(arrival: string, member: Pick<MemberDetails, 'homeBy' | 'homeByNextDay'>, travelDate: string): number {
  return Math.round(deadlineMinute(member) * 60 - minuteOn(arrival, travelDate) * 60);
}

const momentFormat = new Intl.DateTimeFormat('en-GB', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
  timeZone: 'Asia/Kolkata',
});

/** "Tue 29 Dec at 23:16", in the time zone of the timetable, for a moment such as the end of a plan. */
export function formatMoment(moment: string | number): string {
  const parts = Object.fromEntries(momentFormat.formatToParts(new Date(moment)).map((part) => [part.type, part.value]));
  return `${parts.weekday} ${parts.day} ${parts.month} at ${parts.hour}:${parts.minute}`;
}

/** Whether the day of a meeting is not over yet at a moment. */
export const endsAfter = (travelDate: string, moment: string | number) =>
  Date.parse(`${addDays(travelDate, 1)}T00:00:00+05:30`) > new Date(moment).getTime();

export function minutesOf(time: string): number {
  return Number(time.slice(0, 2)) * 60 + Number(time.slice(3, 5));
}

export function timeOf(minutes: number): string {
  const inDay = ((minutes % DAY_MINUTES) + DAY_MINUTES) % DAY_MINUTES;
  return `${String(Math.floor(inDay / 60)).padStart(2, '0')}:${String(inDay % 60).padStart(2, '0')}`;
}

/** Minutes from midnight on the travel date, so a deadline on the next day is more than 1440. */
export const startMinute = (member: Pick<MemberDetails, 'availableFrom'>) => minutesOf(member.availableFrom);
export const deadlineMinute = (member: Pick<MemberDetails, 'homeBy' | 'homeByNextDay'>) =>
  minutesOf(member.homeBy) + (member.homeByNextDay ? DAY_MINUTES : 0);

export function deadline(member: Pick<MemberDetails, 'homeBy' | 'homeByNextDay'>, travelDate: string): string {
  return member.homeByNextDay ? `${member.homeBy} (${formatShortDate(addDays(travelDate, 1))})` : member.homeBy;
}

/** A moment as minutes from midnight on the travel date. */
export function minuteOn(moment: string, travelDate: string): number {
  return secondsBetween(`${travelDate}T00:00:00${moment.slice(19)}`, moment) / 60;
}

/** Centers a label on its hour, except at the ends, where it would stick out of the chart. */
export const markShift = (percent: number) => (percent < 4 ? '0' : percent > 96 ? '-100%' : '-50%');

/** Whole hours to label on a chart, at most six of them, so that they fit on a phone. */
export function hourMarks(from: number, until: number): number[] {
  const hours = Math.ceil(until / 60) - Math.floor(from / 60);
  const step = [1, 2, 3, 4, 6, 8, 12].find((size) => hours / size <= 5) ?? 12;
  const marks = [];
  for (let hour = Math.ceil(from / 60 / step) * step; hour * 60 <= until; hour += step) marks.push(hour * 60);
  return marks;
}
