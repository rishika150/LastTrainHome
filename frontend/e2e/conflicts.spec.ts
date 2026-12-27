import AxeBuilder from '@axe-core/playwright';
import { expect, type Page, test } from '@playwright/test';
import type { Plan } from '../src/api/types';
import { ASHA, BILAL, changeQuietly, expectNoSidewaysScroll, groupOf, member, readGroup, returnToTab } from './helpers';

const dialog = (page: Page) => page.getByRole('dialog');

/** Edits a field in the other tab of the same person, through the screens. */
async function editIn(tab: Page, id: string, label: string, value: string) {
  await tab.goto(`/plans/${id}`);
  await tab.getByRole('button', { name: 'Edit' }).click();
  await tab.getByLabel(label).fill(value);
  await tab.getByRole('button', { name: 'Save changes' }).click();
  await expect(dialog(tab)).toHaveCount(0);
}

const ownDetails = async (page: Page, id: string) => {
  const group = await readGroup(page, id);
  return group.members.find((each) => each.id === group.you.memberId);
};

for (const refreshed of [true, false]) {
  const when = refreshed ? 'and the first tab has noticed' : 'and the first tab has not noticed';
  test(`an edit in one tab does not silently undo one from another, ${when}`, async ({ page, browser }) => {
    const { id } = await groupOf(page, browser, [ASHA, BILAL]);
    await page.goto(`/plans/${id}`);
    await page.getByRole('button', { name: 'Edit' }).click();
    await page.getByLabel('At home station by').fill('22:15');
    const other = await page.context().newPage();
    await editIn(other, id, 'Available from', '18:45');

    if (refreshed) await returnToTab(page);
    else await page.getByRole('button', { name: 'Save changes' }).click();
    await expect(dialog(page).getByText('Your details were changed while you were editing')).toBeVisible();
    await expect(dialog(page).getByText('Available from: 18:45 is saved, and you have 18:00')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Save changes' })).toBeDisabled();
    await expect(page.getByLabel('At home station by')).toHaveValue('22:15');
    expect(await ownDetails(page, id)).toMatchObject({ availableFrom: '18:45', homeBy: '23:15' });

    await page.getByRole('button', { name: 'Keep what I entered' }).click();
    await page.getByLabel('Available from').fill('18:45');
    await page.getByRole('button', { name: 'Save changes' }).click();
    await expect(dialog(page)).toHaveCount(0);
    expect(await ownDetails(page, id)).toMatchObject({ availableFrom: '18:45', homeBy: '22:15' });
  });
}

test('a conflict found when saving is brought into view on a phone', async ({ page, browser }) => {
  await page.setViewportSize({ width: 360, height: 500 });
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  await changeQuietly(page, id, { availableFrom: '18:45' });
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByText('Your details were changed while you were editing')).toBeInViewport();
});

test('the saved details can replace what was entered', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  await changeQuietly(page, id, { availableFrom: '18:45' });
  await returnToTab(page);
  await page.getByRole('button', { name: 'Use the saved details' }).click();
  await expect(page.getByLabel('Available from')).toHaveValue('18:45');
  await expect(page.getByLabel('At home station by')).toHaveValue('23:15');
  await expect(page.getByRole('button', { name: 'Save changes' })).toBeEnabled();
});

test('a change by someone else does not disturb an edit, also after returning to the tab', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '19:05' });
  await returnToTab(page);
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(dialog(page)).toHaveCount(0);
  const group = await readGroup(page, id);
  expect(group.members.map(({ availableFrom, homeBy }) => [availableFrom, homeBy])).toEqual([['18:00', '22:15'], ['19:05', '23:30']]);
});

test('meeting settings from two tabs of the host do not overwrite each other', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Meeting settings' }).click();
  await page.getByLabel('Minimum meeting duration (minutes)').fill('45');
  const other = await page.context().newPage();
  await other.goto(`/plans/${id}`);
  await other.getByRole('button', { name: 'Meeting settings' }).click();
  await other.getByLabel('Day', { exact: true }).fill('2027-03-17');
  await other.getByRole('button', { name: 'Save settings' }).click();
  await expect(dialog(other)).toHaveCount(0);

  await returnToTab(page);
  await expect(dialog(page).getByText('The settings were changed while you were editing')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Save settings' })).toBeDisabled();
  await page.getByRole('button', { name: 'Keep what I entered' }).click();
  await page.getByLabel('Day', { exact: true }).fill('2027-03-17');
  // Someone else's times have nothing to do with the settings.
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '19:05' });
  await page.getByRole('button', { name: 'Save settings' }).click();
  await expect(dialog(page)).toHaveCount(0);
  expect(await readGroup(page, id)).toMatchObject({ travelDate: '2027-03-17', minimumMinutes: 45 });
});

test('running late starts from the times that are saved now', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Running late' }).click();
  await changeQuietly(page, id, { availableFrom: '18:45', homeBy: '22:50' });
  await returnToTab(page);
  await expect(page.getByRole('button', { name: 'Save new time' })).toBeDisabled();
  await page.getByRole('button', { name: 'Continue with the saved times' }).click();
  await expect(page.getByText('You would be available from 18:55 instead of 18:45.')).toBeVisible();
  await page.getByRole('button', { name: 'Save new time' }).click();
  await expect(dialog(page)).toHaveCount(0);
  expect(await ownDetails(page, id)).toMatchObject({ availableFrom: '18:55', homeBy: '22:50' });
});

test('what was entered stays when the person has left the plan in another tab', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('At home station by').fill('22:15');
  const other = await page.context().newPage();
  await other.goto(`/plans/${id}`);
  await other.getByRole('button', { name: 'Leave' }).click();
  await other.getByRole('button', { name: 'Leave plan' }).click();
  await expect(dialog(other)).toHaveCount(0);
  await returnToTab(page);
  await expect(dialog(page).getByText('You are no longer in this plan')).toBeVisible();
  await expect(page.getByLabel('At home station by')).toHaveValue('22:15');
  await expect(page.getByRole('button', { name: 'Save changes' })).toBeDisabled();
});

/** Asha has to leave early, so there is a meeting that is too short and a suggestion for her. */
const tooShort = (page: Page, browser: Parameters<typeof groupOf>[1]) =>
  groupOf(page, browser, [member('Asha', 'UNIVERSITY', { homeBy: '20:00' }), member('Bilal', 'AIRPORT', { homeBy: '22:00' })], { minimumMinutes: 90 });

test('a suggestion from an outdated result cannot be used', async ({ page, browser }) => {
  const { id, pages } = await tooShort(page, browser);
  await page.goto(`/plans/${id}/results`);
  await expect(page.getByRole('button', { name: 'Review this change' }).first()).toBeEnabled();
  await expect(page.getByRole('button', { name: 'Accept a shorter meeting' })).toBeEnabled();
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '18:10' });
  await returnToTab(page);
  await expect(page.getByText('This result is out of date')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Review this change' }).first()).toBeDisabled();
  await expect(page.getByRole('button', { name: 'Accept a shorter meeting' })).toBeDisabled();

  let release: () => void = () => undefined;
  const held = new Promise<void>((resolve) => (release = resolve));
  await page.route('**/recommendations', async (route) => { await held; await route.continue(); }, { times: 1 });
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByRole('button', { name: 'Recalculating…' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Accept a shorter meeting' })).toBeDisabled();
  release();
  await expect(page.getByRole('button', { name: 'Accept a shorter meeting' })).toBeEnabled();
});

for (const noticed of [true, false]) {
  for (const [kind, open, save] of [['suggestion', 'Review this change', 'Save changes'], ['shorter meeting', 'Accept a shorter meeting', 'Save settings']] as const) {
    test(`a ${kind} that becomes outdated during its review cannot be saved, ${noticed ? 'noticed before' : 'noticed when saving'}`, async ({ page, browser }) => {
      const { id, pages } = await tooShort(page, browser);
      await page.goto(`/plans/${id}/results`);
      await page.getByRole('button', { name: open }).first().click();
      if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '18:10' });
      const before = await readGroup(page, id);
      if (noticed) await returnToTab(page);
      else await page.getByRole('button', { name: save }).click();
      await expect(dialog(page).getByText('This is out of date')).toBeVisible();
      await expect(page.getByRole('button', { name: save })).toBeDisabled();
      expect((await readGroup(page, id)).revision).toBe(before.revision);
      const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
      await dialog(page).getByRole('button', { name: 'Recalculate' }).click();
      expect(((await (await answer).json()) as Plan).revision).toBe(before.revision);
      await expect(dialog(page)).toHaveCount(0);
      await expect(page.getByText('This result is out of date')).toHaveCount(0);
      await expect(page.getByRole('button', { name: 'Accept a shorter meeting' })).toBeEnabled();
    });
  }
}

for (const width of [320, 1280]) {
  test(`the decision about a conflict fits and is accessible at ${width} pixels`, async ({ page, browser, browserName }) => {
    await page.setViewportSize({ width, height: 800 });
    const { id } = await groupOf(page, browser, [ASHA, BILAL]);
    await page.goto(`/plans/${id}`);
    await page.getByRole('button', { name: 'Edit' }).click();
    await page.getByLabel('At home station by').fill('22:15');
    await changeQuietly(page, id, { availableFrom: '18:45', name: 'Asha K.' });
    await returnToTab(page);
    await expect(page.getByRole('button', { name: 'Keep what I entered' })).toBeVisible();
    await expectNoSidewaysScroll(page);
    const { violations } = await new AxeBuilder({ page }).analyze();
    expect(violations.map((violation) => violation.id)).toEqual([]);
    await page.screenshot({ path: `test-results/screens/${browserName}-conflict-${width}.png` });
  });
}
