import { cleanup, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { Overview } from '../../api/types';
import { renderApp } from '../../test/render';
import { notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

export const overview: Overview = {
  month: '2026-10',
  run: 17,
  waitingForApproval: { records: 4412, vat: '31204118.20' },
  approved: { records: 0, vat: '0.00' },
  mismatches: { records: 409, vat: '2118340.75' },
  results: [
    { result: 'MATCHED', records: 0, vat: '0.00' },
    { result: 'AMOUNT_DIFFERS', records: 120, vat: '812400.10' },
    { result: 'POSSIBLE_DUPLICATE', records: 41, vat: '219300.00' },
    { result: 'NOT_REPORTED', records: 160, vat: '861940.65' },
    { result: 'UNCLEAR', records: 88, vat: '224700.00' },
  ],
  amountDiffers: { net: 14, vat: 9, both: 97 },
  changedLater: 0,
  unrecordedInvoices: { invoices: 38, vat: '120000.00' },
  waitingCreditNotes: 2,
  latestUploads: [
    { id: 1, kind: 'PURCHASES', month: '2026-10', fileName: 'october.csv', run: 17, added: 4821, changed: 0, removed: 0, repeated: 0, rejected: 3, outsideMonth: 0, importedBy: 'nimal', importedAt: '2026-10-31T10:00:00Z' },
  ],
};

function serve(body: () => Response | Promise<Response>) {
  server.use(http.get("/api/months/2026-10/overview", body), ...signedInHandlers());
}

describe('MonthScreen', () => {
  it('[R20] shows the honesty line, the month and the run', async () => {
    serve(() => HttpResponse.json(overview));
    renderApp('/months/2026-10');
    expect(await screen.findByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(await screen.findByText('List from run 17')).toBeVisible();
    expect(document.title).toBe('Month, October 2026 - VatMatch');
  });

  it('[R10] shows records and VAT of each group', async () => {
    serve(() => HttpResponse.json(overview));
    renderApp('/months/2026-10');
    const waiting = (await screen.findByRole('row', { name: /Waiting for approval/ }));
    expect(within(waiting).getByText('Rs 31,204,118.20')).toBeVisible();
    expect(within(waiting).getByRole('link', { name: /4,412/ })).toBeVisible();
    const unclear = screen.getByRole('row', { name: /Unclear/ });
    expect(within(unclear).getByText('Rs 224,700.00')).toBeVisible();
    expect(screen.getByText(/Approved, changed later: 0/)).toBeVisible();
  });

  it('[R10] every number links to the records behind it, with the full address', async () => {
    serve(() => HttpResponse.json(overview));
    renderApp('/months/2026-10');
    await screen.findByRole('row', { name: /Waiting for approval/ });
    const base = '/months/2026-10/records?';
    const rowLink = (row: RegExp) => within(screen.getByRole('row', { name: row })).getByRole('link', { name: / records$/ }).getAttribute('href');
    expect(rowLink(/Waiting for approval/)).toBe(base + 'result=MATCHED&approved=false');
    expect(rowLink(/^Approved/)).toBe(base + 'approved=true');
    expect(rowLink(/In mismatches/)).toBe(base + 'result=AMOUNT_DIFFERS&result=POSSIBLE_DUPLICATE&result=NOT_REPORTED&result=UNCLEAR&approved=false');
    const results: [RegExp, string][] = [
      [/^Amount differs/, 'AMOUNT_DIFFERS'],
      [/^Possible duplicate/, 'POSSIBLE_DUPLICATE'],
      [/^Not reported by supplier/, 'NOT_REPORTED'],
      [/^Unclear/, 'UNCLEAR'],
    ];
    for (const [name, result] of results) {
      const row = screen.getByRole('row', { name });
      expect(within(row).getByRole('link', { name: / records$/ }).getAttribute('href')).toBe(base + 'result=' + result + '&approved=false');
    }
    const kind = (name: RegExp) => screen.getByRole('link', { name }).getAttribute('href');
    expect(kind(/^net 14$/)).toBe(base + 'result=AMOUNT_DIFFERS&approved=false&difference=NET');
    expect(kind(/^VAT 9$/)).toBe(base + 'result=AMOUNT_DIFFERS&approved=false&difference=VAT');
    expect(kind(/^both 97$/)).toBe(base + 'result=AMOUNT_DIFFERS&approved=false&difference=BOTH');
    expect(kind(/Approved, changed later: 0/)).toBe('/months/2026-10/changed-later');
    expect(kind(/Not in your records: 38 invoices/)).toBe('/unrecorded');
    expect(kind(/Credit notes waiting: 2/)).toBe('/unrecorded#credit-notes');
    expect(kind(/october.csv/)).toBe('/imports');
  });

  it('says that an address does not name a month and asks the server nothing', async () => {
    let asked = 0;
    serve(() => { asked++; return HttpResponse.json(overview); });
    renderApp('/months/2026-00');
    expect(await screen.findByText('This address does not name a month.')).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link', { name: 'Go to the start' })).toHaveAttribute('href', '/');
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull();
    expect(screen.queryByRole('option', { name: /2026-00/ })).toBeNull();
    expect(asked).toBe(0);
  });

  it('opens the records with the keyboard', async () => {
    serve(() => HttpResponse.json(overview));
    server.use(http.get('/api/months/2026-10/records', () => HttpResponse.json({ page: 0, size: 50, total: 0, run: 17, vat: '0.00', vatToClaim: '0.00', items: [] })), http.get('/api/months/2026-10/suppliers', () => HttpResponse.json([])));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10');
    const link = await screen.findByRole('link', { name: /4,412/ });
    link.focus();
    await user.keyboard('{Enter}');
    expect(router.state.location.pathname).toBe('/months/2026-10/records');
  });

  it('[R2] gives a preparer links that open the upload dialogs of this month, and an approver none', async () => {
    serve(() => HttpResponse.json(overview));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10');
    await user.click(await screen.findByRole('link', { name: 'Upload purchase records' }));
    expect(router.state.location.pathname).toBe('/imports');
    const dialog = await screen.findByRole('dialog', { name: 'Upload purchase records' });
    expect(within(dialog).getByLabelText(/Month of these records/)).toHaveValue('2026-10');
  });

  it('[R2] opens the dialog of the supplier invoices from its link', async () => {
    serve(() => HttpResponse.json(overview));
    const user = userEvent.setup();
    renderApp('/months/2026-10');
    await user.click(await screen.findByRole('link', { name: 'Upload supplier invoices' }));
    expect(await screen.findByRole('dialog', { name: 'Upload supplier invoices' })).toBeVisible();
  });

  it('[R2] shows an approver no upload links', async () => {
    serve(() => HttpResponse.json(overview));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/months/2026-10');
    await screen.findByText('List from run 17');
    expect(screen.queryByRole('link', { name: /Upload/ })).toBeNull();
  });

  it('[R13] leads an approver to the matched records that wait, and offers a preparer no approval', async () => {
    serve(() => HttpResponse.json(overview));
    const preparer = renderApp('/months/2026-10');
    await screen.findByText('List from run 17');
    expect(screen.queryByRole('link', { name: 'Check and approve' })).toBeNull();
    preparer.dispose();
    cleanup();
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/months/2026-10');
    expect(await screen.findByRole('link', { name: 'Check and approve' })).toHaveAttribute('href', '/months/2026-10/records?result=MATCHED&approved=false');
  });

  it('shows a loading state', async () => {
    serve(() => new Promise<Response>(() => {}));
    renderApp('/months/2026-10');
    expect(await screen.findByText('Loading the month...')).toBeVisible();
  });

  it('does not tell an approver to upload into an empty month', async () => {
    serve(() => HttpResponse.json({ ...overview, waitingForApproval: { records: 0, vat: '0.00' }, mismatches: { records: 0, vat: '0.00' } }));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/months/2026-10');
    expect(await screen.findByText(/no records in this month yet. A preparer uploads them/)).toBeVisible();
    expect(screen.queryByText(/Upload purchase records/)).toBeNull();
  });

  it('shows an empty month with the next step', async () => {
    serve(() => HttpResponse.json({ ...overview, waitingForApproval: { records: 0, vat: '0.00' }, mismatches: { records: 0, vat: '0.00' } }));
    renderApp('/months/2026-10');
    expect(await screen.findByText(/no records in this month yet/)).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link', { name: 'Imports' })).toBeVisible();
  });

  it('shows an error and retries', async () => {
    let calls = 0;
    serve(() => (calls++ === 0 ? unexpected() : HttpResponse.json(overview)));
    const user = userEvent.setup();
    renderApp('/months/2026-10');
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be loaded');
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText('List from run 17')).toBeVisible();
  });

  it('leads an expired session to the sign-in screen and back', async () => {
    serve(() => notSignedIn());
    const router = renderApp('/months/2026-10');
    await screen.findByRole('heading', { name: 'Sign in' });
    expect(router.state.location.pathname).toBe('/sign-in');
    expect(router.state.location.search).toBe('?next=%2Fmonths%2F2026-10');
  });
});
