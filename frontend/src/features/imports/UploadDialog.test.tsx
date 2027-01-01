import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { RemovalsProblem } from '../../api/types';
import { FULL_HISTORY } from '../../test/demoFull';
import { forms } from '../../test/formData';
import { renderApp } from '../../test/render';
import { imp, server, signedInHandlers } from '../../test/server';

const problem = (status: number, code: string, title: string, extra: object = {}, headers: Record<string, string> = {}) =>
  HttpResponse.json({ title, status, code, ...extra }, { status, headers: { 'Content-Type': 'application/problem+json', ...headers } });

const csv = new File(['supplier_tin,invoice_number\n'], 'october.csv', { type: 'text/csv' });

/** Handlers that must win over the usual answers of a signed-in server. */
let later: Parameters<typeof server.use> = [];

async function open(button: string, demo = false) {
  server.use(...later, ...signedInHandlers(demo));
  later = [];
  renderApp('/imports');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: button }));
  return { user, dialog: await screen.findByRole('dialog') };
}

async function sendPurchases(user: ReturnType<typeof userEvent.setup>, dialog: HTMLElement, file = csv) {
  await user.clear(within(dialog).getByLabelText(/Month of these records/));
  await user.type(within(dialog).getByLabelText(/Month of these records/), '2026-10');
  await user.upload(within(dialog).getByLabelText(/File of purchase records/), file);
  await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
}

describe('UploadDialog', () => {
  it('[R20] says that the upload is for made-up data and that other visitors see it, in the words of the design', async () => {
    const { dialog } = await open('Upload purchase records');
    expect(within(dialog).getByText('Upload made-up data only. Other visitors can see what you upload.')).toBeVisible();
  });

  it('puts the focus on the title, and gives it back to the button of the same kind when it is closed', async () => {
    const { user, dialog } = await open('Upload purchase records');
    expect(within(dialog).getByRole('heading', { name: 'Upload purchase records' })).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
    await waitFor(() => expect(screen.getByRole('button', { name: 'Upload purchase records' })).toHaveFocus());
  });

  it('gives the focus back to the Imports button when the dialog was opened from a link of the Month screen', async () => {
    server.use(...signedInHandlers());
    renderApp('/imports?upload=supplier');
    const user = userEvent.setup();
    expect(await screen.findByRole('dialog', { name: 'Upload supplier invoices' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Cancel' }));
    await waitFor(() => expect(screen.getByRole('button', { name: 'Upload supplier invoices' })).toHaveFocus());
  });

  it('makes the page behind the dialog inert while it is open, and not afterwards', async () => {
    const { user } = await open('Upload purchase records');
    const page = screen.getByRole('navigation', { name: 'Screens', hidden: true }).closest('body > div');
    expect(page).toHaveAttribute('inert');
    await user.keyboard('{Escape}');
    await waitFor(() => expect(page).not.toHaveAttribute('inert'));
  });

  it('keeps Tab and Shift+Tab inside the dialog', async () => {
    const { user, dialog } = await open('Upload purchase records');
    const monthField = within(dialog).getByLabelText(/Month of these records/);
    const cancel = within(dialog).getByRole('button', { name: 'Cancel' });
    await user.tab({ shift: true });
    expect(cancel).toHaveFocus();
    await user.tab();
    expect(monthField).toHaveFocus();
    cancel.focus();
    await user.tab();
    expect(monthField).toHaveFocus();
    await user.tab({ shift: true });
    expect(cancel).toHaveFocus();
  });

  it('[R2] sends the file to the chosen month and shows what changed', async () => {
    let url = '';
    let contentType = '';
    server.use(http.post('/api/months/:month/purchases', ({ request }) => { url = request.url; contentType = request.headers.get('content-type') ?? ''; return HttpResponse.json(imp({ added: 10, changed: 2 }), { status: 201 }); }));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByText(/Saved october.csv for October 2026/)).toBeVisible();
    expect(new URL(url).pathname).toBe('/api/months/2026-10/purchases');
    expect(new URL(url).searchParams.has('confirmedRemovals')).toBe(false);
    // docs/api.yaml and the controller: one multipart part called "file", with the chosen file
    expect(forms).toHaveLength(1);
    expect(forms[0]).toEqual([['file', expect.objectContaining({ name: 'october.csv' })]]);
    expect(contentType).not.toMatch(/json/i);
    expect(contentType).not.toBe('');
    expect(screen.getByText('10 added')).toBeVisible();
    expect(screen.getByText('2 changed')).toBeVisible();
  });

  it('[R2] keeps the upload button off until a file and a month are chosen', async () => {
    const { user, dialog } = await open('Upload purchase records');
    expect(within(dialog).getByRole('button', { name: 'Upload' })).toBeDisabled();
    await user.upload(within(dialog).getByLabelText(/File of purchase records/), csv);
    await user.clear(within(dialog).getByLabelText(/Month of these records/));
    await user.type(within(dialog).getByLabelText(/Month of these records/), 'October');
    expect(within(dialog).getByRole('button', { name: 'Upload' })).toBeDisabled();
    expect(within(dialog).getByText(/four digits, a dash and two digits/)).toBeVisible();
  });

  it('[R2] asks the preparer to type the number of removals, and sends it only then', async () => {
    const urls: string[] = [];
    server.use(
      http.post('/api/months/:month/purchases', ({ request }) => {
        urls.push(request.url);
        if (!new URL(request.url).searchParams.has('confirmedRemovals')) {
          return problem(409, 'REMOVALS_NOT_CONFIRMED', 'Records would be removed', { removals: 12, examples: ['PV-1001', 'PV-1002'] } satisfies Partial<RemovalsProblem>);
        }
        return HttpResponse.json(imp({ removed: 12 }), { status: 201 });
      }),
    );
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByRole('heading', { name: 'This file removes 12 records' })).toBeVisible();
    expect(screen.getByText('PV-1001')).toBeVisible();
    const go = screen.getByRole('button', { name: 'Remove 12 records and upload' });
    expect(go).toBeDisabled();
    await user.type(screen.getByLabelText(/type the number of records/i), '11');
    expect(go).toBeDisabled();
    await user.clear(screen.getByLabelText(/type the number of records/i));
    await user.type(screen.getByLabelText(/type the number of records/i), '12');
    await user.click(go);
    expect(await screen.findByText('12 removed')).toBeVisible();
    expect(urls).toHaveLength(2);
    expect(new URL(urls[1] ?? '').searchParams.get('confirmedRemovals')).toBe('12');
  });

  it('[R2] sends nothing more when the preparer cancels the removal', async () => {
    let calls = 0;
    server.use(http.post('/api/months/:month/purchases', () => { calls += 1; return problem(409, 'REMOVALS_NOT_CONFIRMED', 'Records would be removed', { removals: 3, examples: [] }); }));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    await user.click(await screen.findByRole('button', { name: 'Cancel, change nothing' }));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(calls).toBe(1);
  });

  it('[R2] says how many good rows are dated in another month', async () => {
    server.use(http.post('/api/months/:month/purchases', () => HttpResponse.json(imp({ outsideMonth: 340 }), { status: 201 })));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByText(/340 good rows are dated in another month than October 2026/)).toBeVisible();
  });

  it('[R1] shows the line and the reason of every rejected row', async () => {
    server.use(
      http.post('/api/months/:month/purchases', () => HttpResponse.json(imp({ rejected: 2 }), { status: 201 })),
      http.get('/api/imports/7/problems', () => HttpResponse.json({ page: 0, size: 20, total: 2, items: [{ place: 'line 14', problem: 'supplier_tin must be 9 digits' }, { place: 'line 20', problem: 'vat is not an amount' }] })),
    );
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByRole('heading', { name: '2 rows rejected' })).toBeVisible();
    expect(await screen.findByText(/line 14/)).toBeVisible();
    expect(screen.getByText(/supplier_tin must be 9 digits/)).toBeVisible();
    expect(screen.getByText(/line 20/)).toBeVisible();
  });

  it('[R4] shows the name and the reason of every rejected supplier file', async () => {
    server.use(
      http.post('/api/supplier-documents', () => HttpResponse.json(imp({ kind: 'SUPPLIER_DOCUMENTS', month: null, fileName: 'docs.zip', rejected: 1, added: 3 }), { status: 201 })),
      http.get('/api/imports/7/problems', () => HttpResponse.json({ page: 0, size: 20, total: 1, items: [{ place: 'october/INV-0031.xml', problem: 'the VAT does not add up' }] })),
    );
    const { user, dialog } = await open('Upload supplier invoices');
    await user.upload(within(dialog).getByLabelText(/File of supplier invoices/), new File(['x'], 'docs.zip', { type: 'application/zip' }));
    await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
    expect(await screen.findByRole('heading', { name: '1 file rejected' })).toBeVisible();
    expect(await screen.findByText(/october\/INV-0031.xml/)).toBeVisible();
    expect(screen.getByText(/the VAT does not add up/)).toBeVisible();
    expect(screen.getByText('3 added')).toBeVisible();
  });

  it.each([
    ['[R2] says that nothing was saved when the file is too large', () => problem(413, 'TOO_LARGE', 'Too large'), /larger than 20 MB. Nothing was saved/],
    ['[R2] says how long to wait when another upload, approval or reset is running', () => problem(503, 'BUSY', 'Busy', {}, { 'Retry-After': '10' }), /The server is busy with another upload, approval or reset.*Nothing was saved. Try again in 10 seconds/],
    ['[R1] shows the reason when the whole file is refused', () => problem(400, 'FILE_REFUSED', 'Refused', { detail: 'The header is missing the column vat.' }), /The header is missing the column vat. Nothing was saved/],
  ])('%s', async (_name, answer, words) => {
    server.use(http.post('/api/months/:month/purchases', answer));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByRole('alert')).toHaveTextContent(words);
    expect(within(dialog).getByRole('button', { name: 'Upload' })).toBeEnabled();
  });

  it.each([
    ['[R19] a full demo gives the advice to reset once in the upload dialog', FULL_HISTORY, `Nothing was saved. ${FULL_HISTORY}`],
    ['[R19] a full demo without a message of the server still gives the advice to reset', undefined, 'Nothing was saved. The demo is full. Reset the demo to go on.'],
  ])('%s', async (_name, detail, words) => {
    server.use(http.post('/api/months/:month/purchases', () => problem(507, 'DEMO_FULL', 'The demo is full', { detail })));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect((await screen.findByRole('alert')).textContent.trim()).toBe(words);
    expect(within(dialog).getByRole('button', { name: 'Upload' })).toBeEnabled();
  });

  it('[R19] offers the sample files in demo mode and uploads the chosen one', async () => {
    let posted = false;
    later = [
      http.get('/api/demo/samples', () => HttpResponse.json([
        { name: 'purchases.csv', description: 'Purchase records for October 2026', bytes: 5000 },
        { name: 'supplier-documents.zip', description: 'Invoices and credit notes', bytes: 9000 },
      ])),
      http.get('/api/demo/samples/:name', () => new HttpResponse('a,b\n', { headers: { 'Content-Type': 'application/octet-stream' } })),
      http.post('/api/months/:month/purchases', () => { posted = true; return HttpResponse.json(imp(), { status: 201 }); }),
    ];
    const { user, dialog } = await open('Upload purchase records', true);
    expect(await within(dialog).findByRole('button', { name: 'Use purchases.csv' })).toBeVisible();
    expect(within(dialog).queryByRole('button', { name: 'Use supplier-documents.zip' })).toBeNull();
    const download = within(dialog).getByRole('link', { name: 'Download purchases.csv' });
    expect(download).toHaveAttribute('href', '/api/demo/samples/purchases.csv');
    expect(download).toHaveAttribute('download', 'purchases.csv');
    expect(within(dialog).queryByRole('link', { name: /supplier-documents.zip/ })).toBeNull();
    await user.click(within(dialog).getByRole('button', { name: 'Use purchases.csv' }));
    expect(await within(dialog).findByText(/Chosen: purchases.csv/)).toBeVisible();
    await user.clear(within(dialog).getByLabelText(/Month of these records/));
    await user.type(within(dialog).getByLabelText(/Month of these records/), '2026-10');
    await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
    await waitFor(() => expect(posted).toBe(true));
  });

  it('[R19] the supplier invoices dialog links the zip and not the CSV', async () => {
    later = [
      http.get('/api/demo/samples', () => HttpResponse.json([
        { name: 'purchases.csv', description: 'Purchase records for October 2026', bytes: 5000 },
        { name: 'supplier-documents.zip', description: 'Invoices and credit notes', bytes: 9000 },
      ])),
    ];
    const { dialog } = await open('Upload supplier invoices', true);
    const download = await within(dialog).findByRole('link', { name: 'Download supplier-documents.zip' });
    expect(download).toHaveAttribute('href', '/api/demo/samples/supplier-documents.zip');
    expect(download).toHaveAttribute('download', 'supplier-documents.zip');
    expect(within(dialog).queryByRole('link', { name: /purchases.csv/ })).toBeNull();
  });

  describe('the month of the sample', () => {
    const sampleHandlers = (onPost: (month: string) => Response) => [
      http.get('/api/demo/samples', () => HttpResponse.json([{ name: 'purchases.csv', description: 'Purchase records for October 2026', bytes: 5000 }])),
      http.get('/api/demo/samples/:name', () => new HttpResponse('a,b\n', { headers: { 'Content-Type': 'application/octet-stream' } })),
      http.post('/api/months/:month/purchases', ({ params }) => onPost(String(params.month))),
    ];

    async function openFromSeptember() {
      server.use(...later, ...signedInHandlers(true));
      later = [];
      renderApp('/months/2026-09');
      const user = userEvent.setup();
      await user.click(within(await screen.findByRole('navigation', { name: 'Screens' })).getByRole('link', { name: 'Imports' }));
      await user.click(await screen.findByRole('button', { name: 'Upload purchase records' }));
      return { user, dialog: await screen.findByRole('dialog') };
    }

    it('[R19] sets the month to October 2026 when purchases.csv is chosen with the sample button, and the visitor can change it', async () => {
      later = sampleHandlers(() => HttpResponse.json(imp(), { status: 201 }));
      const { user, dialog } = await openFromSeptember();
      expect(within(dialog).getByLabelText(/Month of these records/)).toHaveValue('2026-09');
      await user.click(await within(dialog).findByRole('button', { name: 'Use purchases.csv' }));
      expect(await within(dialog).findByText(/Chosen: purchases.csv/)).toBeVisible();
      expect(within(dialog).getByLabelText(/Month of these records/)).toHaveValue('2026-10');
      expect(within(dialog).getByText('The file replaces the records of October 2026.')).toBeVisible();
      await user.clear(within(dialog).getByLabelText(/Month of these records/));
      await user.type(within(dialog).getByLabelText(/Month of these records/), '2026-11');
      expect(within(dialog).getByText('The file replaces the records of November 2026.')).toBeVisible();
    });

    it('[R19] does not change the month for a file from the visitor\'s own computer', async () => {
      later = sampleHandlers(() => HttpResponse.json(imp(), { status: 201 }));
      const { user, dialog } = await openFromSeptember();
      await user.upload(within(dialog).getByLabelText(/File of purchase records/), csv);
      expect(within(dialog).getByLabelText(/Month of these records/)).toHaveValue('2026-09');
    });

    it('[R19] uploads the sample as October 2026, and the menu then shows October 2026', async () => {
      let sent = '';
      // Like the real server: September has 2,000 records that this file does not have, so it asks for a confirmation. October does not.
      later = sampleHandlers((month) => {
        sent = month;
        if (month === '2026-09') return problem(409, 'REMOVALS_NOT_CONFIRMED', 'Records would be removed', { removals: 2000, examples: [] });
        return HttpResponse.json(imp({ added: 12 }), { status: 201 });
      });
      const { user, dialog } = await openFromSeptember();
      await user.click(await within(dialog).findByRole('button', { name: 'Use purchases.csv' }));
      await within(dialog).findByText(/Chosen: purchases.csv/);
      await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
      expect(await screen.findByText('12 added')).toBeVisible();
      expect(sent).toBe('2026-10');
      expect(screen.queryByRole('alert')).toBeNull();
      expect(screen.queryByText(/removes 2,000 records/)).toBeNull();
      await user.click(screen.getByRole('button', { name: 'Close' }));
      expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('October 2026');
    });
  });

  it('[R10] shows the month of an upload of purchase records in the menu afterwards', async () => {
    server.use(http.post('/api/months/:month/purchases', () => HttpResponse.json(imp({ month: '2026-09' }), { status: 201 })));
    const { user, dialog } = await open('Upload purchase records');
    expect(screen.getByRole('combobox', { name: 'Month', hidden: true })).toHaveDisplayValue('October 2026');
    await user.clear(within(dialog).getByLabelText(/Month of these records/));
    await user.type(within(dialog).getByLabelText(/Month of these records/), '2026-09');
    await user.upload(within(dialog).getByLabelText(/File of purchase records/), csv);
    await user.click(within(dialog).getByRole('button', { name: 'Upload' }));
    await screen.findByText(/Saved october.csv for September 2026/);
    await user.click(screen.getByRole('button', { name: 'Close' }));
    expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
  });

  it('writes the counts of the result with thousands separators', async () => {
    server.use(http.post('/api/months/:month/purchases', () => HttpResponse.json(imp({ added: 4821 }), { status: 201 })));
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByText('4,821 added')).toBeVisible();
  });

  it('offers a retry when the reasons cannot be loaded, and gets them on the retry', async () => {
    let fail = true;
    server.use(
      http.post('/api/months/:month/purchases', () => HttpResponse.json(imp({ rejected: 1 }), { status: 201 })),
      http.get('/api/imports/7/problems', () => (fail ? new HttpResponse(null, { status: 500 }) : HttpResponse.json({ page: 0, size: 20, total: 1, items: [{ place: 'line 3', problem: 'vat is not an amount' }] }))),
    );
    const { user, dialog } = await open('Upload purchase records');
    await sendPurchases(user, dialog);
    expect(await screen.findByText(/The reasons could not be loaded/)).toBeVisible();
    fail = false;
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText(/vat is not an amount/)).toBeVisible();
  });

  it('[R19] offers no sample files outside demo mode', async () => {
    const { dialog } = await open('Upload purchase records', false);
    expect(within(dialog).queryByText(/Sample files/)).toBeNull();
  });
});
