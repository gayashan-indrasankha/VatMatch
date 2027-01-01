import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { expect, type Browser, type BrowserContext, type Locator, type Page } from '@playwright/test';

export const HONESTY_LINE = 'Made-up data. Not connected to any tax system. Not affiliated with the IRD.';
export const UPLOAD_HONESTY_LINE = 'Upload made-up data only. Other visitors can see what you upload.';

export type Role = 'Preparer' | 'Approver';

type Session = Awaited<ReturnType<BrowserContext['storageState']>>;

// The server starts at most 120 sign-ins in 15 minutes for one network address (R26), and a hosted copy keeps that
// limit. So a session is signed in once and used again by later visitors. It is lent to one open visitor at a time,
// so two visitors who are open together are always two sessions.
const idle: Record<Role, Session[]> = { Preparer: [], Approver: [] };

/** One visitor with an own browser session, so that a preparer and an approver can work at the same time. */
export async function visitor(browser: Browser, baseURL: string | undefined, role: Role): Promise<{ page: Page; context: BrowserContext }> {
  let session = idle[role].pop();
  const context = await browser.newContext(session ? { baseURL, storageState: session } : { baseURL });
  if (session) {
    // Only 401 means that the session is over. Any other answer is a fault, which a new sign-in would hide.
    const me = (await context.request.get('/api/me')).status();
    expect([200, 401], 'GET /api/me with a saved session').toContain(me);
    if (me === 401) {
      await context.clearCookies();
      session = undefined;
    }
  }
  if (!session) {
    await signInOverApi(context, role);
    session = await context.storageState();
  }
  context.on('close', () => idle[role].push(session));
  const page = await context.newPage();
  await openStartPage(page, role);
  return { page, context };
}

/** For a test that only needs somebody who is signed in: the two steps of api.yaml, without a screen. */
export async function signInAs(page: Page, role: Role) {
  await signInOverApi(page.context(), role);
  await openStartPage(page, role);
}

/** The start page of a signed-in person. It names the role, so a session of the wrong person fails here. */
async function openStartPage(page: Page, role: Role) {
  await page.goto('/');
  await expect(page.getByRole('heading', { level: 1, name: /^Month/ })).toBeVisible();
  await expect(page.getByText(new RegExp(`^${role}: .*\\(demo\\)`))).toBeVisible();
}

/** The password and then the code, which the answer carries for a demo account. The context then holds the session. */
async function signInOverApi(context: BrowserContext, role: Role) {
  const api = context.request;
  const info = await api.get('/api/info');
  expect(info.status(), 'GET /api/info').toBe(200);
  const { demoAccounts } = (await info.json()) as { demoAccounts: { email: string; password: string; role: string }[] };
  const account = demoAccounts.find((a) => a.role === role.toUpperCase());
  if (!account) throw new Error(`GET /api/info names no demo account for ${role}`);
  const started = await api.post('/api/sign-in', { headers: await csrfHeader(context), data: { email: account.email, password: account.password } });
  expect(started.status(), `POST /api/sign-in: ${await started.text()}`).toBe(202);
  const { demoCode } = (await started.json()) as { demoCode: string | null };
  const signedIn = await api.post('/api/sign-in/code', { headers: await csrfHeader(context), data: { code: demoCode } });
  expect(signedIn.status(), `POST /api/sign-in/code: ${await signedIn.text()}`).toBe(200);
}

type OnScreen = {
  /** How a control is used. The keyboard tests reach it with Tab. */
  press?: (control: Locator, what: string) => Promise<void>;
  /** Called on every page of the way, before anything on it is used. */
  look?: (where: string) => Promise<void>;
};

/**
 * Signs in on the screens, the way a visitor from a hiring team does, starting on the sign-in page.
 * The names are fixed in docs/quality.md. The page of version 1 has one button for each role instead;
 * VM-94 removes that way from here.
 */
export async function signInOnScreen(page: Page, role: Role, { press = (control) => control.click(), look = async () => {} }: OnScreen = {}) {
  await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
  const demo = page.getByRole('link', { name: 'Explore the demo', exact: true });
  const oldButton = (of: Role) => page.getByRole('button', { name: new RegExp(`^Sign in as ${of} `) });
  // Both pages show these only after GET /api/info has answered.
  await expect(demo.or(oldButton(role)).first()).toBeVisible();

  if (!(await demo.isVisible())) {
    await expect(oldButton('Preparer')).toBeVisible();
    await expect(oldButton('Approver')).toBeVisible();
    await look('sign-in');
    await press(oldButton(role), `the demo button of the ${role}`);
    return;
  }

  await expect(page.getByRole('button', { name: /^Sign in as / }), 'no old button beside the link').toHaveCount(0);
  await look('sign-in');
  await press(demo, 'the link Explore the demo');
  await expect(page).toHaveURL(/\/demo(\?|$)/);
  const button = (of: Role) => page.getByRole('button', { name: new RegExp(`^Continue as ${of}`) });
  await expect(button('Preparer')).toBeVisible();
  await expect(button('Approver')).toBeVisible();
  await look('the demo page');
  await press(button(role), `the button Continue as ${role}`);
  const useCode = page.getByRole('button', { name: 'Use this code', exact: true });
  await expect(useCode).toBeVisible();
  await look('the page with the code');
  await press(useCode, 'the button Use this code');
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
