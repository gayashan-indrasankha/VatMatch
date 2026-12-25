import { expect, test, type Page } from '@playwright/test';
import { resetDemo, uploadOctoberSamples, upload, visitor } from './helpers';

const number = (text: string | null) => Number((/[\d,]+/.exec(text ?? '') ?? ['NaN'])[0].replaceAll(',', ''));

/** The count in the row of a table of the overview, such as the row "Unclear". */
async function countOf(page: Page, row: string | RegExp): Promise<number> {
  const cell = page.getByRole('row', { name: row }).getByRole('link', { name: /^[\d,]+ records?$/ });
  return number(await cell.innerText());
}

test.describe('The overview of a month [R10]', () => {
  test.beforeEach(async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(page);
    await context.close();
  });

  test('[R10] the groups of the sample month add up to the records that were uploaded', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await expect(page.getByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();

    const waiting = await countOf(page, /^Waiting for approval/);
    const approved = await countOf(page, /^Approved/);
    const mismatches = await countOf(page, /^In mismatches/);
    const byResult = [
      await countOf(page, /^Amount differs/),
      await countOf(page, /^Possible duplicate/),
      await countOf(page, /^Not reported by supplier/),
      await countOf(page, /^Unclear/),
    ];
    expect(approved).toBe(0);
    expect(byResult.reduce((a, b) => a + b, 0)).toBe(mismatches);

    // The same number must be on the screen of the uploads, so the overview cannot lose a record.
    const latest = await page.getByText(/^Purchase records: .*added/).innerText();
    const added = number(/(\d[\d,]*) added/.exec(latest)?.[1] ?? null);
    expect(waiting + approved + mismatches).toBe(added);

    // The split of the amount differences is a sentence, and its three parts add up.
    const kinds = /net (\d+), VAT (\d+), both (\d+)/.exec(await page.getByText(/Kind of difference/).innerText());
    expect(kinds).not.toBeNull();
    expect(Number(kinds?.[1]) + Number(kinds?.[2]) + Number(kinds?.[3])).toBe(byResult[0]);

    // A number is a link, and the list behind it shows exactly that many records.
    await page.getByRole('row', { name: /^Unclear/ }).getByRole('link').click();
    await expect(page.getByRole('heading', { level: 1, name: 'Records, September 2026' })).toBeVisible();
    await expect(page.getByText(new RegExp(`^${byResult[3]} records?\\. Your own VAT`))).toBeVisible();
    await context.close();
  });

  test('[R10] the twelve sample records give the results of the worked examples, with their VAT', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await uploadOctoberSamples(page);
    await page.goto('/months/2026-10');
    await expect(page.getByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();

    await expect(page.getByRole('row', { name: /^Waiting for approval/ })).toContainText('4 records');
    await expect(page.getByRole('row', { name: /^Waiting for approval/ })).toContainText('Rs 18,540.00');
    await expect(page.getByRole('row', { name: /^Approved/ })).toContainText('Rs 0.00');
    await expect(page.getByRole('row', { name: /^In mismatches/ })).toContainText('8 records');
    await expect(page.getByRole('row', { name: /^In mismatches/ })).toContainText('Rs 27,720.00');
    await expect(page.getByRole('row', { name: /^Amount differs/ })).toContainText('2 records');
    await expect(page.getByRole('row', { name: /^Amount differs/ })).toContainText('net 0, VAT 0, both 2');
    await expect(page.getByRole('row', { name: /^Possible duplicate/ })).toContainText('1 record');
    await expect(page.getByRole('row', { name: /^Not reported by supplier/ })).toContainText('1 record');
    await expect(page.getByRole('row', { name: /^Unclear/ })).toContainText('4 records');
    await expect(page.getByText('Purchase records: purchases.csv')).toContainText('12 added, 0 changed, 0 removed');
    await expect(page.getByText('Supplier invoices: supplier-documents.zip')).toContainText('14 added');

    // Not in your records lists 26OCT_COL_00190, which no record of the company names.
    await page.getByRole('link', { name: /^Not in your records: / }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Not in your records' })).toBeVisible();
    await page.getByLabel('Invoice number').fill('26OCT_COL_00190');
    await expect(page.getByRole('cell', { name: '26OCT_COL_00190' })).toBeVisible();
    await context.close();
  });

  test('[R10] what was rejected in the latest upload is shown on the month, with the file it came from', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    const csv = [
      'record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount',
      'PV-1,999100001,Made Up Traders,INV-1,2026-11-05,1000.00,180.00',
      'PV-2,not-a-tin,Made Up Traders,INV-2,2026-11-05,1000.00,180.00',
      '',
    ].join('\n');
    const answer = await upload(page, 'purchases', { name: 'one-bad-row.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) }, '2026-11');
    expect(answer).toContain('1 added');
    expect(answer).toContain('1 rejected');

    await page.goto('/months/2026-11');
    await expect(page.getByText(/^Purchase records: one-bad-row\.csv/)).toContainText('1 added, 0 changed, 0 removed, 1 rejected');
    await context.close();
  });
});
