import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, type Browser, type BrowserContext, type Locator, type Page } from '@playwright/test';

export const HONESTY_LINE = 'Made-up data. Not connected to any tax system. Not affiliated with the IRD.';
export const UPLOAD_HONESTY_LINE = 'Upload made-up data only. Other visitors can see what you upload.';

export type Role = 'Preparer' | 'Approver';

/** One visitor with an own browser session, so that a preparer and an approver can work at the same time. */
export async function visitor(browser: Browser, baseURL: string | undefined, role: Role): Promise<{ page: Page; context: BrowserContext }> {
  const context = await browser.newContext({ baseURL });
  const page = await context.newPage();
  await signInAs(page, role);
  return { page, context };
}

/** The demo button of the sign-in screen, the way a visitor from a hiring team uses it. */
export async function signInAs(page: Page, role: Role) {
  await page.goto('/');
  await page.getByRole('button', { name: new RegExp(`^Sign in as ${role} `) }).click();
  await expect(page.getByRole('heading', { level: 1, name: /^Month/ })).toBeVisible();
}

/** The button of every page in demo mode. It empties everything and loads the September sample month. */
export async function resetDemo(page: Page) {
  await page.getByRole('button', { name: 'Reset the demo', exact: true }).click();
  await page.getByRole('button', { name: 'Reset the demo for everybody' }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();
  await expect(page.getByRole('dialog')).toHaveCount(0);
}

export function nav(page: Page) {
  return page.getByRole('navigation', { name: 'Screens' });
}

export async function openImports(page: Page) {
  await nav(page).getByRole('link', { name: 'Imports', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();
}

export type Upload = { name: string; mimeType: string; buffer: Buffer };

/** Uploads one file in the dialog of the Imports screen, and returns the text of the answer. Closes the dialog. */
export async function upload(page: Page, kind: 'purchases' | 'suppliers', file: Upload | { sample: string }, month?: string): Promise<string> {
  await openImports(page);
  await page.getByRole('button', { name: kind === 'purchases' ? 'Upload purchase records' : 'Upload supplier invoices' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toBeVisible();
  if (month) await dialog.getByLabel(/^Month of these records/).fill(month);
  if ('sample' in file) await dialog.getByRole('button', { name: `Use ${file.sample}` }).click();
  else await dialog.locator('input[type=file]').setInputFiles(file);
  await dialog.getByRole('button', { name: 'Upload', exact: true }).click();
  const answer = dialog.getByRole('status').filter({ hasText: /^Saved / });
  await expect(answer).toBeVisible();
  const text = await answer.innerText();
  await dialog.getByRole('button', { name: 'Close' }).click();
  await expect(dialog).toHaveCount(0);
  return text;
}

/** The number in a name such as "Matched, 1,735 waiting". */
export function countIn(text: string | null): number {
  const found = /(\d[\d,]*)/.exec(text ?? '');
  if (!found?.[1]) throw new Error(`No number in "${text}"`);
  return Number(found[1].replaceAll(',', ''));
}

/** The 12 sample records of October 2026, uploaded the way the demo tells a visitor to do. */
export async function uploadOctoberSamples(page: Page) {
  await upload(page, 'suppliers', { sample: 'supplier-documents.zip' });
  await upload(page, 'purchases', { sample: 'purchases.csv' }, '2026-10');
}

/** The header that every request which changes something must repeat (api.yaml, top). */
export async function csrfHeader(context: BrowserContext): Promise<Record<string, string>> {
  const token = (await context.cookies()).find((c) => c.name === 'XSRF-TOKEN');
  if (!token) throw new Error('The session has no XSRF-TOKEN cookie');
  return { 'X-XSRF-TOKEN': token.value };
}

/** A purchase file of October 2026 in which one value of the sample is changed, as a preparer who corrects a record. */
export function changedPurchases(from: string, to: string): Upload {
  const original = readFileSync(fileURLToPath(new URL('../../docs/samples/purchases.csv', import.meta.url)), 'utf8');
  if (!original.includes(from)) throw new Error(`The sample file has no "${from}"`);
  return { name: 'purchases-corrected.csv', mimeType: 'text/csv', buffer: Buffer.from(original.replace(from, to)) };
}

/** The records screen of a month, with the chip of one result pressed. */
export async function openRecords(page: Page, month: string, chip?: string) {
  await page.goto(`/months/${month}/records`);
  await expect(page.getByRole('heading', { level: 1, name: /^Records, / })).toBeVisible();
  if (chip) await page.getByRole('group', { name: 'Show results' }).getByRole('button', { name: new RegExp(`^${chip}`) }).click();
}

/** Presses Tab until the wanted element has the focus. A page where it never gets there fails the test. */
export async function tabTo(page: Page, wanted: Locator, what: string, limit = 150) {
  for (let i = 0; i < limit; i++) {
    await page.keyboard.press('Tab');
    if (await wanted.evaluate((element) => element === document.activeElement).catch(() => false)) return;
  }
  throw new Error(`Tab did not reach ${what} within ${limit} presses`);
}
