import { execFileSync } from 'node:child_process';
import { expect, test } from '@playwright/test';
import { ASHA, BILAL, changeQuietly, CHITRA, createGroup, DATE, DEV, groupOf, joinAs, member, pickStation, send } from './helpers';

test('a host creates a plan and a friend joins in another browser with the link', async ({ page, browser }) => {
  await page.goto('/');
  await page.getByLabel('Day', { exact: true }).fill(DATE);
  await page.getByRole('button', { name: '1 h 30 min' }).click();
  await page.getByLabel('Your name').fill('Asha');
  await pickStation(page, 'Starting station', 'University');
  await page.getByRole('button', { name: 'Create plan and invite others' }).click();

  // Browsers differ in whether they write a comma after the weekday.
  await expect(page.getByRole('heading', { name: /^Tuesday,? 16 March 2027$/ })).toBeVisible();
  await expect(page.getByText('One more person has to join before a meeting can be planned.')).toBeVisible();
  const link = await page.getByLabel('Invitation link').inputValue();

  const friend = await (await browser.newContext()).newPage();
  await friend.goto(link);
  await expect(friend.getByText('for at least 1 h 30 min')).toBeVisible();
  await friend.getByLabel('Your name').fill('Chitra');
  await pickStation(friend, 'Starting station', 'South Depot');
  await friend.getByLabel('My home station is different').check();
  await pickStation(friend, 'Home station', 'Hostel Road');
  await friend.getByLabel('At home station by').fill('00:20');
  await expect(friend.getByLabel('The next day, Wed 17 Mar')).toBeChecked();
  await friend.getByRole('button', { name: 'Join plan' }).click();

  await expect(friend.getByRole('heading', { name: 'Chitra You' })).toBeVisible();
  await expect(friend.getByText('at home station by 00:20 (Wed 17 Mar)')).toBeVisible();
  expect(friend.url(), 'the secret must not stay in the address').not.toContain('#');

  await page.getByRole('button', { name: 'Refresh' }).click();
  await expect(page.getByRole('heading', { name: 'Chitra' })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Find where to meet' })).toBeVisible();
});

test('the invitation can be copied, and a new link replaces the old one', async ({ page, browser, context, browserName }) => {
  // Only Chromium lets a test read the clipboard. In the others, the test looks at what the page writes to it.
  if (browserName === 'chromium') await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  else {
    await page.addInitScript(() => {
      let copied = '';
      const clipboard = { writeText: (text: string) => Promise.resolve(void (copied = text)), readText: () => Promise.resolve(copied) };
      Object.defineProperty(navigator, 'clipboard', { value: clipboard });
    });
  }
  const { group, invitationUrl } = await createGroup(page, ASHA);
  await page.goto(`/plans/${group.id}`);
  await page.getByRole('button', { name: 'Make a new link' }).click();
  await page.getByRole('button', { name: 'Copy' }).click();
  await expect(page.getByRole('button', { name: 'Copied' })).toBeVisible();
  const link = await page.evaluate(() => navigator.clipboard.readText());
  expect(link).not.toBe(invitationUrl);

  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(invitationUrl);
  await expect(visitor.getByRole('heading', { name: 'This invitation does not work any more' })).toBeVisible();
  await visitor.goto('/');
  await visitor.getByRole('button', { name: 'I have an invitation' }).click();
  await visitor.getByLabel('Invitation link').fill('not a link');
  await visitor.getByRole('button', { name: 'Open invitation' }).click();
  await expect(visitor.getByText('This is not a complete invitation link')).toBeVisible();
  await visitor.getByLabel('Invitation link').fill(link);
  await visitor.getByRole('button', { name: 'Open invitation' }).click();
  await expect(visitor.getByRole('heading', { name: 'Join this plan' })).toBeVisible();
});

test('members cannot do what only the host may do', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  const [bilal] = pages;
  if (!bilal) throw new Error('Bilal has not joined');
  await bilal.goto(`/plans/${id}`);
  await expect(bilal.getByRole('button', { name: 'Edit' })).toHaveCount(1);
  for (const name of ['Meeting settings', 'Close plan', 'Make a new link', 'Remove Asha']) {
    await expect(bilal.getByRole('button', { name })).toHaveCount(0);
  }
  // Hiding a button protects nothing, so the backend has to refuse as well.
  const token = (await bilal.context().cookies()).find((cookie) => cookie.name === 'XSRF-TOKEN')?.value ?? '';
  const refused = await bilal.request.post(`/api/groups/${id}/close`, { headers: { 'X-XSRF-TOKEN': token, 'If-Match': '"3"' } });
  expect([refused.status(), ((await refused.json()) as { code: string }).code]).toEqual([403, 'HOST_ONLY']);

  const stranger = await (await browser.newContext()).newPage();
  await stranger.goto(`/plans/${id}`);
  await expect(stranger.getByRole('heading', { name: 'You are not in this plan' })).toBeVisible();
});

test('someone changes their times, and quickly says that they are late', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  // With the keyboard, because Safari does not give the focus to a button that is clicked.
  await page.getByRole('button', { name: 'Edit' }).focus();
  await page.keyboard.press('Enter');
  await page.getByLabel('At home station by').fill('22:30');
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByText('at home station by 22:30')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Edit' })).toBeFocused();

  await page.getByRole('button', { name: 'Running late' }).click();
  await page.getByText('20 min', { exact: true }).click();
  await expect(page.getByText('You would be available from 18:20 instead of 18:00.')).toBeVisible();
  await page.getByRole('button', { name: 'Save new time' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('Everyone is out between 18:20 and 22:30.')).toBeVisible();
});

test('someone can save their times although others have changed theirs meanwhile', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '19:05' });
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('at home station by 22:15')).toBeVisible();
  await expect(page.getByText('from 19:05')).toBeVisible();
});

test('an edit of the same details in two places is kept, and has to be confirmed', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  await changeQuietly(page, id, { availableFrom: '18:45' });

  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByRole('alert')).toContainText('Someone changed this plan while you were editing');
  await expect(page.getByLabel('At home station by')).toHaveValue('22:15');
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByRole('dialog')).toHaveCount(0);
  await expect(page.getByText('at home station by 22:15')).toBeVisible();
});

test('members leave or are removed, and the host closes the plan', async ({ page, browser }) => {
  const { id, pages, invitationUrl } = await groupOf(page, browser, [ASHA, BILAL, CHITRA, DEV]);
  const [bilal, chitra, dev] = pages;
  if (!bilal || !chitra || !dev) throw new Error('Not everyone has joined');

  await bilal.goto(`/plans/${id}`);
  await bilal.getByRole('button', { name: 'Leave' }).click();
  await bilal.getByRole('button', { name: 'Leave plan' }).click();
  await expect(bilal.getByRole('heading', { name: 'Where can everyone meet?' })).toBeVisible();
  await expect(bilal.getByText('Your plans')).toHaveCount(0);

  await chitra.goto(`/plans/${id}`);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Remove Chitra' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Remove' }).click();
  await expect(page.getByText('2 of 8')).toBeVisible();
  await chitra.getByRole('button', { name: 'Refresh' }).click();
  await expect(chitra.getByRole('heading', { name: 'You are not in this plan' })).toBeVisible();

  await page.getByRole('button', { name: 'Close plan' }).click();
  await page.getByRole('dialog').getByRole('button', { name: 'Close plan' }).click();
  await expect(page.getByText('This plan is closed')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Edit' })).toHaveCount(0);
  await dev.goto(`/plans/${id}/results`);
  await expect(dev.getByText('Best place to meet')).toBeVisible();
  await chitra.goto(invitationUrl);
  await expect(chitra.getByRole('heading', { name: 'This plan is closed' })).toBeVisible();
});

test('a host can manage a plan without taking part, and join later', async ({ page, browser }) => {
  const { group, invitationUrl } = await createGroup(page, null);
  await page.goto(`/plans/${group.id}`);
  await expect(page.getByText('Nobody has joined yet.')).toBeVisible();
  await joinAs(browser, invitationUrl, BILAL);
  await page.getByRole('button', { name: 'Add yourself' }).click();
  await page.getByLabel('Your name').fill('bilal');
  await pickStation(page, 'Starting station', 'Museum');
  await page.getByRole('button', { name: 'Join plan' }).click();
  await expect(page.getByRole('alert')).toContainText('already uses that name');
  await page.getByLabel('Your name').fill('Asha');
  await page.getByRole('button', { name: 'Join plan' }).click();
  await expect(page.getByRole('heading', { name: 'Asha You' })).toBeVisible();
});

test('a full plan says so to the next visitor', async ({ page, browser }) => {
  const people = Array.from({ length: 8 }, (_, index) => member(`Person ${index + 1}`, 'MUSEUM'));
  const { id, invitationUrl } = await groupOf(page, browser, people as [typeof ASHA]);
  await page.goto(`/plans/${id}`);
  await expect(page.getByText('All eight places are taken.')).toBeVisible();
  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(invitationUrl);
  await expect(visitor.getByRole('heading', { name: 'This plan is full' })).toBeVisible();
});

test('invalid addresses, ended plans and a lost session are explained', async ({ page, context }) => {
  await page.goto('/join#something');
  await expect(page.getByRole('heading', { name: 'There is no page here' })).toBeVisible();
  await page.goto(`/join#00000000-0000-4000-8000-000000000000.${'A'.repeat(43)}`);
  await expect(page.getByRole('heading', { name: 'This invitation does not work any more' })).toBeVisible();
  await page.goto('/plans/not-an-id');
  await expect(page.getByRole('heading', { name: 'You are not in this plan' })).toBeVisible();

  const { group } = await createGroup(page, ASHA);
  await page.goto(`/plans/${group.id}`);
  await expect(page.getByRole('heading', { name: 'Who is coming' })).toBeVisible();
  await context.clearCookies();
  await page.getByRole('button', { name: 'Refresh' }).click();
  await expect(page.getByRole('heading', { name: 'You are not in this plan' })).toBeVisible();
});

test('nothing is lost when the connection fails while creating a plan', async ({ page, context }) => {
  await page.goto('/');
  await page.getByLabel('Your name').fill('Asha');
  await pickStation(page, 'Starting station', 'Museum');
  let created = 0;
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/api/groups')) created++;
  });
  await context.setOffline(true);
  await page.getByRole('button', { name: 'Create plan and invite others' }).click();
  await expect(page.getByRole('alert')).toContainText('We could not reach the server');
  await expect(page.getByLabel('Your name')).toHaveValue('Asha');
  await context.setOffline(false);

  // The group is made, and only joining it fails. Trying again must not make a second one.
  created = 0;
  await page.route('**/members', (route) => route.abort(), { times: 1 });
  await page.getByRole('button', { name: 'Create plan and invite others' }).click();
  await expect(page.getByRole('alert')).toContainText('We could not reach the server');
  await page.getByRole('button', { name: 'Create plan and invite others' }).click();
  await expect(page.getByRole('heading', { name: 'Asha You' })).toBeVisible();
  expect(created).toBe(1);
});

test('a backend that is not running is explained', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 502, body: 'Bad gateway' }));
  await page.goto('/');
  await expect(page.getByRole('alert')).toContainText('The service is not available right now');
  await expect(page.getByRole('button', { name: 'Create plan and invite others' })).toBeDisabled();
  await page.unroute('**/api/**');
  await page.getByRole('button', { name: 'Try again' }).click();
  await expect(page.getByRole('button', { name: 'Create plan and invite others' })).toBeEnabled();
});

test('a plan that has ended is explained', async ({ page, browser }) => {
  test.skip(process.env.COMPOSE_PROJECT_NAME !== 'last-train-home-e2e', 'needs the database that scripts/e2e.sh starts');
  const { id, invitationUrl } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await expect(page.getByRole('heading', { name: 'Who is coming' })).toBeVisible();
  // Waiting 48 hours is not possible, so the end of the plan is moved into the past.
  const end = `UPDATE meeting_group SET created_at = now() - interval '3 days', expires_at = now() - interval '1 day' WHERE id = '${id}'`;
  execFileSync('docker', ['compose', 'exec', '-T', 'database', 'psql', '-q', '-U', 'lasttrainhome', '-c', end], { cwd: '..' });
  await page.getByRole('button', { name: 'Refresh' }).click();
  await expect(page.getByRole('heading', { name: 'This plan has ended' })).toBeVisible();
  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(invitationUrl);
  await expect(visitor.getByRole('heading', { name: 'This plan has ended' })).toBeVisible();
});

test('removing yourself elsewhere is noticed when the tab is opened again', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  const bilal = pages[0];
  if (!bilal) throw new Error('Bilal has not joined');
  await page.goto(`/plans/${id}`);
  await expect(page.getByText('2 of 8')).toBeVisible();
  const group = (await (await bilal.request.get(`/api/groups/${id}`)).json()) as { revision: number; you: { memberId: string } };
  await send(bilal.request, 'DELETE', `/groups/${id}/members/${group.you.memberId}`, undefined, group.revision);
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await expect(page.getByText('1 of 8')).toBeVisible();
});
