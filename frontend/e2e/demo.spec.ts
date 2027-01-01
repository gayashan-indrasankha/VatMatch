import { expect, test } from '@playwright/test';
import { changedPurchases, csrfHeader, openImports, openRecords, resetDemo, signInAs, upload, uploadOctoberSamples, visitor } from './helpers';

// Every test starts from the sample month, whatever an earlier test or visitor left behind.
test.beforeEach(async ({ browser, baseURL }) => {
  const { page, context } = await visitor(browser, baseURL, 'Preparer');
  await resetDemo(page);
  await context.close();
});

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
    // A name that tries to leave the folder never gives a file. The application answers 400 or 404. On the public address the
    // gateway of Azure first turns this address into /api/etc/passwd, which the application answers with 403, as every unknown one.
    const escaping = await page.request.get('/api/demo/samples/..%2F..%2Fetc%2Fpasswd');
    expect([400, 403, 404]).toContain(escaping.status());
    expect(escaping.headers()['content-disposition']).toBeUndefined();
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

test.describe('The main story, from the reset to the approval', () => {
  test('[R13] [R17] [R19] a preparer uploads the samples, an approver approves the matched records, and the history says so', async ({ browser, baseURL }) => {
    const preparer = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(preparer.page);
    await uploadOctoberSamples(preparer.page);

    // The preparer sees the records but has no way to approve them.
    await openRecords(preparer.page, '2026-10', 'Matched');
    await expect(preparer.page.getByRole('group', { name: 'Selection' })).toHaveCount(0);
    await expect(preparer.page.getByRole('button', { name: /^Approve/ })).toHaveCount(0);

    const approver = await visitor(browser, baseURL, 'Approver');
    const page = approver.page;
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await expect(page.getByText('4 records selected. VAT to claim: Rs 18,540.00.')).toBeVisible();
    await page.getByRole('button', { name: 'Approve 4 records' }).click();

    const dialog = page.getByRole('dialog', { name: 'Approve 4 records?' });
    await expect(dialog).toContainText('Rs 18,540.00');
    await dialog.getByRole('button', { name: 'Approve 4 records' }).click();
    const done = page.getByRole('dialog', { name: 'Records approved' });
    await expect(done).toContainText('Approved 4 records of October 2026. VAT to claim: Rs 18,540.00.');
    await expect(done).toContainText('Approved by demo-approver');
    await done.getByRole('button', { name: 'Close' }).click();

    // The month shows them as approved, and nothing is left waiting.
    await page.goto('/months/2026-10');
    await expect(page.getByRole('row', { name: /^Waiting for approval/ })).toContainText('0 records');
    await expect(page.getByRole('row', { name: /^Approved/ })).toContainText('4 records');
    await expect(page.getByRole('row', { name: /^Approved/ })).toContainText('Rs 18,540.00');

    await page.goto('/history');
    await expect(page.getByRole('row', { name: /demo-approver Approved\. demo-approver approved 4 records\./ })).toBeVisible();
    await approver.context.close();
    await preparer.context.close();
  });

  test('[R17] the server refuses an approval from a preparer and an upload from an approver', async ({ browser, baseURL }) => {
    const preparer = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(preparer.page);
    const approving = await preparer.page.request.post('/api/approvals', {
      headers: { ...(await csrfHeader(preparer.context)), 'Idempotency-Key': crypto.randomUUID() },
      data: { viewedRun: 1, recordIds: [1] },
    });
    expect(approving.status()).toBe(403);
    expect((await approving.json()).code).toBe('WRONG_ROLE');

    const approver = await visitor(browser, baseURL, 'Approver');
    await openImports(approver.page);
    await expect(approver.page.getByText('Only a preparer can upload files.')).toBeVisible();
    await expect(approver.page.getByRole('button', { name: /^Upload / })).toHaveCount(0);
    const file = changedPurchases('PV-1001', 'PV-1001');
    const uploading = await approver.page.request.post('/api/months/2026-10/purchases', {
      headers: await csrfHeader(approver.context),
      multipart: { file },
    });
    expect(uploading.status()).toBe(403);
    expect((await uploading.json()).code).toBe('WRONG_ROLE');
    await approver.context.close();
    await preparer.context.close();
  });

  test('[R14] the approval is refused as a whole when a record changed after the approver opened the list', async ({ browser, baseURL }) => {
    const preparer = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(preparer.page);
    await uploadOctoberSamples(preparer.page);

    const approver = await visitor(browser, baseURL, 'Approver');
    const page = approver.page;
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await expect(page.getByText('4 records selected. VAT to claim: Rs 18,540.00.')).toBeVisible();

    // While the approver looks at the list, the preparer corrects PV-1001: its VAT is Rs 100.00 lower.
    await upload(preparer.page, 'purchases', changedPurchases('2026-10-05,10000.00,1800.00', '2026-10-05,10000.00,1700.00'), '2026-10');

    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).click();

    const refusal = page.getByRole('region', { name: /^Nothing was approved\. 1 record could not be approved\./ });
    await expect(refusal).toBeVisible();
    await expect(refusal.getByRole('row', { name: /PV-1001/ })).toContainText(/changed after you opened the list|not Matched any more/);
    await expect(page.getByRole('dialog')).toHaveCount(0);

    // The three records that did not change were not approved either, and the selection is cleared.
    await expect(page.getByText('Nothing is selected.')).toBeVisible();
    await page.goto('/months/2026-10');
    await expect(page.getByRole('row', { name: /^Approved/ })).toContainText('0 records');

    // After reading the reason, the approver selects again. PV-1005 now owns invoice 26OCT_COL_00125, so four records are matched.
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await expect(page.getByText(/^4 records selected\./)).toBeVisible();
    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).click();
    await expect(page.getByRole('dialog', { name: 'Records approved' })).toContainText('Approved 4 records');
    await page.goto('/history');
    await expect(page.getByRole('row', { name: /demo-approver Approval refused\./ })).toBeVisible();
    await approver.context.close();
    await preparer.context.close();
  });
});
