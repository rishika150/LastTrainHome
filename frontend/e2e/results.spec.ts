import { expect, test } from '@playwright/test';
import type { Plan, Ride } from '../src/api/types';
import { ASHA, BILAL, changeQuietly, CHITRA, DEV, exactTime, expectNoSidewaysScroll, groupOf, member, secondsIn } from './helpers';

test('shows exactly what the backend calculated, and follows the chosen station', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, BILAL, CHITRA, DEV]);
  const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
  await page.goto(`/plans/${id}/results`);
  const plan = (await (await answer).json()) as Plan;
  const [first, second] = plan.recommendations;
  if (!first || !second) throw new Error('This group should have several stations');

  const choices = page.getByRole('list').filter({ has: page.getByRole('button', { name: new RegExp(first.station.name) }) }).getByRole('button');
  await expect(choices).toHaveCount(plan.recommendations.length);
  for (const [index, choice] of plan.recommendations.entries()) {
    const card = choices.nth(index);
    await expect(card).toContainText(choice.station.name);
    await expect(card).toContainText(`${exactTime(choice.start)} – ${exactTime(choice.end)}`);
    // Nothing is rounded: the length on the card is exactly the time between its start and end.
    const length = secondsIn(await card.locator('.choice-duration').innerText());
    expect(length).toBe(choice.durationSeconds);
    expect(length).toBe((Date.parse(choice.end) - Date.parse(choice.start)) / 1000);
    expect(secondsIn((await card.locator('.choice-facts').innerText()).split('Total')[0] ?? '')).toBe(choice.longestReservedSeconds);
  }
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`${first.station.name}, ${exactTime(first.start)} to ${exactTime(first.end)}`);
  await expect(page.getByText('Simulation mode · Sample timetable')).toBeVisible();
  await expect(page.getByText('Some changes have no published walking time.')).toBeVisible();

  await choices.nth(1).click();
  await expect(page.getByRole('heading', { level: 1 })).toContainText(second.station.name);
  await expect(page.getByText('Choice 2 of 3')).toBeVisible();
  await expect(page.locator('.node-meeting')).toContainText(second.station.name);
  await page.reload();
  await expect(page.getByRole('heading', { level: 1 })).toContainText(second.station.name);
});

test('gives each person their trains there and back', async ({ page, browser }) => {
  const { id } = await groupOf(page, browser, [ASHA, CHITRA, DEV]);
  const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
  await page.goto(`/plans/${id}/results`);
  const plan = (await (await answer).json()) as Plan;
  const chitra = plan.recommendations[0]?.itineraries.find((each) => each.name === 'Chitra');
  if (!chitra) throw new Error('Chitra should have a journey');

  await page.getByRole('link', { name: 'See Chitra’s journey' }).click();
  const steps = page.locator('.ride');
  const expectSteps = async (rides: Ride[]) => {
    await expect(steps).toHaveCount(rides.length);
    for (const [index, ride] of rides.entries()) {
      const step = steps.nth(index);
      await expect(step).toContainText(ride.line.name);
      await expect(step).toContainText(`towards ${ride.towards.name}`);
      await expect(step).toContainText(exactTime(ride.stops[0]?.departure ?? ''));
      await expect(step).toContainText(exactTime(ride.stops.at(-1)?.arrival ?? ''));
      await expect(step).toContainText(ride.stops.at(-1)?.station.name ?? '?');
    }
  };
  await expectSteps(chitra.outbound.rides);
  const longest = chitra.outbound.rides.findIndex((ride) => ride.stops.length > 2);
  await steps.nth(longest).getByText(/^\d+ stops,/).click();
  await expect(steps.nth(longest).getByText(chitra.outbound.rides[longest]?.stops[1]?.station.name ?? '?')).toBeVisible();

  await page.getByRole('button', { name: /Going home/ }).click();
  await expectSteps(chitra.homeward.rides);
  await expect(page.getByText(/before the deadline of 00:20 \(Wed 17 Mar\)/)).toBeVisible();
  await page.getByLabel('Person').selectOption('Dev');
  await expect(page.getByRole('heading', { name: 'Dev’s journey' })).toBeVisible();
});

test('says what happens when a connection home is missed', async ({ page, browser }) => {
  // Bilal has hours to spare on the way home, and Asha has none.
  const { id } = await groupOf(page, browser, [ASHA, member('Bilal', 'AIRPORT', { homeBy: '00:45', homeByNextDay: true }), DEV]);
  const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
  await page.goto(`/plans/${id}/results`);
  const plan = (await (await answer).json()) as Plan;
  const all = plan.recommendations.flatMap((place) => place.itineraries.flatMap((itinerary) => itinerary.missedConnections.map((missed) => ({ place, itinerary, missed }))));
  const saved = all.find(({ missed }) => missed.fallback);
  const lost = all.find(({ missed }) => !missed.fallback);
  if (!saved?.missed.fallback || !lost) throw new Error('This group should have both kinds of connection');

  for (const { place, itinerary } of [saved, lost]) {
    await page.goto(`/plans/${id}/results/${place.station.id}/${itinerary.memberId}`);
    await page.getByRole('button', { name: /Going home/ }).click();
    const missed = page.getByRole('region', { name: 'If a connection is missed' });
    if (itinerary === saved.itinerary) {
      await expect(missed).toContainText(`at ${exactTime(saved.missed.fallback.arrival)}`);
    } else {
      await expect(missed).toContainText(`No later train reaches ${itinerary.homeward.to.name} by`);
    }
    await expect(missed).toContainText('It does not say how likely a delay is.');
  }
});

test('explains why nothing works, and lets people review a checked suggestion', async ({ page, browser }) => {
  const { id } = await groupOf(
    page,
    browser,
    [member('Asha', 'UNIVERSITY', { homeBy: '20:00' }), member('Bilal', 'AIRPORT', { homeBy: '22:00' })],
    { minimumMinutes: 90 },
  );
  const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
  await page.goto(`/plans/${id}/results`);
  const plan = (await (await answer).json()) as Plan;
  expect(plan.outcome).toBe('TOO_SHORT');
  await expect(page.getByRole('heading', { name: 'You can meet, but not for 1 h 30 min' })).toBeVisible();
  await expect(page.getByText(/too short/)).toBeVisible();
  const mine = plan.noMeeting?.suggestions.find((suggestion) => suggestion.memberId === plan.noMeeting?.closest?.itineraries.find((each) => each.name === 'Asha')?.memberId);
  if (!mine) throw new Error('There should be a suggestion for Asha');

  await page.getByRole('button', { name: 'Review this change' }).first().click();
  await expect(page.getByText('It counts only when you save.')).toBeVisible();
  const field = page.getByLabel(mine.change === 'HOME_LATER' ? 'At home station by' : 'Available from');
  await expect(field).toHaveValue(mine.suggested.slice(11, 16));
  await page.getByRole('button', { name: 'Close', exact: true }).click();
  await expect(page.getByText('This result is out of date')).toHaveCount(0);

  await page.getByRole('button', { name: 'Review this change' }).first().click();
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByText('This result is out of date')).toBeVisible();
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByText('Best place to meet')).toBeVisible();
  await expect(page.getByRole('heading', { level: 1 })).toContainText(mine.station.name);
});

test('explains impossible journeys, and refuses a day without a timetable', async ({ page, browser }) => {
  const direct = { maxChanges: 0, homeBy: '18:20' };
  const { id } = await groupOf(page, browser, [member('Asha', 'UNIVERSITY', direct), member('Bilal', 'LIGHTHOUSE', direct)]);
  await page.goto(`/plans/${id}/results`);
  await expect(page.getByRole('heading', { name: 'No station works for everyone' })).toBeVisible();
  await expect(page.getByText('None of these was enough')).toBeVisible();

  await page.getByRole('link', { name: 'Go to the group' }).click();
  await page.getByRole('button', { name: 'Meeting settings' }).click();
  await page.getByLabel('Day', { exact: true }).fill('2028-06-01');
  await page.getByRole('button', { name: 'Save settings' }).click();
  await expect(page.getByLabel('Day', { exact: true })).toHaveAccessibleDescription(/covers Tuesday,? 1 December 2026 to Friday,? 31 December 2027/);
});

test('warns when the timetable covers only a part of the evening', async ({ page, browser }) => {
  const late = { homeBy: '00:40', homeByNextDay: true };
  const { id } = await groupOf(page, browser, [member('Asha', 'UNIVERSITY', late), member('Bilal', 'AIRPORT', late)], { travelDate: '2027-12-31' });
  await page.goto(`/plans/${id}/results`);
  await expect(page.getByText('Best place to meet')).toBeVisible();
  await expect(page.getByText('Part of the time is not covered')).toBeVisible();
  await page.getByRole('button', { name: 'Details about this timetable' }).click();
  await expect(page.getByText('Simulation. It does not describe a live service')).toBeVisible();
  await expect(page.getByText(/entrance and its platforms is not included/)).toBeVisible();
});

test('names the date wherever a meeting and its trains are after midnight', async ({ page, browser }) => {
  const night = { availableFrom: '23:50', homeBy: '00:30', homeByNextDay: true };
  const { id } = await groupOf(page, browser, [member('Asha', 'CARGO_ROAD', { ...night, homeStationId: 'OLD_PIER' }), member('Bilal', 'MUSEUM', night)], { minimumMinutes: 15 });
  const answer = page.waitForResponse((response) => response.url().endsWith('/recommendations'));
  await page.goto(`/plans/${id}/results`);
  const plan = (await (await answer).json()) as Plan;
  const [best] = plan.recommendations;
  if (!best) throw new Error('They should be able to meet');
  expect(best.start.slice(0, 10), 'the meeting starts after midnight').toBe('2027-03-17');
  const at = (moment: string) => `${moment.slice(11, moment.slice(16, 19) === ':00' ? 16 : 19)} (Wed 17 Mar)`;
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(`${best.station.name}, ${at(best.start)} to ${at(best.end)}`);
  await expect(page.locator('.verdict .lead')).toContainText(/together on Wednesday,? 17 March 2027/);
  await expect(page.locator('.choice-time').first()).toHaveText(`${at(best.start)} – ${at(best.end)}`);
  await expect(page.locator('.meeting-chart .visually-hidden').first()).toContainText('(Wed 17 Mar), must leave');
  await page.getByRole('link', { name: 'Asha', exact: true }).click();
  await page.getByRole('button', { name: /Going home/ }).click();
  await expect(page.getByRole('button', { name: /Going home/ })).toContainText('00:20 (Wed 17 Mar) – 00:26 (Wed 17 Mar)');
});

test('a change makes the result out of date until it is worked out again', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}/results`);
  await expect(page.getByText('Best place to meet')).toBeVisible();
  const before = await page.getByRole('heading', { level: 1 }).textContent();
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '20:00' });

  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  await expect(page.getByText('This result is out of date')).toBeVisible();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(before ?? '');
  await page.getByRole('button', { name: 'Recalculate' }).first().click();
  await expect(page.getByText('This result is out of date')).toHaveCount(0);
  await expect(page.getByRole('heading', { level: 1 })).not.toHaveText(before ?? '');
});

test('an answer that arrives after a change is marked as out of date', async ({ page, browser }) => {
  const { id, pages } = await groupOf(page, browser, [ASHA, BILAL]);
  await page.goto(`/plans/${id}/results`);
  await expect(page.getByText('Best place to meet')).toBeVisible();
  let release: () => void = () => undefined;
  const held = new Promise<void>((resolve) => (release = resolve));
  let calculated: () => void = () => undefined;
  const answered = new Promise<void>((resolve) => (calculated = resolve));
  await page.route(
    '**/recommendations',
    async (route) => {
      const response = await route.fetch();
      calculated();
      await held;
      await route.fulfill({ response });
    },
    { times: 1 },
  );
  await page.getByRole('button', { name: 'Recalculate' }).click();
  await expect(page.getByRole('button', { name: 'Recalculating…' })).toBeDisabled();
  await answered;
  if (pages[0]) await changeQuietly(pages[0], id, { availableFrom: '20:00' });
  await page.evaluate(() => document.dispatchEvent(new Event('visibilitychange')));
  release();
  await expect(page.getByText('This result is out of date')).toBeVisible();
});

test('the way back and forth works on a phone', async ({ page, browser }) => {
  await page.setViewportSize({ width: 360, height: 740 });
  const { id } = await groupOf(page, browser, [ASHA, BILAL, CHITRA, DEV]);
  await page.goto(`/plans/${id}`);
  await page.getByRole('link', { name: 'Find where to meet' }).click();
  await page.getByRole('button', { name: 'Going home' }).click();
  await page.getByLabel('Show all stops').check();
  await page.getByRole('button', { name: 'Larger' }).click();
  await expectNoSidewaysScroll(page);
  await page.getByRole('link', { name: 'See Bilal’s journey' }).click();
  await page.getByRole('link', { name: 'Where to meet' }).click();
  await page.getByRole('link', { name: 'The group' }).click();
  await expect(page.getByRole('heading', { name: 'Who is coming' })).toBeVisible();
  await page.goBack();
  await expect(page.getByText('Best place to meet')).toBeVisible();
});

for (const width of [1280, 390]) {
  test(`names on the map of a large group never cover each other or a station at ${width} pixels`, async ({ page, browser }) => {
  await page.setViewportSize({ width, height: 900 });
    const origins = ['LIGHTHOUSE', 'NORTH_RIDGE', 'BOTANIC_GARDEN', 'CARGO_ROAD', 'EASTGATE', 'FISH_MARKET'];
    const others = origins.map((origin, index) => member(index === 2 ? 'Someone with a remarkably long name' : `Person ${index + 3}`, origin, { homeBy: '23:30' }));
    const { id } = await groupOf(page, browser, [ASHA, BILAL, ...others]);
    await page.goto(`/plans/${id}/results`);

    const collisions = () =>
      page.locator('.schematic svg[role=img]').evaluate((svg) => {
        const labels = [...svg.querySelectorAll('text')].map((text) => {
          // Points along the middle of the words, on the screen, also for words at an angle.
          const box = text.getBBox();
          const matrix = text.getScreenCTM();
          const points = Array.from({ length: 21 }, (_, step) => new DOMPoint(box.x + (box.width * step) / 20, box.y + box.height / 2).matrixTransform(matrix ?? undefined));
          return { name: text.textContent, points, slanted: text.hasAttribute('transform'), box: text.getBoundingClientRect() };
        });
        const stations = [...svg.querySelectorAll('g:not(.node-stop) > .station-shape')].map((shape) => {
          const box = shape.getBoundingClientRect();
          // A dotted link between platforms has no width of its own.
          return new DOMRect(box.x - (box.width < 4 ? 3 : 0), box.y, Math.max(box.width, 6), box.height);
        });
        const inside = (point: DOMPoint, box: DOMRect) => point.x > box.left && point.x < box.right && point.y > box.top && point.y < box.bottom;
        return labels.flatMap((label) => [
          ...stations.filter((box) => label.points.some((point) => inside(point, box))).map(() => `${label.name} covers a station`),
          ...labels
            .filter((other) => other !== label && !other.slanted && label.points.some((point) => inside(point, other.box)))
            .map((other) => `${label.name} covers ${other.name}`),
        ]);
      });

    for (const named of [false, true]) {
      await page.getByLabel('Show all stops').setChecked(named);
      for (const direction of ['Going there', 'Going home']) {
        await page.getByRole('button', { name: direction }).click();
        expect(await collisions(), `${direction}, every stop named: ${named}`).toEqual([]);
      }
    }
    await page.locator('.schematic').screenshot({ path: `test-results/screens/map-of-eight-${width}.png` });
  });
}
