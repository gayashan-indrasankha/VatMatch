import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { HistoryEvent, RecordHistory } from '../../api/types';
import { renderApp } from '../../test/render';
import { notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const event = (id: number, patch: Partial<HistoryEvent> = {}): HistoryEvent => ({
  id, happenedAt: '2026-10-31T10:05:00Z', actor: 'nimal', action: 'PURCHASES_IMPORTED',
  summary: 'nimal imported purchase records.', details: { importId: id, added: 4821, changed: 2, removed: 0, repeated: 3, rejected: 1, creditNotes: 0, results: [{ result: 'MATCHED', records: 4412 }, { result: 'AMOUNT_DIFFERS', records: 120 }] }, ...patch,
});
const events = [event(2, { actor: 'kamala', action: 'APPROVED', summary: 'kamala approved 4412 records.', details: { records: 4412 }, happenedAt: '2026-10-31T12:00:00Z' }), event(1)];
const pageOf = (items: HistoryEvent[], patch: object = {}) => HttpResponse.json({ page: 0, size: 50, total: items.length, items, ...patch });

const removed: RecordHistory = {
  recordRef: 'PV-1006', recordId: null, notes: [],
  changes: [{
    run: 19, kind: 'REMOVED', fileName: 'october-v2.csv', by: 'nimal', at: '2026-11-02T09:00:00Z', after: null,
    before: { supplierTin: '999100001', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12', net: '40000.00', vat: '7200.00', result: 'AMOUNT_DIFFERS', reason: 'CREDIT_NOTE_NOT_DEDUCTED', difference: 'BOTH', matchedNumber: null, netLeft: '35000.00', vatLeft: '6300.00' },
  }],
};

function serve(list: () => Response | Promise<Response> = () => pageOf(events), byRef: (ref: string | null) => Response | Promise<Response> = () => HttpResponse.json(removed)) {
  const asked: (string | null)[] = [];
  server.use(
    http.get('/api/history', list),
    http.get('/api/record-history', ({ request }) => {
      const ref = new URL(request.url).searchParams.get('recordRef');
      asked.push(ref);
      return byRef(ref);
    }),
    ...signedInHandlers(),
  );
  return asked;
}

describe('HistoryScreen', () => {
  it('[R20] shows the honesty line, one h1 and the page title', async () => {
    serve();
    renderApp('/history');
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('History - VatMatch');
  });

  it('[R18] lists who did what and when, newest first, with a word for each action', async () => {
    serve();
    renderApp('/history');
    const table = await screen.findByRole('table', { name: 'History, newest first' });
    const rows = within(table).getAllByRole('row').slice(1);
    expect(rows[0]).toHaveTextContent('31 Oct 2026, 12:00 UTCkamalaApproved. kamala approved 4412 records.');
    expect(rows[1]).toHaveTextContent('31 Oct 2026, 10:05 UTCnimalPurchase records uploaded. nimal imported purchase records.');
  });

  it('[R18] says what to do when nothing has happened yet', async () => {
    serve(() => pageOf([]));
    renderApp('/history');
    expect(await screen.findByText(/Nothing has happened yet/)).toBeVisible();
  });

  it('[R18] shows how many records each import added, changed and rejected, how many credit notes it added, and the results', async () => {
    serve(() => pageOf([event(1, { action: 'DOCUMENTS_IMPORTED', details: { importId: 1, added: 7, creditNotes: 2, results: [{ result: 'UNCLEAR', records: 5 }] } }), events[1] as HistoryEvent]));
    renderApp('/history');
    const rows = within(await screen.findByRole('table', { name: 'History, newest first' })).getAllByRole('row').slice(1);
    expect(rows[0]).toHaveTextContent('7 added.Credit notes added: 2.Records waiting for each result, all months: Unclear 5.');
    expect(rows[1]).toHaveTextContent('4,821 added, 2 changed, 0 removed, 3 already known, 1 rejected.');
    expect(rows[1]).toHaveTextContent('Matched 4,412, Amount differs 120');
  });

  it('[R18] does not tell an approver to upload when nothing has happened', async () => {
    serve(() => pageOf([]));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/history');
    expect(await screen.findByText(/A preparer has to upload the files first/)).toBeVisible();
    expect(screen.queryByText(/Upload purchase records on the Imports screen/)).toBeNull();
  });

  it('[R22] sends a reference with special characters unchanged, so that the server finds the exact one', async () => {
    const asked = serve();
    renderApp('/history?ref=' + encodeURIComponent('A+B&C#1'));
    await screen.findByText(/This record was removed/);
    expect(asked).toEqual(['A+B&C#1']);
  });

  it('[R22] passes a reference of more than 40 characters on unchanged and shows the refusal', async () => {
    const long = 'X'.repeat(41);
    const asked = serve(undefined, () => HttpResponse.json({ title: 'Bad request', status: 400, code: 'BAD_REQUEST' }, { status: 400, headers: { 'Content-Type': 'application/problem+json' } }));
    renderApp('/history?ref=' + long);
    expect(await screen.findByText(/A reference has at most 40 characters/)).toBeVisible();
    expect(asked).toEqual([long]);
  });

  it('[R18] offers a retry when the history cannot be loaded', async () => {
    let calls = 0;
    serve(() => (++calls === 1 ? unexpected() : pageOf(events)));
    renderApp('/history');
    expect(await screen.findByRole('alert')).toHaveTextContent('The history could not be loaded. Nothing was changed.');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('table', { name: 'History, newest first' })).toBeVisible();
  });

  it('[R18] leads to the sign-in screen and back when the session has ended', async () => {
    serve(notSignedIn);
    const router = renderApp('/history?page=1');
    await waitFor(() => expect(router.state.location.pathname).toBe('/sign-in'));
    expect(router.state.location.search).toBe('?next=%2Fhistory%3Fpage%3D1');
  });

  it('[R18] says that a page past the last one is past the end, and leads to the last page', async () => {
    serve(() => HttpResponse.json({ page: 5, size: 50, total: 120, items: [] }));
    const router = renderApp('/history?page=5');
    expect(await screen.findByText(/This page is past the last page. There are 120 events, on 3 pages./)).toBeVisible();
    await userEvent.setup().click(screen.getByRole('button', { name: 'Go to the last page' }));
    expect(router.state.location.search).toBe('?page=2');
  });

  it('[R22] shows the earlier versions of a record that was removed when its reference is searched', async () => {
    const asked = serve();
    const router = renderApp('/history');
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Record reference'), 'PV-1006');
    await user.click(screen.getByRole('button', { name: 'Search the record' }));
    expect(router.state.location.search).toBe('?ref=PV-1006');
    expect(await screen.findByText(/This record was removed by a later upload/)).toBeVisible();
    expect(screen.getByText('Run 19: Removed from your records')).toBeVisible();
    expect(screen.getByText(/Last version before it was removed: net Rs 40,000.00, VAT Rs 7,200.00, invoice 26OCT_COL_00140/)).toBeVisible();
    expect(screen.getByText('october-v2.csv, uploaded by nimal, 2 Nov 2026, 09:00 UTC')).toBeVisible();
    expect(asked).toEqual(['PV-1006']);
  });

  it('[R22] opens the search from the address, so that a link or a reload shows the same', async () => {
    serve();
    renderApp('/history?ref=PV-1006');
    expect(await screen.findByLabelText('Record reference')).toHaveValue('PV-1006');
    expect(await screen.findByText(/This record was removed by a later upload/)).toBeVisible();
  });

  it('[R22] says that nothing is known about a reference, and that it must be the whole reference', async () => {
    serve(undefined, () => HttpResponse.json({ title: 'Not found', status: 404, code: 'NOT_FOUND' }, { status: 404, headers: { 'Content-Type': 'application/problem+json' } }));
    renderApp('/history?ref=PV-9');
    expect(await screen.findByText(/Nothing is known about a record with the reference PV-9. Write the whole reference/)).toBeVisible();
    expect(screen.getByRole('table', { name: 'History, newest first' })).toBeVisible();
  });

  it('[R22] says what changed when only the supplier TIN changed, and when the supplier invoice was switched', async () => {
    const v = (patch: object = {}) => ({ ...removed.changes[0]?.before, result: 'MATCHED', reason: 'SAME_NUMBER', difference: null, ...patch });
    const change = (run: number, kind: string, before: object, after: object) => ({ run, kind, before, after, fileName: `f${run}.csv`, by: 'nimal', at: '2026-11-02T09:00:00Z' });
    serve(undefined, () => HttpResponse.json({
      recordRef: 'PV-7', recordId: 7, notes: [], changes: [
        change(20, 'VALUES_CHANGED', v({ result: 'AMOUNT_DIFFERS', difference: 'NET', reason: 'AMOUNTS_DIFFER' }), v({ result: 'AMOUNT_DIFFERS', difference: 'BOTH', reason: 'AMOUNTS_DIFFER', supplierTin: '999100002' })),
        change(21, 'RESULT_CHANGED', v({ matchedNumber: 'INV-1' }), v({ matchedNumber: 'INV-2', netLeft: '100.00' })),
      ],
    }));
    renderApp('/history?ref=PV-7');
    expect(await screen.findByText('Supplier TIN 999100001 became 999100002')).toBeVisible();
    expect(screen.getByText('Difference in net became net and VAT')).toBeVisible();
    expect(screen.getByText("Supplier's invoice INV-1 became INV-2")).toBeVisible();
    expect(screen.getByText("Net left on the supplier's invoice Rs 35,000.00 became Rs 100.00")).toBeVisible();
  });

  it('[R22] clears the search', async () => {
    serve();
    const router = renderApp('/history?ref=PV-1006');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Clear the search' }));
    expect(router.state.location.search).toBe('');
    expect(screen.queryByRole('heading', { name: 'Record PV-1006' })).toBeNull();
  });

  it('[R22] a written note links to the search for its record reference', async () => {
    const note = event(3, { action: 'NOTE_WRITTEN', actor: 'nimal', summary: 'nimal wrote a note about PV-1006.', details: { recordRef: 'PV-1006', decision: 'ASKED_SUPPLIER' } });
    serve(() => pageOf([note, event(1)]));
    const user = userEvent.setup();
    const router = renderApp('/history');
    const link = await screen.findByRole('link', { name: 'Search for record PV-1006' });
    expect(link).toHaveAttribute('href', '/history?ref=PV-1006');
    expect(screen.getAllByRole('link', { name: /^Search for record/ })).toHaveLength(1);
    await user.click(link);
    expect(router.state.location.search).toBe('?ref=PV-1006');
    expect(await screen.findByRole('heading', { name: 'Record PV-1006' })).toBeVisible();
  });
});
