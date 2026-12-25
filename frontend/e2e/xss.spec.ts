import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, test, type Page } from '@playwright/test';
import { resetDemo, upload, visitor } from './helpers';

// Each payload runs code if the page puts it into the HTML, and each sets a different flag so that a failure says which way in it used.
const IN_SUPPLIER = '<img src=x onerror=window.__xss=1>';
const IN_INVOICE = '<svg onload=window.__xss=2>';
const IN_FILE_NAME = '<img src=x onerror=window.__xss=3>.csv';
const IN_DOC_SUPPLIER = '<img src=x onerror=window.__xss=8>';
const IN_DOC_INVOICE = '<svg onload=window.__xss=9>';
const IN_UPLOAD_NAME = '<img src=x onerror=window.__xss=10>.csv';
const IN_NOTE = '<img src=x onerror=window.__xss=4><script>window.__xss=5</script>';

declare global {
  interface Window {
    __xss?: number;
  }
}

/** Watches the page: a dialog (alert) or a flag set by a payload means that code from a stranger ran. */
function watch(page: Page) {
  const seen: string[] = [];
  page.on('dialog', (dialog) => {
    seen.push(`dialog: ${dialog.message()}`);
    void dialog.dismiss();
  });
  return seen;
}

async function expectNothingRan(page: Page, seen: string[], where: string) {
  expect(await page.evaluate(() => window.__xss), `${where}: a payload ran`).toBeUndefined();
  expect(seen, where).toEqual([]);
  // The payloads would have become elements. Only the screen's own elements may exist.
  await expect(page.locator('img[src="x"], svg[onload], body script'), where).toHaveCount(0);
}

const csv = [
  'record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount',
  `PV-X1,999100001,${IN_SUPPLIER},${IN_INVOICE},2026-11-05,1000.00,180.00`,
  '',
].join('\n');

test.beforeEach(async ({ browser, baseURL }) => {
  const { page, context } = await visitor(browser, baseURL, 'Preparer');
  await resetDemo(page);
  await context.close();
});

/** The sample invoice with a supplier name and an invoice number from a stranger. Only these two values and the TIN differ. */
function hostileInvoice() {
  const original = readFileSync(fileURLToPath(new URL('../../docs/samples/invoice.xml', import.meta.url)), 'utf8');
  const escape = (text: string) => text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
  const xml = original
    .replaceAll('Sample Paper Supplies (Pvt) Ltd', escape(IN_DOC_SUPPLIER))
    .replaceAll('26OCT_COL_00140', escape(IN_DOC_INVOICE))
    .replaceAll('999100001', '999100077');
  return { name: 'hostile-invoice.xml', mimeType: 'application/xml', buffer: Buffer.from(xml) };
}

test.describe('A script in a name, a file name or a note is shown as text [T11]', () => {
  test('[T11] a script in the supplier name, the invoice number and the file name is text on every screen', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    const seen = watch(page);
    const answer = await upload(page, 'purchases', { name: IN_FILE_NAME, mimeType: 'text/csv', buffer: Buffer.from(csv) }, '2026-11');
    expect(answer).toContain('1 added');

    // The answer of the upload dialog and the list of uploads show the file name as it is.
    await page.goto('/imports');
    await expect(page.getByText(IN_FILE_NAME, { exact: true })).toBeVisible();
    await expectNothingRan(page, seen, 'imports');

    await page.goto('/months/2026-11');
    await expect(page.getByText(`Purchase records: ${IN_FILE_NAME}`)).toBeVisible();
    await expectNothingRan(page, seen, 'month');

    await page.goto('/months/2026-11/records');
    await expect(page.getByRole('cell', { name: IN_SUPPLIER })).toBeVisible();
    await expect(page.getByRole('cell', { name: IN_INVOICE })).toBeVisible();
    await expect(page.getByLabel('Supplier')).toContainText(IN_SUPPLIER);
    await expectNothingRan(page, seen, 'records');

    await page.goto('/months/2026-11/suppliers');
    await expect(page.getByLabel('Supplier')).toContainText(IN_SUPPLIER);
    await expectNothingRan(page, seen, 'suppliers');

    await page.goto('/months/2026-11/records');
    await page.getByRole('link', { name: 'PV-X1' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-X1' })).toBeVisible();
    await expect(page.getByText(IN_SUPPLIER).first()).toBeVisible();
    await expectNothingRan(page, seen, 'record');

    await page.goto('/history');
    await expect(page.getByText('Purchase records uploaded.').first()).toBeVisible();
    await expectNothingRan(page, seen, 'history');
    await context.close();
  });

  test('[T11] a script in a note is text on the record and in the history of the record', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    const seen = watch(page);
    await upload(page, 'purchases', { name: 'for-the-note.csv', mimeType: 'text/csv', buffer: Buffer.from(csv.replace(IN_SUPPLIER, 'Made Up Traders').replace(IN_INVOICE, 'INV-77')) }, '2026-11');
    await page.goto('/months/2026-11/records');
    await page.getByRole('link', { name: 'PV-X1' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-X1' })).toBeVisible();

    const form = page.getByRole('form', { name: 'Write a note' });
    await form.getByLabel('Other').check();
    await form.getByLabel(/^Comment/).fill(IN_NOTE);
    await form.getByRole('button', { name: /^Save/ }).click();
    await expect(page.getByText('The note was saved.')).toBeVisible();
    await expect(page.getByRole('region', { name: 'Notes' }).getByText(IN_NOTE, { exact: false })).toBeVisible();
    await expectNothingRan(page, seen, 'note');

    await page.reload();
    await expect(page.getByText(IN_NOTE, { exact: false }).first()).toBeVisible();
    await expectNothingRan(page, seen, 'note after reload');

    await page.goto('/history');
    await expectNothingRan(page, seen, 'history');
    await context.close();
  });

  test('[T11] a script in the supplier name and invoice number of a supplier invoice is text in Not in your records and on the record', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    const seen = watch(page);
    const answer = await upload(page, 'suppliers', hostileInvoice());
    expect(answer).toContain('1 added');

    // Nothing names the invoice yet, so it is listed under Not in your records.
    await page.goto('/unrecorded');
    await page.getByLabel('Supplier TIN (9 digits)').fill('999100077');
    await expect(page.getByRole('cell', { name: IN_DOC_INVOICE })).toBeVisible();
    await expect(page.getByText(IN_DOC_SUPPLIER).first()).toBeVisible();
    await expectNothingRan(page, seen, 'not in your records');

    // A record of the company that names the invoice shows the supplier's side of it.
    const csvOfRecord = [
      'record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount',
      `PV-X2,999100077,Made Up Traders,${IN_DOC_INVOICE},2026-10-12,40000.00,7200.00`,
      '',
    ].join('\n');
    await upload(page, 'purchases', { name: 'record-of-the-invoice.csv', mimeType: 'text/csv', buffer: Buffer.from(csvOfRecord) }, '2026-10');
    await page.goto('/months/2026-10/records');
    await page.getByRole('link', { name: 'PV-X2' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-X2' })).toBeVisible();
    await expect(page.getByText('Matched', { exact: true }).first()).toBeVisible();
    await expect(page.getByText(IN_DOC_INVOICE).first()).toBeVisible();
    await expectNothingRan(page, seen, 'the supplier side of a record');
    await context.close();
  });

  test('[T11] a script in the file name of an upload is text in the earlier versions of a record and in the search of the history', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    const seen = watch(page);
    const header = 'record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount';
    const file = (name: string, vat: string) => ({ name, mimeType: 'text/csv', buffer: Buffer.from([header, `PV-X3,999100001,Made Up Traders,INV-X3,2026-11-05,1000.00,${vat}`, ''].join('\n')) });
    await upload(page, 'purchases', file('first.csv', '180.00'), '2026-11');
    // The second upload changes the record, so the first version becomes an earlier version that names this file.
    await upload(page, 'purchases', file(IN_UPLOAD_NAME, '170.00'), '2026-11');

    await page.goto('/months/2026-11/records');
    await page.getByRole('link', { name: 'PV-X3' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-X3' })).toBeVisible();
    const earlier = page.getByRole('region', { name: 'Earlier versions' });
    await expect(earlier.getByText(IN_UPLOAD_NAME, { exact: false })).toBeVisible();
    await expectNothingRan(page, seen, 'earlier versions on the record');

    await page.goto('/history');
    await page.getByLabel('Record reference').fill('PV-X3');
    await page.getByRole('button', { name: 'Search the record' }).click();
    await expect(page.getByText(IN_UPLOAD_NAME, { exact: false }).first()).toBeVisible();
    await expectNothingRan(page, seen, 'the history of a record');
    await context.close();
  });

  test('[T11] the page itself refuses scripts that it did not bring, even if one got into the HTML', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    const response = await page.request.get('/');
    const policy = response.headers()['content-security-policy'] ?? '';
    expect(policy).toContain("default-src 'self'");
    expect(policy).not.toContain('unsafe-inline');
    expect(policy).not.toContain('unsafe-eval');

    // Code that a strange script would use: an inline script and an inline handler. The browser must not run them.
    const violations: string[] = [];
    page.on('console', (message) => {
      if (message.text().includes('Content Security Policy')) violations.push(message.text());
    });
    await page.evaluate(() => {
      const script = document.createElement('script');
      script.textContent = 'window.__xss = 6';
      document.body.appendChild(script);
      const image = document.createElement('img');
      image.setAttribute('src', 'x');
      image.setAttribute('onerror', 'window.__xss = 7');
      document.body.appendChild(image);
    });
    await expect.poll(() => violations.length, { message: 'the browser reports the refused script' }).toBeGreaterThan(0);
    expect(await page.evaluate(() => window.__xss)).toBeUndefined();
    await context.close();
  });
});
