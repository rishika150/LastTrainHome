import { type APIRequestContext, type Browser, expect, type Page, test } from '@playwright/test';
import type { Group, InvitedGroup, Member, MemberDetails, Settings } from '../src/api/types';

/** A Tuesday that the sample timetable covers. */
export const DATE = '2027-03-16';

export const SETTINGS: Settings = { travelDate: DATE, minimumMinutes: 60, bufferMinutes: 2 };

export const member = (name: string, originStationId: string, change: Partial<MemberDetails> = {}): MemberDetails => ({
  name,
  originStationId,
  homeStationId: originStationId,
  availableFrom: '18:00',
  homeBy: '23:00',
  homeByNextDay: false,
  maxChanges: 2,
  ...change,
});

export const ASHA = member('Asha', 'UNIVERSITY', { homeBy: '23:15' });
export const BILAL = member('Bilal', 'AIRPORT', { availableFrom: '18:20', homeBy: '23:30' });
export const CHITRA = member('Chitra', 'SOUTH_DEPOT', { homeStationId: 'HOSTEL_ROAD', homeBy: '00:20', homeByNextDay: true });
export const DEV = member('Dev', 'HILLTOP', { availableFrom: '18:10', homeBy: '22:50' });

/** Sends a change the way the application does, with the token that protects against forged requests. */
export async function send<T>(request: APIRequestContext, method: string, path: string, body?: unknown, revision?: number): Promise<T> {
  await request.get('/api/csrf');
  const token = (await request.storageState()).cookies.find((cookie) => cookie.name === 'XSRF-TOKEN')?.value ?? '';
  const response = await request.fetch(`/api${path}`, {
    method,
    headers: { 'X-XSRF-TOKEN': token, ...(revision === undefined ? {} : { 'If-Match': `"${revision}"` }) },
    ...(body === undefined ? {} : { data: body }),
  });
  expect(response.ok(), `${method} ${path}: ${response.status()} ${await response.text()}`).toBe(true);
  return (response.status() === 204 ? undefined : await response.json()) as T;
}

export const invitationOf = (url: string) => {
  const [groupId = '', secret = ''] = (url.split('#')[1] ?? '').split('.');
  return { groupId, secret };
};

/** Makes the page's visitor the host of a new group, without going through the screens. */
export async function createGroup(page: Page, host: MemberDetails | null, settings: Partial<Settings> = {}): Promise<InvitedGroup> {
  const created = await send<InvitedGroup>(page.request, 'POST', '/groups', { ...SETTINGS, ...settings });
  if (host) await send(page.request, 'POST', `/groups/${created.group.id}/members`, { member: host });
  return created;
}

/** Joins as another person, in a browser of their own. */
export async function joinAs(browser: Browser, invitationUrl: string, details: MemberDetails): Promise<Page> {
  const context = await browser.newContext({ baseURL: test.info().project.use.baseURL ?? '' });
  const page = await context.newPage();
  const { groupId, secret } = invitationOf(invitationUrl);
  await send(page.request, 'POST', `/groups/${groupId}/members`, { invitation: secret, member: details });
  return page;
}

/** A group with the page's visitor as host and first member. */
export async function groupOf(page: Page, browser: Browser, members: [MemberDetails, ...MemberDetails[]], settings: Partial<Settings> = {}) {
  const [host, ...others] = members;
  const { group, invitationUrl } = await createGroup(page, host, settings);
  const pages: Page[] = [];
  for (const other of others) pages.push(await joinAs(browser, invitationUrl, other));
  return { id: group.id, invitationUrl, pages };
}

/** Changes a member's own details behind the page's back, as if from another device. */
export async function changeQuietly(page: Page, groupId: string, change: Partial<MemberDetails>) {
  const group = (await (await page.request.get(`/api/groups/${groupId}`)).json()) as Group;
  const me = group.members.find((each) => each.id === group.you.memberId) as Member;
  const { id, ...details } = me;
  await send(page.request, 'PUT', `/groups/${groupId}/members/${id}`, { ...details, ...change }, group.revision);
}

export async function pickStation(page: Page, label: string, name: string) {
  const field = page.getByRole('combobox', { name: label });
  await field.click();
  await field.fill(name);
  await page.getByRole('option', { name, exact: true }).click();
}

/** The exact local time of a moment, with seconds only when there are any. Written again here, to check the page's own way. */
export function exactTime(moment: string): string {
  const [, hours, minutes, seconds] = /T(\d\d):(\d\d):(\d\d)/.exec(moment) ?? [];
  return seconds === '00' ? `${hours}:${minutes}` : `${hours}:${minutes}:${seconds}`;
}

/** Reads "4 h 30 s" as seconds. */
export function secondsIn(text: string): number {
  const amount = (unit: string) => Number(new RegExp(`(\\d+) ${unit}\\b`).exec(text)?.[1] ?? 0);
  return amount('h') * 3600 + amount('min') * 60 + amount('s');
}

export async function expectNoSidewaysScroll(page: Page) {
  const extra = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(extra, 'pixels that the page is wider than the screen').toBeLessThanOrEqual(0);
}

/** What happens when someone returns to a tab: it reads the group again. */
export async function returnToTab(page: Page) {
  const read = page.waitForResponse((response) => /\/api\/groups\/[^/]+$/.test(response.url()) && response.request().method() === 'GET');
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await read;
}

export async function readGroup(page: Page, groupId: string): Promise<Group> {
  return (await (await page.request.get(`/api/groups/${groupId}`)).json()) as Group;
}
