import { type CDPSession, type Page, test } from '@playwright/test';
import { ASHA, BILAL, groupOf, member } from '../e2e/helpers';

/**
 * Measures how long the page takes to answer, for a group of eight on a phone-sized screen with the
 * processor slowed down four times. It reports figures and sets no limits, because they depend on
 * the machine.
 */

const SLOWDOWN = 4;
const REPEATS = 7;

const others = ['LIGHTHOUSE', 'NORTH_RIDGE', 'BOTANIC_GARDEN', 'CARGO_ROAD', 'EASTGATE', 'FISH_MARKET'].map((origin, index) =>
  member(`Person ${index + 3}`, origin, { homeBy: '23:30' }),
);

const median = (values: number[]) => [...values].sort((a, b) => a - b)[Math.floor(values.length / 2)] ?? 0;

/** The browser's own measure: from the input until the next frame is shown, in steps of 8 ms. */
async function answerTime(page: Page, action: () => Promise<void>): Promise<number> {
  await page.evaluate(() => {
    const store = window as unknown as { slowest: number; observer?: PerformanceObserver };
    store.slowest = 0;
    store.observer?.disconnect();
    store.observer = new PerformanceObserver((list) => {
      for (const entry of list.getEntries()) store.slowest = Math.max(store.slowest, entry.duration);
    });
    store.observer.observe({ type: 'event', durationThreshold: 16 } as PerformanceObserverInit);
  });
  await action();
  await page.waitForTimeout(250);
  return page.evaluate(() => (window as unknown as { slowest: number }).slowest);
}

async function report(page: Page, name: string, actions: (() => Promise<void>)[]) {
  const times: number[] = [];
  for (let repeat = 0; repeat < REPEATS; repeat++) {
    for (const action of actions) times.push(await answerTime(page, action));
  }
  console.log(`${name.padEnd(34)} median ${median(times)} ms, slowest ${Math.max(...times)} ms (0 means below 16 ms)`);
}

test('interactions with a large group', async ({ page, browser }) => {
  test.setTimeout(120_000);
  await page.setViewportSize({ width: 390, height: 844 });
  const { id } = await groupOf(page, browser, [ASHA, BILAL, ...others]);
  const requests: string[] = [];
  page.on('request', (request) => {
    if (request.url().includes('/api/')) requests.push(`${request.method()} ${new URL(request.url()).pathname.replace(id, '{id}')}`);
  });
  const session: CDPSession = await page.context().newCDPSession(page);
  await session.send('Emulation.setCPUThrottlingRate', { rate: SLOWDOWN });

  await page.goto(`/plans/${id}/results`);
  await page.getByText('Best place to meet').waitFor();
  const paint = await page.evaluate(
    () =>
      new Promise<number>((resolve) =>
        new PerformanceObserver((list) => resolve(list.getEntries().at(-1)?.startTime ?? 0)).observe({ type: 'largest-contentful-paint', buffered: true }),
      ),
  );
  console.log(`largest paint after ${Math.round(paint)} ms; elements on the page: ${await page.locator('*').count()}`);
  console.log(`requests for the page: ${requests.join(', ')}`);

  const choices = page.locator('.choice-list button');
  await report(page, 'choose another station', [() => choices.nth(1).click(), () => choices.nth(0).click()]);
  await report(page, 'change the direction of the map', [
    () => page.getByRole('button', { name: 'Going home' }).click(),
    () => page.getByRole('button', { name: 'Going there' }).click(),
  ]);
  await report(page, 'name every stop, and hide them', [() => page.getByLabel('Name every stop').click(), () => page.getByLabel('Name every stop').click()]);

  requests.length = 0;
  await page.getByRole('link', { name: 'The group' }).click();
  await page.getByRole('link', { name: 'See where to meet' }).click();
  await page.getByText('Best place to meet').waitFor();
  console.log(`requests for going back and forth: ${requests.join(', ') || 'none'}`);

  await page.goto(`/plans/${id}`);
  await page.getByRole('button', { name: 'Edit' }).click();
  await report(page, 'type a letter of a name', [() => page.keyboard.press('a'), () => page.keyboard.press('Backspace')]);
  await page.getByRole('combobox').click();
  await report(page, 'type a letter of a station', [() => page.keyboard.press('r'), () => page.keyboard.press('Backspace')]);
});
