import { type Browser, expect, type Page, test } from '@playwright/test';
import { pickStation } from './helpers';

/**
 * The walk-through in docs/demo.md, done entirely with the screens. Every result comes from the
 * backend. With SCREENSHOTS set to a folder, it also saves the pictures of the documentation.
 */

interface Person {
  name: string;
  from: string;
  home?: string;
  available: string;
  homeBy: string;
}

const ASHA: Person = { name: 'Asha', from: 'Canal Road', home: 'Cargo Road', available: '18:15', homeBy: '23:15' };
const BILAL: Person = { name: 'Bilal', from: 'Eastgate', available: '18:00', homeBy: '23:15' };
const CHITRA: Person = { name: 'Chitra', from: 'University', available: '18:30', homeBy: '00:30' };

const PHONE = { width: 390, height: 844 };

/** Tomorrow or the next Monday. Every working day has the same trains, and the plan still exists on that evening. */
function nextWorkingDay(): string {
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Kolkata' }).format(new Date());
  const day = new Date(`${today}T00:00:00Z`);
  do day.setUTCDate(day.getUTCDate() + 1);
  while (day.getUTCDay() === 0 || day.getUTCDay() === 6);
  return day.toISOString().slice(0, 10);
}

async function fillIn(page: Page, person: Person) {
  await page.getByLabel('Your name').fill(person.name);
  await pickStation(page, 'Starting station', person.from);
  if (person.home) {
    await page.getByLabel('My home station is different').check();
    await pickStation(page, 'Home station', person.home);
  }
  await page.getByLabel('Available from').fill(person.available);
  await page.getByLabel('At home station by').fill(person.homeBy);
}

async function join(browser: Browser, link: string, person: Person): Promise<Page> {
  const page = await (await browser.newContext()).newPage();
  await page.goto(link);
  await fillIn(page, person);
  await page.getByRole('button', { name: 'Join plan' }).click();
  await expect(page.getByRole('heading', { name: `${person.name} You` })).toBeVisible();
  return page;
}

/** Pictures have twice the usual resolution, and nothing in them is in motion or in focus. */
async function picture(page: Page, name: string, size: { width: number; height: number }) {
  const folder = process.env.SCREENSHOTS;
  if (!folder) return;
  const before = page.viewportSize();
  await page.mouse.move(0, 0);
  await page.setViewportSize(size);
  await page.evaluate(() => {
    (document.activeElement as HTMLElement | null)?.blur();
    window.scrollTo(0, 0);
  });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: `${folder}/${name}.png`, animations: 'disabled' });
  if (before) await page.setViewportSize(before);
}

test.use({ deviceScaleFactor: 2 });

test('three friends plan an evening, and one of them is late', async ({ page, browser }) => {
  test.slow();

  // Asha starts the plan.
  await page.goto('/');
  await page.getByLabel('Day', { exact: true }).fill(nextWorkingDay());
  await fillIn(page, ASHA);
  await picture(page, '01-home', { width: 1280, height: 1130 });
  await picture(page, '06-mobile-home', PHONE);
  await page.getByRole('button', { name: 'Create plan and invite others' }).click();
  await expect(page.getByText('One more person has to join')).toBeVisible();

  // The others join in browsers of their own.
  const link = await page.getByLabel('Invitation link').inputValue();
  const bilal = await join(browser, link, BILAL);
  await join(browser, link, CHITRA);
  // The link is shown only in the tab where it was made. Without it, no picture can contain a secret.
  await page.evaluate(() => sessionStorage.clear());
  await page.reload();
  await expect(page.getByText('3 of 8')).toBeVisible();
  await picture(page, '02-group-planning', { width: 1280, height: 900 });
  await picture(page, '09-mobile-group-planning', PHONE);

  // Two stations allow the same time, and the fairer one wins.
  await page.getByRole('link', { name: 'Find where to meet' }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Lotus Court, 18:44 to 22:44:30');
  await expect(page.getByText('the same meeting duration as Museum, with 2 min less maximum reserved travel time')).toBeVisible();
  await picture(page, '03-recommendations', { width: 1280, height: 1200 });
  await picture(page, '07-mobile-results', PHONE);
  if (process.env.SCREENSHOTS) {
    await page.locator('.schematic').screenshot({ path: `${process.env.SCREENSHOTS}/11-transit-schematic.png` });
  }

  // One missed connection can be saved, and the other cannot.
  await page.getByRole('link', { name: 'See Bilal’s journey' }).click();
  await page.getByRole('button', { name: /Going home/ }).click();
  const missed = page.getByRole('region', { name: 'If a connection is missed' });
  await expect(missed).toContainText('reach Eastgate at 23:14:30');
  await picture(page, '04-itinerary', { width: 1280, height: 1180 });
  await picture(page, '08-mobile-itinerary', PHONE);
  await page.getByLabel('Person').selectOption('Asha');
  await expect(missed).toContainText('No later train reaches Cargo Road by 23:15');

  // Bilal is late, so another station becomes better.
  await bilal.getByRole('button', { name: 'Running late' }).click();
  await bilal.getByText('30 min', { exact: true }).click();
  await expect(bilal.getByText('You would be available from 18:30 instead of 18:00.')).toBeVisible();
  await bilal.getByRole('button', { name: 'Save new time' }).click();
  await expect(bilal.getByRole('dialog')).toHaveCount(0);
  await page.getByRole('link', { name: 'Where to meet' }).click();
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await expect(page.getByText('This result is out of date')).toBeVisible();
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByRole('heading', { level: 1 })).toContainText('Museum');
  await expect(page.getByText(/^3 h 47 min 30 s together on/)).toBeVisible();

  // Four hours are no longer possible, but a change that has been checked makes them so.
  await page.getByRole('link', { name: 'The group' }).click();
  await page.getByRole('button', { name: 'Meeting settings' }).click();
  await page.getByLabel('Minimum meeting duration (minutes)').fill('240');
  await page.getByRole('button', { name: 'Save settings' }).click();
  await page.getByRole('link', { name: 'Find where to meet' }).click();
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByRole('heading', { name: 'You can meet, but not for 4 h' })).toBeVisible();
  await expect(page.getByText('The most you can have is 3 h 47 min 30 s')).toBeVisible();
  await expect(page.getByText('12 min 30 s too short')).toBeVisible();
  await expect(page.getByText(/Asha reaches the home station by 23:25 instead of 23:15/)).toBeVisible();
  await picture(page, '05-infeasible-plan', { width: 1280, height: 1100 });
  await picture(page, '10-mobile-infeasible-plan', PHONE);
  await page.getByRole('button', { name: 'Review this change' }).click();
  await page.getByRole('button', { name: 'Save changes' }).click();
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByRole('heading', { level: 1 })).toContainText('Central Library');
  await expect(page.getByText(/^4 h 4 min.* together on/)).toBeVisible();

  // Someone without the invitation sees nothing of the plan.
  const stranger = await (await browser.newContext()).newPage();
  await stranger.goto(page.url());
  await expect(stranger.getByRole('heading', { name: 'You are not in this plan' })).toBeVisible();
});
