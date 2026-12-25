import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Locator, type Page } from '@playwright/test';
import { changedPurchases, openRecords, resetDemo, upload, uploadOctoberSamples, visitor } from './helpers';

const RULES = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

async function expectNoViolations(page: Page, where: string) {
  const result = await new AxeBuilder({ page }).withTags(RULES).analyze();
  const summary = result.violations.map((v) => `${v.id}: ${v.help} (${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(' | ')})`);
  expect(summary, `Accessibility problems on ${where}`).toEqual([]);
}

/** Presses Tab until the wanted element has the focus. A page where it never gets there fails the test. */
async function tabTo(page: Page, wanted: Locator, what: string, limit = 150) {
  for (let i = 0; i < limit; i++) {
    await page.keyboard.press('Tab');
    if (await wanted.evaluate((element) => element === document.activeElement).catch(() => false)) return;
  }
  throw new Error(`Tab did not reach ${what} within ${limit} presses`);
}

test.beforeEach(async ({ browser, baseURL }) => {
  const { page, context } = await visitor(browser, baseURL, 'Preparer');
  await resetDemo(page);
  await uploadOctoberSamples(page);
  await context.close();
});

test.describe('Every screen passes the accessibility check [Q5]', () => {
  test('[Q5] the sign-in screen has no accessibility problem', async ({ page }) => {
    await page.goto('/sign-in');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Sign in as Approver / })).toBeVisible();
    await expectNoViolations(page, 'sign-in');
  });

  test('[Q5] the check does find a problem when a page has one', async ({ page }) => {
    await page.goto('/sign-in');
    await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await page.evaluate(() => {
      document.body.insertAdjacentHTML('beforeend', '<button type="button"></button><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=">');
    });
    const result = await new AxeBuilder({ page }).withTags(RULES).analyze();
    expect(result.violations.map((v) => v.id)).toEqual(expect.arrayContaining(['button-name', 'image-alt']));
  });

  test('[Q5] every screen of the approver has no accessibility problem', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    const screens: [string, string][] = [
      ['/months/2026-09', 'Month, September 2026'],
      ['/months/2026-10', 'Month, October 2026'],
      ['/months/2026-10/records', 'Records, October 2026'],
      ['/months/2026-10/records?result=MATCHED&approved=false', 'Records, October 2026'],
      ['/months/2026-09/records', 'Records, September 2026'],
      ['/months/2026-10/suppliers', 'Suppliers, October 2026'],
      ['/months/2026-10/changed-later', 'Approved, changed later, October 2026'],
      ['/unrecorded', 'Not in your records'],
      ['/imports', 'Imports'],
      ['/history', 'History'],
    ];
    for (const [address, heading] of screens) {
      await page.goto(address);
      await expect(page.getByRole('heading', { level: 1, name: heading }), address).toBeVisible();
      await expect(page.getByText(/^Loading/)).toHaveCount(0);
      await expectNoViolations(page, address);
    }

    // A record that is not matched, with its reason and the sides next to each other.
    await openRecords(page, '2026-10');
    await page.getByRole('table').getByRole('link', { name: 'PV-1007' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-1007' })).toBeVisible();
    await expectNoViolations(page, 'a record');
    await context.close();
  });

  test('[Q5] the preparer\'s screens, dialogs and the refusal have no accessibility problem', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await page.goto('/imports');
    await expect(page.getByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();
    await expectNoViolations(page, 'imports of the preparer');

    for (const button of ['Upload purchase records', 'Upload supplier invoices']) {
      await page.getByRole('button', { name: button }).click();
      await expect(page.getByRole('dialog')).toBeVisible();
      await expectNoViolations(page, `the dialog ${button}`);
      await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();
    }

    await page.getByRole('button', { name: 'Upload purchase records' }).click();
    const dialog = page.getByRole('dialog');
    await dialog.getByLabel(/^Month of these records/).fill('2026-12');
    await dialog.locator('input[type=file]').setInputFiles({ name: 'bad.csv', mimeType: 'text/csv', buffer: Buffer.from('record_ref,supplier_tin\nPV-1,abc\n') });
    await dialog.getByRole('button', { name: 'Upload', exact: true }).click();
    await expect(dialog.getByRole('alert').or(dialog.getByRole('status')).first()).toBeVisible();
    await expectNoViolations(page, 'the answer of a refused upload');
    await dialog.getByRole('button', { name: /^(Close|Cancel)/ }).first().click();

    await page.getByRole('button', { name: 'Reset the demo', exact: true }).click();
    await expect(page.getByRole('dialog', { name: 'Reset the demo?' })).toBeVisible();
    await expectNoViolations(page, 'the reset dialog');
    await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click();

    await page.goto('/months/2026-10/records');
    await page.getByRole('table').getByRole('link', { name: 'PV-1007' }).click();
    await expect(page.getByRole('form', { name: 'Write a note' })).toBeVisible();
    await expectNoViolations(page, 'a record with the form for notes');
    await page.getByRole('form', { name: 'Write a note' }).getByRole('button', { name: /^Save/ }).click();
    await expect(page.getByRole('alert').filter({ hasText: 'Choose what you decided' })).toBeVisible();
    await expectNoViolations(page, 'the form for notes with its error');
    await context.close();
  });

  test('[Q5] the approval dialogs and the refusal have no accessibility problem', async ({ browser, baseURL }) => {
    const preparer = await visitor(browser, baseURL, 'Preparer');
    const approver = await visitor(browser, baseURL, 'Approver');
    const page = approver.page;
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await expect(page.getByText(/^4 records selected\./)).toBeVisible();
    await expectNoViolations(page, 'the records with a selection');

    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    await expect(page.getByRole('dialog', { name: 'Approve 4 records?' })).toBeVisible();
    await expectNoViolations(page, 'the question before approving');

    await upload(preparer.page, 'purchases', changedPurchases('2026-10-05,10000.00,1800.00', '2026-10-05,10000.00,1700.00'), '2026-10');
    await page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).click();
    await expect(page.getByRole('region', { name: /^Nothing was approved/ })).toBeVisible();
    await expectNoViolations(page, 'the refusal');

    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await page.getByRole('button', { name: /^Approve \d+ records?$/ }).click();
    await page.getByRole('dialog').getByRole('button', { name: /^Approve \d+ records?$/ }).click();
    await expect(page.getByRole('dialog', { name: 'Records approved' })).toBeVisible();
    await expectNoViolations(page, 'the answer after approving');
    await approver.context.close();
    await preparer.context.close();
  });
});

test.describe('Everything works with the keyboard alone [Q5]', () => {
  test('[Q5] sign in, choose a result, select, approve and read the history without a mouse', async ({ page }) => {
    await page.goto('/sign-in');
    const approver = page.getByRole('button', { name: /^Sign in as Approver / });
    await tabTo(page, approver, 'the demo button of the approver');
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { level: 1, name: /^Month, / })).toBeVisible();

    const screens = page.getByRole('navigation', { name: 'Screens' });
    await tabTo(page, screens.getByRole('link', { name: 'Imports', exact: true }), 'the link Imports');
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();

    // The records of October, by keyboard: choose Matched, select all, open the question, leave with Escape, open it again, approve.
    await page.goto('/months/2026-10/records');
    await expect(page.getByRole('heading', { level: 1, name: 'Records, October 2026' })).toBeVisible();
    const matched = page.getByRole('group', { name: 'Show results' }).getByRole('button', { name: /^Matched/ });
    await tabTo(page, matched, 'the Matched button');
    await page.keyboard.press('Space');
    await expect(matched).toHaveAttribute('aria-pressed', 'true');

    await tabTo(page, page.getByRole('button', { name: 'Select all matched records' }), 'Select all');
    await page.keyboard.press('Enter');
    await expect(page.getByText('4 records selected. VAT to claim: Rs 18,540.00.')).toBeVisible();

    const approve = page.getByRole('button', { name: 'Approve 4 records' });
    await tabTo(page, approve, 'the Approve button', 20);
    await page.keyboard.press('Enter');
    const dialog = page.getByRole('dialog', { name: 'Approve 4 records?' });
    await expect(dialog).toBeVisible();
    // The focus is inside the dialog, and Tab cannot leave it.
    for (let i = 0; i < 6; i++) {
      await page.keyboard.press('Tab');
      expect(await dialog.evaluate((box) => box.contains(document.activeElement)), `Tab ${i + 1} stays in the dialog`).toBe(true);
    }
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(approve).toBeFocused();

    await page.keyboard.press('Enter');
    await expect(dialog).toBeVisible();
    await tabTo(page, dialog.getByRole('button', { name: 'Approve 4 records' }), 'the Approve button of the dialog', 10);
    await page.keyboard.press('Enter');
    const done = page.getByRole('dialog', { name: 'Records approved' });
    await expect(done).toContainText('Approved 4 records');
    // The focus is already in this dialog, so Tab reaches Close without a detour, and Enter closes it.
    await expect(done.getByRole('heading', { name: 'Records approved' })).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(done.getByRole('button', { name: 'Close' })).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(page.getByRole('dialog')).toHaveCount(0);

    await tabTo(page, page.getByRole('navigation', { name: 'Screens' }).getByRole('link', { name: 'History', exact: true }), 'the link History');
    await page.keyboard.press('Enter');
    await expect(page.getByRole('row', { name: /demo-approver approved 4 records\./ })).toBeVisible();
  });

  test('[Q5] after an approval the focus is in the dialog, and Escape moves it to the notice', async ({ browser, baseURL }) => {
    const preparer = await visitor(browser, baseURL, 'Preparer');
    await resetDemo(preparer.page);
    await uploadOctoberSamples(preparer.page);
    const { page } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-10', 'Matched');
    await page.getByRole('button', { name: 'Select all matched records' }).click();
    await page.getByRole('button', { name: 'Approve 4 records' }).click();
    await page.getByRole('dialog').getByRole('button', { name: 'Approve 4 records' }).press('Enter');
    const done = page.getByRole('dialog', { name: 'Records approved' });
    await expect(done).toBeVisible();
    await expect(done.getByRole('heading', { name: 'Records approved' })).toBeFocused();
    expect(await page.evaluate(() => !!document.activeElement?.closest('dialog'))).toBe(true);
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toHaveCount(0);
    await expect(page.getByText(/^The approval was saved: 4 records/)).toBeFocused();
  });

  test('[Q5] a preparer uploads a file and writes a note without a mouse', async ({ page }) => {
    await page.goto('/sign-in');
    await tabTo(page, page.getByRole('button', { name: /^Sign in as Preparer / }), 'the demo button of the preparer');
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { level: 1, name: /^Month, / })).toBeVisible();

    await page.goto('/imports');
    const open = page.getByRole('button', { name: 'Upload purchase records' });
    await tabTo(page, open, 'Upload purchase records');
    await page.keyboard.press('Enter');
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    // Cancelling with Escape gives the focus back to the button, and the dialog opens again.
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(open).toBeFocused();
    await page.keyboard.press('Enter');
    await expect(dialog).toBeVisible();

    await tabTo(page, dialog.getByLabel(/^Month of these records/), 'the month field', 10);
    await page.keyboard.type('2026-12');
    // The file field opens the file chooser of the browser with the keyboard. The test then names the file, as a person would in the chooser.
    await tabTo(page, dialog.locator('input[type=file]'), 'the file field', 10);
    const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.keyboard.press('Space')]);
    const csv = [
      'record_ref,supplier_tin,supplier_name,invoice_number,invoice_date,net_amount,vat_amount',
      'PV-D1,999100001,Sample Paper Supplies (Pvt) Ltd,26DEC_COL_00001,2026-12-05,10000.00,1800.00',
      '',
    ].join('\n');
    await chooser.setFiles({ name: 'december.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
    const send = dialog.getByRole('button', { name: 'Upload', exact: true });
    await tabTo(page, send, 'the Upload button', 10);
    await page.keyboard.press('Enter');
    await expect(dialog.getByRole('status').filter({ hasText: /^Saved december\.csv for December 2026/ })).toBeVisible();
    await expect(dialog.getByText('1 added')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);

    // The new month is on the screen of its records, and a note is written for one of its records.
    await page.goto('/months/2026-12/records');
    const link = page.getByRole('table').getByRole('link', { name: 'PV-D1' });
    await tabTo(page, link, 'the link of PV-D1', 80);
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { level: 1, name: 'Record PV-D1' })).toBeVisible();

    const form = page.getByRole('form', { name: 'Write a note' });
    await tabTo(page, form.getByRole('radio', { name: 'Asked the supplier' }), 'the choice Asked the supplier', 80);
    await page.keyboard.press('Space');
    await tabTo(page, form.getByLabel(/^Comment/), 'the comment', 5);
    await page.keyboard.type('Called the supplier on Monday.');
    await tabTo(page, form.getByRole('button', { name: /^Save/ }), 'the save button', 5);
    await page.keyboard.press('Enter');
    await expect(page.getByText('The note was saved.')).toBeVisible();
    await expect(page.getByText('Called the supplier on Monday.')).toBeVisible();
  });

  test('[Q5] the supplier list, the changed-later list and Not in your records work with the keyboard', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Preparer');
    await page.goto('/months/2026-10/suppliers');
    await expect(page.getByRole('heading', { level: 1, name: 'Suppliers, October 2026' })).toBeVisible();
    const choice = page.getByLabel('Supplier');
    await expect(page.getByRole('link', { name: 'Download all suppliers as CSV' })).toBeVisible();
    await tabTo(page, choice, 'the supplier choice', 40);
    await page.keyboard.press('ArrowDown');
    await expect(page).toHaveURL(/supplier=\d{9}/);
    const download = page.getByRole('link', { name: 'Download this supplier as CSV' });
    await tabTo(page, download, 'the download link', 5);
    const [file] = await Promise.all([page.waitForEvent('download'), page.keyboard.press('Enter')]);
    expect(file.suggestedFilename()).toMatch(/\.csv$/);

    await page.goto('/months/2026-10/changed-later');
    await expect(page.getByRole('heading', { level: 1, name: 'Approved, changed later, October 2026' })).toBeVisible();
    await tabTo(page, page.getByRole('link', { name: /^Back to the month/ }), 'the link back to the month', 40);
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();

    await page.goto('/unrecorded');
    await expect(page.getByRole('heading', { level: 1, name: 'Not in your records' })).toBeVisible();
    await tabTo(page, page.getByLabel('Invoice number'), 'the field Invoice number', 40);
    await page.keyboard.type('26OCT_COL_00190');
    await expect(page.getByRole('cell', { name: '26OCT_COL_00190' })).toBeVisible();
    await context.close();
  });

  test('[Q5] the focus can be seen on every button, link and field that Tab visits', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    const lacking: string[] = [];
    let visited = 0;
    for (const address of ['/months/2026-10', '/months/2026-10/records', '/months/2026-10/suppliers', '/unrecorded', '/imports', '/history']) {
      await page.goto(address);
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
      await page.locator('body').click({ position: { x: 1, y: 1 } });
      for (let i = 0; i < 60; i++) {
        await page.keyboard.press('Tab');
        const stop = await page.evaluate(() => {
          const element = document.activeElement as HTMLElement;
          if (!element || element === document.body) return null;
          const style = getComputedStyle(element);
          const seen = (style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) > 0) || style.boxShadow !== 'none';
          return { name: `${element.tagName} ${(element.getAttribute('aria-label') ?? element.textContent ?? '').trim().slice(0, 40)}`, seen };
        });
        if (!stop) break;
        visited += 1;
        if (!stop.seen) lacking.push(`${address}: ${stop.name}`);
      }
    }
    expect(visited, 'stops visited').toBeGreaterThan(60);
    expect(lacking, 'elements that show no focus').toEqual([]);
    await context.close();
  });
});

test.describe('No result is shown by colour alone [Q5]', () => {
  test('[Q5] every record, every chip and every overview row names its result in words', async ({ browser, baseURL }) => {
    const { page, context } = await visitor(browser, baseURL, 'Approver');
    await openRecords(page, '2026-09');
    const words = /^(Matched|Amount differs|Possible duplicate|Not reported by supplier|Unclear|Approved)/;
    const cells = page.getByRole('table').getByRole('row').filter({ has: page.getByRole('rowheader') });
    const count = await cells.count();
    expect(count).toBeGreaterThan(10);
    for (let i = 0; i < count; i++) {
      const last = cells.nth(i).getByRole('cell').last();
      await expect(last, `row ${i + 1}`).toHaveText(words);
    }
    // The coloured chip carries an icon for the eye and the word for everybody. The icon is hidden from a screen reader.
    await expect(page.getByRole('group', { name: 'Show results' }).getByRole('button', { name: /^Unclear/ })).toBeVisible();
    await expect(page.getByRole('table').locator('svg').first()).toHaveAttribute('aria-hidden', 'true');
    await context.close();
  });
});
