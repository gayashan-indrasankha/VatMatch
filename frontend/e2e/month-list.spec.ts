import { expect, test } from '@playwright/test';
import { nav, openImports, resetDemo, visitor } from './helpers';

test.describe('The month list and the sample file [R10, R19]', () => {
  test.beforeEach(async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(page);
    await context.close();
  });

  test('[R19] after a reset, the sample button alone adds the 12 records of October without a request to confirm removals', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await openImports(page);
    await page.getByRole('button', { name: 'Upload purchase records' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();

    // No month is typed. The button decides it.
    await dialog.getByRole('button', { name: 'Use purchases.csv' }).click();
    await expect(dialog.getByLabel(/^Month of these records/)).toHaveValue('2026-10');
    await expect(dialog.getByText('The file replaces the records of October 2026.')).toBeVisible();
    await dialog.getByRole('button', { name: 'Upload', exact: true }).click();

    const answer = dialog.getByRole('status').filter({ hasText: /^Saved / });
    await expect(answer).toBeVisible();
    await expect(answer).toContainText('purchases.csv for October 2026');
    await expect(answer.getByText('12 added')).toBeVisible();
    await expect(answer.getByText('0 removed')).toBeVisible();
    await expect(dialog.getByRole('heading', { name: /This file removes/ })).toHaveCount(0);
    await expect(dialog.getByLabel(/To confirm, type the number/)).toHaveCount(0);
    await expect(dialog.getByRole('alert')).toHaveCount(0);
    await context.close();
  });

  test('[R10] the month list of the header is chosen with the keyboard alone and opens that Month screen', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await openImports(page);
    await page.getByRole('button', { name: 'Upload purchase records' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Use purchases.csv' }).click();
    await dialog.getByRole('button', { name: 'Upload', exact: true }).click();
    await expect(dialog.getByRole('status').filter({ hasText: /^Saved / })).toBeVisible();
    await dialog.getByRole('button', { name: 'Close' }).click();
    await expect(dialog).toHaveCount(0);

    // After the upload the list shows October, the month of that upload, and September is below it.
    const months = page.getByLabel('Month', { exact: true });
    await expect(months).toHaveValue('2026-10');
    await expect(months.locator('option')).toHaveText(['October 2026', 'September 2026']);

    // Tab to the list, then the arrow key moves to the next month. No mouse click on an option.
    await months.focus();
    await page.keyboard.press('ArrowDown');
    await expect(page).toHaveURL(/\/months\/2026-09$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();

    // The choice stays when another screen is opened.
    await nav(page).getByRole('link', { name: 'Imports', exact: true }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();
    await expect(months).toHaveValue('2026-09');

    await months.focus();
    await page.keyboard.press('ArrowUp');
    await expect(page).toHaveURL(/\/months\/2026-10$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    await context.close();
  });
});
