import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { RecordPage, RecordRow } from '../../api/types';
import { renderApp } from '../../test/render';
import { emptyOverview, notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const row = (id: number, patch: Partial<RecordRow> = {}): RecordRow => ({
  id,
  recordRef: `PV-${1000 + id}`,
  supplierTin: '999100001',
  supplierName: 'Sample Paper',
  invoiceNumber: `26OCT_COL_${id}`,
  invoiceDate: '2026-10-12',
  net: '10000.00',
  vat: '1800.00',
  vatToClaim: '1800.00',
  result: 'MATCHED',
  reason: 'SAME_NUMBER',
  difference: null,
  message: 'Matched: same number',
  matchedNumber: `26OCT_COL_${id}`,
  approved: false,
  changedInRun: 17,
  latestDecision: null,
  ...patch,
});

const page = (items: RecordRow[], patch: Partial<RecordPage> = {}): RecordPage => ({
  page: 0, size: 50, total: items.length, run: 17, vat: '3240.00', vatToClaim: '3240.00', items, ...patch,
});

const mismatch = row(2, {
  recordRef: 'PV-1006', result: 'AMOUNT_DIFFERS', reason: 'CREDIT_NOTE_NOT_DEDUCTED', difference: 'BOTH', vatToClaim: null,
  message: 'A credit note took Rs 5,000.00 off this invoice. Your record has the full amount.',
});

const suppliers = [{ supplierTin: '999100001', supplierName: 'Sample Paper', records: 2 }];

/** Answers every list request with the page, and keeps the query strings that were sent. */
function serve(answer: (url: URL) => Response | Promise<Response> = () => HttpResponse.json(page([row(1), mismatch]))) {
  const sent: URL[] = [];
  server.use(
    http.get("/api/months/2026-10/suppliers", () => HttpResponse.json(suppliers)),
    http.get("/api/months/2026-10/records", ({ request }) => {
      const url = new URL(request.url);
      sent.push(url);
      return answer(url);
    }),
    ...signedInHandlers(),
  );
  return sent;
}

describe('RecordsScreen', () => {
  it('[R20] shows the honesty line, the month and the run', async () => {
    serve();
    renderApp('/months/2026-10/records');
    expect(await screen.findByRole('heading', { level: 1, name: 'Records, October 2026' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(await screen.findByText('List from run 17')).toBeVisible();
    expect(document.title).toBe('Records, October 2026 - VatMatch');
  });

  it('[R11] shows each record with a result as icon and word, the reason and amounts', async () => {
    serve();
    renderApp('/months/2026-10/records');
    const line = await screen.findByRole('row', { name: /PV-1006/ });
    expect(within(line).getByText('Amount differs')).toBeVisible();
    expect(within(line).getByText('12 Oct 2026')).toBeVisible();
    expect(within(line).getByText(/A credit note took Rs 5,000.00 off/)).toBeVisible();
    expect(line).not.toHaveTextContent(/Differs in/);
    expect(line.querySelector('p')?.textContent).toBe(mismatch.message);
    expect(within(line).getByText('none')).toBeVisible();
    expect(within(line).getByRole('link', { name: 'PV-1006' })).toHaveAttribute('href', '/months/2026-10/records/2');
    expect(screen.getByText(/VAT to claim of the matched records: Rs 3,240.00/)).toBeVisible();
  });

  it('[R11] each result chip says how many records wait, in its name and on screen', async () => {
    serve();
    const counts = { MATCHED: 4412, AMOUNT_DIFFERS: 120, POSSIBLE_DUPLICATE: 41, NOT_REPORTED: 160, UNCLEAR: 88 } as const;
    server.use(
      http.get('/api/months/2026-10/overview', () =>
        HttpResponse.json({ ...emptyOverview('2026-10'), results: Object.entries(counts).map(([result, records]) => ({ result, records, vat: '1.00' })) }),
      ),
    );
    renderApp('/months/2026-10/records');
    const matched = await screen.findByRole('button', { name: 'Matched, 4,412 waiting' });
    expect(matched).toHaveTextContent('Matched 4,412');
    expect(screen.getByRole('button', { name: 'Amount differs, 120 waiting' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Not reported, 160 waiting' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Unclear, 88 waiting' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'All mismatches, 409 waiting' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'All results' })).toBeVisible();
  });

  it('[R11] filters from the address are sent to the server and shown', async () => {
    const sent = serve();
    renderApp('/months/2026-10/records?result=AMOUNT_DIFFERS&difference=NET&approved=false&supplier=999100001&search=pv&sort=vat&page=1');
    await screen.findByText('List from run 17');
    const q = sent[0]?.searchParams ?? new URLSearchParams();
    expect(q.getAll('result')).toEqual(['AMOUNT_DIFFERS']);
    expect(q.get('difference')).toBe('NET');
    expect(q.get('approved')).toBe('false');
    expect(q.get('supplier')).toBe('999100001');
    expect(q.get('search')).toBe('pv');
    expect(q.get('sort')).toBe('vat');
    expect(q.get('page')).toBe('1');
    expect(screen.getByRole('button', { name: /^Amount differs/ })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByLabelText('Search')).toHaveValue('pv');
    expect(screen.getByLabelText('Sort')).toHaveValue('vat');
    expect(screen.getByText(/Only records that differ in net/)).toBeVisible();
  });

  it('[R11] a filter puts itself in the address, starts at page 0, and Back undoes it', async () => {
    serve();
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records?page=2');
    await screen.findByText('List from run 17');
    await user.click(screen.getByRole('button', { name: /^Unclear/ }));
    expect(router.state.location.search).toBe('?result=UNCLEAR');
    await user.selectOptions(screen.getByLabelText('Sort'), 'recordRef');
    expect(router.state.location.search).toBe('?result=UNCLEAR&sort=recordRef');
    await user.click(screen.getByRole('button', { name: /^All mismatches/ }));
    expect(router.state.location.search).toBe('?sort=recordRef&result=AMOUNT_DIFFERS&result=POSSIBLE_DUPLICATE&result=NOT_REPORTED&result=UNCLEAR');
    await router.navigate(-1);
    await waitFor(() => expect(router.state.location.search).toBe('?result=UNCLEAR&sort=recordRef'));
    await waitFor(() => expect(screen.getByRole('button', { name: /^Unclear/ })).toHaveAttribute('aria-pressed', 'true'));
  });

  it('[R11] search and supplier go in the address', async () => {
    serve();
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records');
    await screen.findByText('List from run 17');
    await user.type(screen.getByLabelText('Search'), 'pv-10{Enter}');
    expect(router.state.location.search).toBe('?search=pv-10');
    await user.selectOptions(await screen.findByLabelText('Supplier'), '999100001');
    expect(router.state.location.search).toBe('?search=pv-10&supplier=999100001');
    await router.navigate(-1);
    await waitFor(() => expect(router.state.location.search).toBe('?search=pv-10'));
    await router.navigate(-1);
    await waitFor(() => expect(router.state.location.search).toBe(''));
    await waitFor(() => expect(screen.getByLabelText('Search')).toHaveValue(''));
  });

  it('[R11] an approved record shows the Approved label and the words of the server only', async () => {
    serve(() => HttpResponse.json(page([row(8, { approved: true, recordRef: 'PV-1008' })])));
    renderApp('/months/2026-10/records');
    const line = await screen.findByRole('row', { name: /PV-1008/ });
    expect(within(line).getByText('Approved')).toBeVisible();
    expect(line).not.toHaveTextContent(/was Matched|was a mismatch/);
  });

  it('[R11] a page past the end says so, keeps the page buttons and leads to the last page', async () => {
    serve((url) => HttpResponse.json(url.searchParams.get('page') === '5' ? page([], { total: 120, page: 5 }) : page([row(1)], { total: 120, page: Number(url.searchParams.get('page')) })));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records?page=5');
    expect(await screen.findByText(/past the last page/)).toBeVisible();
    expect(screen.queryByText(/no records in this month yet/)).toBeNull();
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Go to the last page' }));
    expect(router.state.location.search).toBe('?page=2');
    expect(await screen.findByRole('row', { name: /PV-1001/ })).toBeVisible();
  });

  it('[R11] a new page keeps the old rows and says that it loads, and another month does not show them', async () => {
    let release: () => void = () => {};
    const gate = new Promise<void>((resolve) => { release = resolve; });
    serve((url) => (url.searchParams.get('page') === '1' ? gate.then(() => HttpResponse.json(page([row(9)], { total: 120, page: 1 }))) : HttpResponse.json(page([row(1)], { total: 120 }))));
    server.use(
      http.get('/api/months/2026-11/records', () => new Promise<Response>(() => {})),
      http.get('/api/months/2026-11/suppliers', () => HttpResponse.json([])),
      http.get('/api/months/2026-11/overview', () => HttpResponse.json(emptyOverview('2026-11'))),
    );
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records');
    await screen.findByRole('row', { name: /PV-1001/ });
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(await screen.findByText('Loading the records...')).toBeVisible();
    expect(screen.getByRole('row', { name: /PV-1001/ })).toBeVisible();
    release();
    expect(await screen.findByRole('row', { name: /PV-1009/ })).toBeVisible();
    expect(screen.queryByText('Loading the records...')).toBeNull();
    await router.navigate('/months/2026-11/records');
    expect(await screen.findByRole('heading', { name: 'Records, November 2026' })).toBeVisible();
    expect(screen.queryByRole('row', { name: /PV-1009/ })).toBeNull();
    expect(screen.getByText('Loading the records...')).toBeVisible();
  });

  it('drops a supplier, a search and a difference that the contract does not allow', async () => {
    const sent = serve();
    renderApp('/months/2026-10/records?supplier=12ab&search=' + 'x'.repeat(41) + '&difference=NET&result=MATCHED');
    await screen.findByText('List from run 17');
    const q = sent[0]?.searchParams ?? new URLSearchParams();
    expect(q.has('supplier')).toBe(false);
    expect(q.has('search')).toBe(false);
    expect(q.has('difference')).toBe(false);
    expect(q.getAll('result')).toEqual(['MATCHED']);
  });

  it('keeps a good supplier, a 40 character search and a difference of Amount differs', async () => {
    const sent = serve();
    renderApp('/months/2026-10/records?supplier=999100001&search=' + 'x'.repeat(40) + '&difference=NET&result=AMOUNT_DIFFERS');
    await screen.findByText('List from run 17');
    const q = sent[0]?.searchParams ?? new URLSearchParams();
    expect(q.get('supplier')).toBe('999100001');
    expect(q.get('search')).toBe('x'.repeat(40));
    expect(q.get('difference')).toBe('NET');
  });

  it.each(['/months/2026-13/records', '/months/abc/records'])('says that %s does not name a month and asks the server nothing', async (path) => {
    const sent = serve();
    renderApp(path);
    expect(await screen.findByText('This address does not name a month.')).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link', { name: 'Go to the start' })).toHaveAttribute('href', '/');
    expect(screen.queryByRole('button', { name: 'Try again' })).toBeNull();
    expect(sent).toHaveLength(0);
  });

  it('[R11] pages go in the address and the buttons know the first and last page', async () => {
    const sent = serve((url) => HttpResponse.json(page([row(1)], { total: 120, page: Number(url.searchParams.get('page')) })));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records');
    expect(await screen.findByText('Page 1 of 3, 120 records')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Previous page' })).toBeDisabled();
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(router.state.location.search).toBe('?page=1');
    expect(await screen.findByText('Page 2 of 3, 120 records')).toBeVisible();
    expect(sent.at(-1)?.searchParams.get('page')).toBe('1');
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(await screen.findByText('Page 3 of 3, 120 records')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Next page' })).toBeDisabled();
  });

  it('ignores names in the address that the contract does not know', async () => {
    const sent = serve();
    renderApp('/months/2026-10/records?result=BOGUS&sort=evil&page=-4&x=1');
    await screen.findByText('List from run 17');
    expect([...(sent[0]?.searchParams.keys() ?? [])].sort()).toEqual(['page', 'size', 'sort']);
    expect(sent[0]?.searchParams.get('sort')).toBe('-vat');
    expect(sent[0]?.searchParams.get('page')).toBe('0');
  });

  it('shows a loading state', async () => {
    serve(() => new Promise<Response>(() => {}));
    renderApp('/months/2026-10/records');
    expect(await screen.findByText('Loading the records...')).toBeVisible();
  });

  it('does not tell an approver to upload into an empty month', async () => {
    serve(() => HttpResponse.json(page([])));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/months/2026-10/records');
    expect(await screen.findByText(/no records in this month yet. A preparer uploads them/)).toBeVisible();
    expect(screen.queryByText(/Upload purchase records/)).toBeNull();
  });

  it('shows an empty month with the next step', async () => {
    serve(() => HttpResponse.json(page([])));
    renderApp('/months/2026-10/records');
    expect(await screen.findByText(/no records in this month yet/)).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link', { name: 'Imports' })).toBeVisible();
  });

  it('shows an empty result of filters, and clears them', async () => {
    serve((url) => HttpResponse.json(page(url.searchParams.has('search') ? [] : [row(1)])));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records?search=zzz');
    expect(await screen.findByText(/No record fits these filters/)).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Clear filters' }));
    expect(router.state.location.search).toBe('');
    expect(await screen.findByRole('row', { name: /PV-1001/ })).toBeVisible();
  });

  it('shows an error and retries', async () => {
    let calls = 0;
    serve(() => (calls++ === 0 ? unexpected() : HttpResponse.json(page([row(1)]))));
    const user = userEvent.setup();
    renderApp('/months/2026-10/records');
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be loaded');
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('row', { name: /PV-1001/ })).toBeVisible();
  });

  it('leads an expired session to the sign-in screen and back', async () => {
    serve(() => notSignedIn());
    const router = renderApp('/months/2026-10/records?result=UNCLEAR');
    await screen.findByRole('heading', { name: 'Sign in' });
    expect(router.state.location.search).toBe('?next=%2Fmonths%2F2026-10%2Frecords%3Fresult%3DUNCLEAR');
  });

  it('can be used with the keyboard alone', async () => {
    serve();
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records');
    await screen.findByText('List from run 17');
    screen.getByRole('button', { name: /^Unclear/ }).focus();
    await user.keyboard('{Enter}');
    expect(router.state.location.search).toBe('?result=UNCLEAR');
    screen.getByLabelText('Search').focus();
    await user.keyboard('abc{Enter}');
    expect(router.state.location.search).toBe('?result=UNCLEAR&search=abc');
  });
});
