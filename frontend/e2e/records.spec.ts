import { expect, test, type Page } from '@playwright/test';
import { countIn, openRecords, resetDemo, uploadOctoberSamples, visitor } from './helpers';

test.beforeEach(async ({ browser, baseURL }) => {
  const { page, context } = await visitor(browser, baseURL, 'Preparer');
  await resetDemo(page);
  await uploadOctoberSamples(page);
  await context.close();
});

const rowOf = (page: Page, record: string) => page.getByRole('row').filter({ has: page.getByRole('rowheader', { name: record, exact: true }) });

test.describe('The table of records [R11]', () => {
  test('[R11] a result can be chosen, and every row then has that result in words', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-10');
    await expect(page.getByText(/^12 records\./)).toBeVisible();

    const chips = page.getByRole('group', { name: 'Show results' });
    const unclear = chips.getByRole('button', { name: /^Unclear/ });
    expect(countIn(await unclear.getAttribute('aria-label'))).toBe(4);
    await unclear.click();
    await expect(unclear).toHaveAttribute('aria-pressed', 'true');
    await expect(page.getByText(/^4 records\./)).toBeVisible();
    const rows = page.getByRole('table', { name: 'Records of October 2026' }).getByRole('row');
    await expect(rows).toHaveCount(5); // the header and four records
    for (const record of ['PV-1008', 'PV-1009', 'PV-1010', 'PV-1011']) {
      await expect(rowOf(page, record)).toContainText('Unclear');
    }
    await context.close();
  });

  test('[R11] it is searched by record reference and by invoice number, also for a part of it in other capitals', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-10');
    const search = page.getByRole('search');

    await search.getByLabel('Search').fill('PV-1012');
    await search.getByRole('button', { name: 'Search' }).click();
    await expect(page.getByText(/^1 record\./)).toBeVisible();
    await expect(rowOf(page, 'PV-1012')).toContainText('Not reported by supplier');

    await search.getByLabel('Search').fill('26OCT_COL_00125');
    await search.getByRole('button', { name: 'Search' }).click();
    await expect(page.getByText(/^2 records\./)).toBeVisible();
    await expect(rowOf(page, 'PV-1001')).toContainText('Matched');
    await expect(rowOf(page, 'PV-1005')).toContainText('Possible duplicate');

    // Part of the number as typed in the books is enough, and capitals do not matter (api.yaml, search).
    await search.getByLabel('Search').fill('COL-126');
    await search.getByRole('button', { name: 'Search' }).click();
    await expect(rowOf(page, 'PV-1002')).toContainText('Matched');

    await search.getByLabel('Search').fill('nothing-like-this');
    await search.getByRole('button', { name: 'Search' }).click();
    await expect(page.getByText(/no records|No record/i).first()).toBeVisible();
    await context.close();
  });

  test('[R11] the supplier and the sort order can be chosen', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-10');
    await page.getByLabel('Supplier').selectOption({ label: 'Sample Office Services (Pvt) Ltd (2)' });
    await expect(page.getByText(/^2 records\./)).toBeVisible();
    await expect(rowOf(page, 'PV-1009')).toBeVisible();
    await expect(rowOf(page, 'PV-1011')).toBeVisible();

    await page.getByLabel('Sort').selectOption({ label: 'Record, Z to A' });
    const refs = page.getByRole('table', { name: 'Records of October 2026' }).getByRole('rowheader');
    await expect(refs.first()).toHaveText('PV-1011');
    await page.getByLabel('Sort').selectOption({ label: 'Record, A to Z' });
    await expect(refs.first()).toHaveText('PV-1009');
    await context.close();
  });

  test('[R11] the kind of difference can be chosen, and the overview and the list agree on how many there are', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await page.goto('/months/2026-09');
    const line = await page.getByText(/Kind of difference/).innerText();
    const [, net, vat, both] = /net (\d+), VAT (\d+), both (\d+)/.exec(line) ?? [];
    for (const [kind, shown, words] of [['net', net, 'net'], ['VAT', vat, 'VAT'], ['both', both, 'net and VAT']] as const) {
      await page.goto('/months/2026-09');
      await page.getByRole('link', { name: new RegExp(`^${kind} \\d+$`) }).click();
      await expect(page.getByText(`Only records that differ in ${words}.`)).toBeVisible();
      await expect(page.getByText(new RegExp(`^${shown} records?\\. Your own VAT`))).toBeVisible();
      const first = page.getByRole('table').getByRole('row').nth(1);
      await expect(first).toContainText(`you say`);
      await expect(first).toContainText('Amount differs');
    }
    // Leaving the filter shows every amount difference again.
    await page.getByRole('button', { name: 'Show all differences' }).click();
    await expect(page.getByText(new RegExp(`^${Number(net) + Number(vat) + Number(both)} records?\\. Your own VAT`))).toBeVisible();
    await context.close();
  });

  test('[R11] a month with many records is read page by page', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-09');
    const rows = page.getByRole('table').getByRole('row');
    await expect(rows.nth(1)).toBeVisible();
    const firstPage = await rows.count();
    expect(firstPage).toBeGreaterThan(10);
    expect(firstPage).toBeLessThan(500); // not the 2,000 records at once
    const first = await rows.nth(1).innerText();
    await page.getByRole('button', { name: /^Next page/ }).first().click();
    await expect(rows.nth(1)).not.toHaveText(first);
    await expect(page.getByText(/^Page 2 of /).first()).toBeVisible();
    await context.close();
  });

  test('[R11] a record shows both sides next to each other, with the reason', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await openRecords(page, '2026-10');
    await rowOf(page, 'PV-1007').getByRole('link', { name: 'PV-1007' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-1007' })).toBeVisible();
    await expect(page.getByText('The number fits, but the supplier says Rs 15,000.00 net and Rs 2,700.00 VAT, and you say Rs 16,500.00 net and Rs 2,970.00 VAT.')).toBeVisible();

    const sides = page.getByRole('table', { name: /Your record and the supplier's invoice/ }).or(page.getByRole('table').filter({ hasText: 'Your books' }));
    await expect(sides.getByRole('columnheader', { name: 'Your books' })).toBeVisible();
    await expect(sides.getByRole('columnheader', { name: /^Supplier/ })).toBeVisible();
    await expect(sides.getByRole('row', { name: /^Net/ })).toContainText('Rs 16,500.00');
    await expect(sides.getByRole('row', { name: /^Net/ })).toContainText('Rs 15,000.00');
    await expect(sides.getByRole('row', { name: /^VAT/ })).toContainText('Rs 2,970.00');
    await expect(sides.getByRole('row', { name: /^VAT/ })).toContainText('Rs 2,700.00');
    await context.close();
  });
});

test.describe('Approving with more than one person [R14] [R15]', () => {
  async function selectMatched(page: Page) {
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await expect(page.getByText('4 records selected. VAT to claim: Rs 18,540.00.')).toBeVisible();
  }

  test('[R14] nothing is approved when a colleague approved the same records first', async ({ browser, baseURL }) => {
    const first = await visitor(browser, baseURL, 'Approver');
    const second = await visitor(browser, baseURL, 'Approver');
    // Two people and not one person in two windows: a session is never lent to two open visitors.
    const sessionOf = async (who: typeof first) => (await who.context.cookies()).find((c) => c.name === 'SESSION')?.value;
    expect(await sessionOf(first)).toBeTruthy();
    expect(await sessionOf(second)).not.toBe(await sessionOf(first));
    await selectMatched(first.page);
    await selectMatched(second.page);

    await first.page.getByRole('button', { name: 'Approve 4 records' }).click();
    await first.page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).click();
    await expect(first.page.getByRole('dialog', { name: 'Records approved' })).toBeVisible();

    await second.page.getByRole('button', { name: 'Approve 4 records' }).click();
    await second.page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).click();
    const refusal = second.page.getByRole('region', { name: /^Nothing was approved\. 4 records could not be approved\./ });
    await expect(refusal).toBeVisible();
    await expect(refusal.getByRole('row', { name: /PV-1001/ })).toContainText('already approved, perhaps by a colleague');
    await first.context.close();
    await second.context.close();
  });

  test('[R15] a double click on the approve button approves once and shows one answer', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await selectMatched(page);
    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).dblclick();
    await expect(page.getByRole('dialog', { name: 'Records approved' })).toContainText('Approved 4 records');

    await page.goto('/history');
    await expect(page.getByRole('row', { name: /Approved\. demo-approver approved 4 records\./ })).toHaveCount(1);
    await expect(page.getByRole('row', { name: /Approval refused\./ })).toHaveCount(0);
    await context.close();
  });

  test('[R15] a retry with the same key after a lost answer gives the first answer and approves nothing extra', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await selectMatched(page);
    // The answer of the first request is thrown away, as if the connection broke. The screen then sends the same key again.
    let calls = 0;
    await page.route('**/api/approvals', async (route) => {
      calls += 1;
      if (calls === 1) {
        await route.fetch();
        await route.abort('connectionreset');
      } else {
        await route.continue();
      }
    });
    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Approve 4 records' }).click();
    await expect(dialog.getByRole('alert')).toBeVisible();
    await dialog.getByRole('button', { name: 'Try again' }).click();
    await expect(page.getByRole('dialog', { name: 'Records approved' })).toContainText('Approved 4 records');
    expect(calls).toBe(2);

    await page.goto('/history');
    await expect(page.getByRole('row', { name: /Approved\. demo-approver approved 4 records\./ })).toHaveCount(1);
    await context.close();
  });
});
