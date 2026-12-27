import AxeBuilder from '@axe-core/playwright';
import { expect, type Page, test } from '@playwright/test';
import { ASHA, BILAL, CHITRA, DEV, expectNoSidewaysScroll, groupOf } from './helpers';

/** From the narrowest phone in use to a large monitor. */
const SCREENS = [
  { width: 320, height: 640 },
  { width: 360, height: 740 },
  { width: 375, height: 812 },
  { width: 390, height: 844 },
  { width: 430, height: 932 },
  { width: 768, height: 1024 },
  { width: 1024, height: 768 },
  { width: 1280, height: 800 },
  { width: 1440, height: 900 },
  { width: 1920, height: 1080 },
];

async function check(page: Page, browser: string, name: string, width: number) {
  await expectNoSidewaysScroll(page);
  const small = await page.locator('main button:visible, main .button:visible, main select:visible, main summary:visible').evaluateAll((elements) =>
    elements.filter((element) => element.getBoundingClientRect().height < 43.5).map((element) => element.textContent),
  );
  expect(small, 'controls that are too small to touch').toEqual([]);
  const { violations } = await new AxeBuilder({ page }).analyze();
  expect(violations.map(({ id, nodes }) => `${id}: ${nodes.map((node) => node.target.join(' ')).join(', ')}`)).toEqual([]);
  await page.screenshot({ path: `test-results/screens/${browser}-${name}-${width}.png`, fullPage: true });
}

for (const viewport of SCREENS) {
  test(`all screens fit and are accessible at ${viewport.width} pixels`, async ({ page, browser, browserName }) => {
    test.slow();
    await page.setViewportSize(viewport);
    await page.goto('/');
    await expect(page.getByRole('button', { name: 'Create plan and invite others' })).toBeEnabled();
    await check(page, browserName, '1-start', viewport.width);

    const { id } = await groupOf(page, browser, [ASHA, BILAL, CHITRA, DEV]);
    await page.goto(`/plans/${id}`);
    await expect(page.getByRole('heading', { name: 'Who is coming' })).toBeVisible();
    await check(page, browserName, '2-group', viewport.width);

    await page.getByRole('link', { name: 'Find where to meet' }).click();
    await expect(page.getByText('Best place to meet')).toBeVisible();
    await check(page, browserName, '3-results', viewport.width);

    await page.getByRole('link', { name: 'See Chitra’s journey' }).click();
    await expect(page.getByRole('heading', { name: 'Chitra’s journey' })).toBeVisible();
    await check(page, browserName, '4-there', viewport.width);
    await page.getByRole('button', { name: /Going home/ }).click();
    await check(page, browserName, '4-home', viewport.width);
  });
}
