import { expect, test } from '@playwright/test';
import { openImports, resetDemo, signInAs, uploadOctoberSamples, visitor } from './helpers';

test.describe('The public demo', () => {
  test('[R19] a visitor signs in with one click for each role and sees the sample month', async ({ page }) => {
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Sign in as Preparer / })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Sign in as Approver / })).toBeVisible();

    await page.getByRole('button', { name: /^Sign in as Preparer / }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();
    await expect(page.getByText(/^Preparer: .*\(demo\)/)).toBeVisible();

    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await page.getByRole('button', { name: /^Sign in as Approver / }).click();
    await expect(page.getByText(/^Approver: .*\(demo\)/)).toBeVisible();
  });

  test('[R19] a screen address without a session leads to sign-in and back again', async ({ page }) => {
    await page.goto('/history');
    await expect(page).toHaveURL(/\/sign-in\?next=%2Fhistory$/);
    await page.getByRole('button', { name: /^Sign in as Approver / }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'History' })).toBeVisible();
  });

  test('[R19] the sample files can be downloaded and are the ones the upload dialog offers', async ({ page }) => {
    await signInAs(page, 'Preparer');
    await openImports(page);
    await page.getByRole('button', { name: 'Upload purchase records' }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByRole('heading', { name: 'Sample files of the demo' })).toBeVisible();
    await expect(dialog.getByRole('button', { name: 'Use purchases.csv' })).toBeVisible();
    await dialog.getByRole('button', { name: 'Cancel' }).click();

    const samples = await page.request.get('/api/demo/samples');
    expect(samples.ok()).toBe(true);
    const list = (await samples.json()) as { name: string }[];
    expect(list.map((s) => s.name)).toEqual(expect.arrayContaining(['purchases.csv', 'supplier-documents.zip']));
    for (const sample of list) {
      const file = await page.request.get(`/api/demo/samples/${encodeURIComponent(sample.name)}`);
      expect(file.ok(), sample.name).toBe(true);
      expect((await file.body()).length, sample.name).toBeGreaterThan(100);
    }
    expect((await page.request.get('/api/demo/samples/nothing.csv')).status()).toBe(404);
    // A name that tries to leave the folder never gives a file. The server may answer 400 or 404.
    expect([400, 404]).toContain((await page.request.get('/api/demo/samples/..%2F..%2Fetc%2Fpasswd')).status());
  });

  test('[R19] the reset asks once, says that everybody loses their uploads, and brings back the sample month', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(page);
    await uploadOctoberSamples(page);
    await openImports(page);
    await expect(page.getByText('purchases.csv', { exact: true })).toBeVisible();

    await page.getByRole('button', { name: 'Reset the demo', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'Reset the demo?' });
    await expect(dialog).toContainText('everybody who uses this demo, not only yours');
    // Cancelling changes nothing.
    await dialog.getByRole('button', { name: 'Cancel' }).click();
    await expect(dialog).toHaveCount(0);
    await openImports(page);
    await expect(page.getByText('purchases.csv', { exact: true })).toBeVisible();

    await resetDemo(page);
    await openImports(page);
    await expect(page.getByText('purchases.csv', { exact: true })).toHaveCount(0);
    await expect(page.getByText('purchases-2026-09.csv')).toBeVisible();
    await expect(page.getByText('supplier-documents-2026-09-1.zip')).toBeVisible();
    await context.close();
  });
});
