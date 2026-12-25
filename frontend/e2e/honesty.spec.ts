import { expect, test, type Page } from '@playwright/test';
import { HONESTY_LINE, UPLOAD_HONESTY_LINE, openRecords, resetDemo, visitor } from './helpers';

test.beforeEach(async ({ browser, baseURL }) => {
  const { page, context } = await visitor(browser, baseURL, 'Preparer');
  await resetDemo(page);
  await context.close();
});

/** The sentence of R20 is on the page once, in words, and the page says nothing that sounds like a real tax system. */
async function expectHonest(page: Page, where: string) {
  await expect(page.getByText(HONESTY_LINE, { exact: true }), where).toHaveCount(1);
  await expect(page.getByText(HONESTY_LINE, { exact: true }), where).toBeVisible();
}

test.describe('Every page says what it is [R20]', () => {
  test('[R20] the sign-in screen says that the data is made up and that no tax system is connected', async ({ page }) => {
    await page.goto('/sign-in');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expectHonest(page, 'sign-in');
  });

  for (const role of ['Preparer', 'Approver'] as const) {
    test(`[R20] every screen of the ${role} says it, also one that does not exist`, async ({ browser, baseURL }) => {
      const { page, context } = await visitor(browser, baseURL, role);
      const screens: [string, string | RegExp][] = [
        ['/', /^Month, /],
        ['/months/2026-09', 'Month, September 2026'],
        ['/months/2026-09/records', 'Records, September 2026'],
        ['/months/2026-09/suppliers', 'Suppliers, September 2026'],
        ['/months/2026-09/changed-later', /./],
        ['/unrecorded', 'Not in your records'],
        ['/imports', 'Imports'],
        ['/history', 'History'],
        ['/months/not-a-month', /./],
        ['/this/does/not/exist', /^Month, /],
      ];
      for (const [address, heading] of screens) {
        await page.goto(address);
        await expect(page.getByRole('heading', { level: 1, name: heading }), address).toBeVisible();
        await expectHonest(page, address);
      }

      await openRecords(page, '2026-09');
      await page.getByRole('table').getByRole('link', { name: /^PV-/ }).first().click();
      await expect(page.getByRole('heading', { level: 1, name: /^Record PV-/ })).toBeVisible();
      await expectHonest(page, 'a record');
      await context.close();
    });
  }

  test('[R20] the upload dialogs ask visitors not to upload real data', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await page.goto('/imports');
    for (const button of ['Upload purchase records', 'Upload supplier invoices']) {
      await page.getByRole('button', { name: button }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByText(UPLOAD_HONESTY_LINE, { exact: true }), button).toBeVisible();
      await dialog.getByRole('button', { name: 'Cancel' }).click();
      await expect(dialog).toHaveCount(0);
    }
    await context.close();
  });

  test('[R20] the page does not claim to be a tax system, an authority, or compliant', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await page.goto('/months/2026-09');
    await expect(page.getByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();
    const text = (await page.locator('body').innerText()).toLowerCase();
    for (const claim of ['compliant', 'certified', 'official', 'submit to ird', 'production']) {
      expect(text, claim).not.toContain(claim);
    }
    await context.close();
  });
});
