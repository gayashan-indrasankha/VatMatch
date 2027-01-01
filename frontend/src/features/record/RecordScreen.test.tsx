import { render, screen, waitFor, within } from '@testing-library/react';
import { HttpResponse, http } from 'msw';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import type { Invoice, RecordDetail, RecordRow } from '../../api/types';
import { renderApp } from '../../test/render';
import { notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { Sign, type Comparison } from '../../ui/icons';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const creditNote = { supplierTin: '999100001', supplierName: 'Sample Paper', number: '26OCT_COLCN_00003', invoiceNumber: '26OCT_COL_00140', issueDate: '2026-10-20', net: '-5000.00', vat: '-900.00' };
const invoice: Invoice = {
  id: 9, supplierTin: '999100001', supplierName: 'Sample Paper', number: '26OCT_COL_00140', issueDate: '2026-10-12',
  net: '40000.00', vat: '7200.00', netLeft: '35000.00', vatLeft: '6300.00', creditNotes: [creditNote],
};
const row: RecordRow = {
  id: 2, recordRef: 'PV-1006', supplierTin: '999100001', supplierName: 'Sample Paper', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12',
  net: '40000.00', vat: '7200.00', vatToClaim: null, result: 'AMOUNT_DIFFERS', reason: 'CREDIT_NOTE_NOT_DEDUCTED', difference: 'BOTH',
  message: 'A credit note took Rs 5,000.00 off this invoice. Your record has the full amount.', matchedNumber: '26OCT_COL_00140', approved: false,
  changedInRun: 18, latestDecision: null,
};
const detail = (patch: Partial<RecordDetail> = {}): RecordDetail => ({
  run: 18, record: row, invoice, couldBe: [], couldBeCount: 0, usedBy: null, approval: null, notes: [], changes: [], ...patch,
});
const version = (patch: object = {}) => ({
  supplierTin: '999100001', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12', net: '40000.00', vat: '7200.00', result: 'MATCHED' as const,
  reason: 'SAME_NUMBER' as const, difference: null, matchedNumber: '26OCT_COL_00140', netLeft: '40000.00', vatLeft: '7200.00', ...patch,
});

function serve(answer: () => Response | Promise<Response>) {
  server.use(http.get('/api/records/2', answer), ...signedInHandlers());
}

/** The signs of the four lines, read from the drawings, because they are hidden from a screen reader. */
async function signs() {
  const table = await screen.findByRole('table', { name: "Your record and the supplier's invoice" });
  const drawings = (['same', 'accepted', 'different', 'nothing'] as Comparison[]).map((of): [string, Comparison] => {
    const { container, unmount } = render(<Sign of={of} />);
    const drawing = container.querySelector('svg')?.innerHTML ?? '';
    unmount();
    return [drawing, of];
  });
  return ['Invoice number', 'Date', 'Net', 'VAT'].map((name) => {
    const row = within(table).getByRole('rowheader', { name }).closest('tr');
    return new Map(drawings).get(row?.querySelector('svg')?.innerHTML ?? '');
  });
}
const plain: Invoice = { ...invoice, netLeft: '40000.00', vatLeft: '7200.00', creditNotes: [] };

describe('RecordScreen', () => {
  it.each<[string, Partial<RecordRow>, Invoice | null, Partial<RecordDetail>, Comparison[]]>([
    ['both amounts differ', {}, invoice, {}, ['same', 'same', 'different', 'different']],
    ['a short number fits although the amounts differ', { invoiceNumber: '140' }, invoice, {}, ['accepted', 'same', 'different', 'different']],
    ['only the VAT differs, and the net amount is 50 cents away', { difference: 'VAT', reason: 'AMOUNTS_DIFFER', net: '40000.50', vat: '7300.00' }, plain, {}, ['same', 'same', 'accepted', 'different']],
    ['only the net amount differs', { difference: 'NET', reason: 'AMOUNTS_DIFFER', net: '41000.00' }, plain, {}, ['same', 'same', 'different', 'same']],
    ['nothing is left on the invoice, which always differs', { difference: 'BOTH', net: '0.50', vat: '0.09' }, { ...invoice, netLeft: '0.00', vatLeft: '0.00' }, {}, ['same', 'same', 'different', 'different']],
    ['a duplicate with another date and amounts that agree', { result: 'POSSIBLE_DUPLICATE', reason: 'INVOICE_ALREADY_USED', difference: null, invoiceDate: '2026-10-13', vat: '7199.00' }, plain, {}, ['same', 'nothing', 'same', 'accepted']],
    ['a duplicate with another amount', { result: 'POSSIBLE_DUPLICATE', reason: 'INVOICE_ALREADY_USED', difference: null, net: '30000.00' }, plain, {}, ['same', 'same', 'different', 'same']],
    ['a matched record with a short number', { result: 'MATCHED', reason: 'SHORT_NUMBER', difference: null, invoiceNumber: '140' }, plain, {}, ['accepted', 'same', 'same', 'same']],
    ['an approved record whose invoice got a credit note later', { result: 'MATCHED', reason: 'SAME_NUMBER', difference: null, approved: true }, invoice, { approval: { approvedBy: 'kamala', approvedAt: '2026-10-31T11:00:00+05:30', net: '40000.00', vat: '7200.00', changedLater: true } }, ['same', 'same', 'different', 'different']],
    ['an approved record of a few cents whose invoice has nothing left', { result: 'MATCHED', reason: 'SAME_NUMBER', difference: null, approved: true, net: '0.90', vat: '0.16' }, { ...invoice, netLeft: '0.00', vatLeft: '0.00' }, {}, ['same', 'same', 'different', 'different']],
    ['no invoice', { result: 'NOT_REPORTED', reason: 'NOTHING_FOUND', difference: null }, null, {}, ['nothing', 'nothing', 'nothing', 'nothing']],
  ])('[R11] puts the sign of the matching rules between the two sides: %s', async (_, patch, theirs, rest, wanted) => {
    serve(() => HttpResponse.json(detail({ record: { ...row, ...patch }, invoice: theirs, ...rest })));
    renderApp('/months/2026-10/records/2');
    expect(await signs()).toEqual(wanted);
  });


  it('[R20] shows the honesty line, one h1 with the reference and the page title', async () => {
    serve(() => HttpResponse.json(detail()));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByRole('heading', { level: 1, name: 'Record PV-1006' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('Record PV-1006 - VatMatch');
    expect(screen.getByRole('link', { name: 'Back to the records of October 2026' })).toHaveAttribute('href', '/months/2026-10/records');
  });

  it('[R11] puts both sides next to each other and says how the credit note changed the supplier side', async () => {
    serve(() => HttpResponse.json(detail()));
    renderApp('/months/2026-10/records/2');
    const table = await screen.findByRole('table', { name: "Your record and the supplier's invoice" });
    const vat = within(table).getByRole('row', { name: /^VAT/ });
    expect(within(vat).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['Rs 7,200.00', 'Rs 6,300.00 (7,200.00 less 900.00)']);
    const net = within(table).getByRole('row', { name: /^Net/ });
    expect(within(net).getAllByRole('cell')[1]).toHaveTextContent('Rs 35,000.00 (40,000.00 less 5,000.00)');
    expect(screen.getByText('Amount differs')).toBeVisible();
    expect(screen.getByText(/A credit note took Rs 5,000.00 off this invoice/)).toBeVisible();
    expect(screen.getByText(/26OCT_COLCN_00003, 20 Oct 2026: net -Rs 5,000.00, VAT -Rs 900.00/)).toBeVisible();
  });

  it('[R11] says that there is no VAT to claim for a mismatch, and does not call the company VAT the VAT to claim', async () => {
    serve(() => HttpResponse.json(detail()));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText(/There is no VAT to claim for this record/)).toBeVisible();
    expect(screen.queryByText(/VAT to claim: Rs 7,200.00/)).toBeNull();
  });

  it('[R11] shows the VAT to claim of a matched record as the supplier VAT, which differs from the company VAT', async () => {
    const matched: RecordRow = { ...row, result: 'MATCHED', reason: 'SAME_NUMBER', difference: null, vat: '1800.00', vatToClaim: '1799.00', message: 'Matched: same number' };
    serve(() => HttpResponse.json(detail({ record: matched, invoice: { ...invoice, vat: '1799.00', vatLeft: '1799.00', net: '10000.00', netLeft: '10000.00', creditNotes: [] } })));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText(/VAT to claim: Rs 1,799.00. This is the supplier's VAT, not yours./)).toBeVisible();
  });

  it('[R11] marks the figures that are not the same when a number has one slip, and leaves both numbers whole', async () => {
    const slipped: RecordRow = { ...row, invoiceNumber: '26OCT_COL_00113', result: 'MATCHED', reason: 'MISTYPED_NUMBER', difference: null, message: 'Your number is one slip away from 26OCT_COL_00131.' };
    serve(() => HttpResponse.json(detail({ record: slipped, invoice: { ...invoice, number: '26OCT_COL_00131', netLeft: '40000.00', vatLeft: '7200.00', creditNotes: [] } })));
    renderApp('/months/2026-10/records/2');
    const table = await screen.findByRole('table', { name: "Your record and the supplier's invoice" });
    const number = within(table).getByRole('row', { name: /^Invoice number/ });
    expect(within(number).getAllByRole('cell').map((cell) => cell.textContent)).toEqual(['26OCT_COL_00113', '26OCT_COL_00131']);
    expect(within(number).getAllByRole('mark').map((mark) => mark.textContent)).toEqual(['13', '31']);
    expect(within(table).getAllByRole('mark')).toHaveLength(2);
  });

  it.each([
    ['26oct-col-00113', '26OCT_COL_00131', ['13', '31']],
    ['26OCT_COL_113', '26OCT_COL_00131', ['13', '31']],
    ['26OCT_CL_00131', '26OCT_COL_00131', ['O']],
    ['26OCT_COL_00191', '26OCT_COL_00131', ['9', '3']],
  ])('[R11] marks only the slip, and not what the rules ignore: %s', async (ours, theirs, marks) => {
    const slipped: RecordRow = { ...row, invoiceNumber: ours, result: 'MATCHED', reason: 'MISTYPED_NUMBER', difference: null };
    serve(() => HttpResponse.json(detail({ record: slipped, invoice: { ...plain, number: theirs } })));
    renderApp('/months/2026-10/records/2');
    const number = (await screen.findByRole('rowheader', { name: 'Invoice number' })).closest('tr') as HTMLElement;
    expect(within(number).getAllByRole('cell').map((cell) => cell.textContent)).toEqual([ours, theirs]);
    expect(within(number).getAllByRole('mark').map((mark) => mark.textContent)).toEqual(marks);
  });

  it.each<[string, string[]]>([['26OCT_COL_00113', ['13', '31']], ['131', []]])('[R11] marks a slip of a duplicate, and nothing in a short number: %s', async (ours, marks) => {
    const duplicate: RecordRow = { ...row, invoiceNumber: ours, result: 'POSSIBLE_DUPLICATE', reason: 'INVOICE_ALREADY_USED', difference: null };
    serve(() => HttpResponse.json(detail({ record: duplicate, invoice: { ...plain, number: '26OCT_COL_00131' } })));
    renderApp('/months/2026-10/records/2');
    const number = (await screen.findByRole('rowheader', { name: 'Invoice number' })).closest('tr') as HTMLElement;
    expect(within(number).queryAllByRole('mark').map((mark) => mark.textContent)).toEqual(marks);
  });

  it('[R8] says how many invoices an unclear record could be, and that nothing is chosen', async () => {
    const unclear: RecordRow = { ...row, result: 'UNCLEAR', reason: 'SEVERAL_INVOICES_FIT', difference: null, message: 'Several invoices fit.' };
    const others = [1, 2].map((n): Invoice => ({ ...invoice, id: 20 + n, number: `INV-${n}`, creditNotes: [] }));
    serve(() => HttpResponse.json(detail({ record: unclear, invoice: null, couldBe: others, couldBeCount: 35 })));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText(/2 of 35 invoices are shown/)).toBeVisible();
    expect(screen.getByRole('rowheader', { name: 'INV-2' })).toBeVisible();
    expect(screen.getAllByText('No invoice').length).toBeGreaterThan(0);
  });

  it('[R22] shows the earlier versions with the file, the person and the time', async () => {
    serve(() => HttpResponse.json(detail({ changes: [{
      run: 18, kind: 'RESULT_CHANGED', before: version(), after: version({ result: 'AMOUNT_DIFFERS', difference: 'BOTH', vatLeft: '6300.00' }),
      fileName: 'credit-notes.zip', by: 'nimal', at: '2026-10-31T10:05:00Z',
    }] })));
    renderApp('/months/2026-10/records/2');
    const heading = await screen.findByRole('heading', { name: 'Earlier versions' });
    const list = heading.parentElement as HTMLElement;
    expect(within(list).getByText('Run 18: The result changed')).toBeVisible();
    expect(within(list).getAllByText(/Matched|Amount differs/).length).toBeGreaterThanOrEqual(2);
    expect(within(list).getByText(/VAT left on the supplier's invoice Rs 7,200.00 became Rs 6,300.00/)).toBeVisible();
    expect(within(list).getByText('credit-notes.zip, uploaded by nimal, 31 Oct 2026, 10:05 UTC')).toBeVisible();
  });

  it('[R22] says that nothing changed the record when there are no earlier versions, and shows notes and the approval', async () => {
    serve(() => HttpResponse.json(detail({
      record: { ...row, approved: true },
      approval: { approvedBy: 'kamala', approvedAt: '2026-10-31T11:00:00+05:30', net: '40000.00', vat: '6300.00', changedLater: true },
      notes: [{ decision: 'ASKED_SUPPLIER', note: null, writtenBy: 'nimal', writtenAt: '2026-10-31T10:30:00Z', resultChangedSince: true }],
    })));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText('No upload has changed this record since it was first added.')).toBeVisible();
    expect(screen.getByText('Asked the supplier', { selector: 'p' })).toBeVisible();
    expect(screen.getByText(/The result has changed since this note was written/)).toBeVisible();
    expect(screen.getByText(/Approved by kamala, 31 Oct 2026, 05:30 UTC. Saved: net Rs 40,000.00, VAT to claim Rs 6,300.00/)).toBeVisible();
    expect(screen.getByText(/This record changed after it was approved/)).toBeVisible();
  });

  it('[R11] says that a record does not exist and leads to the history', async () => {
    serve(() => HttpResponse.json({ title: 'Not found', status: 404, code: 'NOT_FOUND' }, { status: 404, headers: { 'Content-Type': 'application/problem+json' } }));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText(/This record does not exist, or it was removed/)).toBeVisible();
    expect(screen.getAllByRole('link', { name: 'History' }).map((a) => a.getAttribute('href'))).toEqual(['/history', '/history']);
  });

  it('[R11] offers a retry when the record cannot be loaded', async () => {
    let calls = 0;
    serve(() => (++calls === 1 ? unexpected() : HttpResponse.json(detail())));
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByRole('alert')).toHaveTextContent('The record could not be loaded. Nothing was changed.');
    await userEvent.setup().click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('heading', { name: 'Record PV-1006' })).toBeVisible();
  });

  it('[R11] leads to the sign-in screen and back when the session has ended', async () => {
    serve(notSignedIn);
    const router = renderApp('/months/2026-10/records/2');
    await waitFor(() => expect(router.state.location.pathname).toBe('/sign-in'));
    expect(router.state.location.search).toBe('?next=%2Fmonths%2F2026-10%2Frecords%2F2');
  });

  it('[R11] does not ask the server for an address that is not a record', async () => {
    server.use(...signedInHandlers());
    renderApp('/months/2026-10/records/abc');
    expect(await screen.findByRole('heading', { name: 'Not a record' })).toBeVisible();
  });
});
