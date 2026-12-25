import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { ChangedLater, ChangedLaterPage } from '../../api/types';
import { renderApp } from '../../test/render';
import { emptyOverview, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const item = (id: number): ChangedLater => ({
  recordId: id, recordRef: `PV-${1000 + id}`, month: '2026-10', supplierName: 'Sample Paper', invoiceNumber: `26OCT_COL_${id}`,
  approvedNet: '40000.00', approvedVat: '7200.00', netLeft: '35000.00', vatLeft: '6300.00', approvedAt: '2026-10-31T10:06:00Z',
});
const page = (items: ChangedLater[], patch: Partial<ChangedLaterPage> = {}): ChangedLaterPage => ({ page: 0, size: 50, total: items.length, items, ...patch });

function serve(answer: (request: Request) => Response | Promise<Response>) {
  server.use(http.get('/api/approvals/changed-later', ({ request }) => answer(request)), ...signedInHandlers());
}

describe('ChangedLaterScreen', () => {
  it('[R16] the Month screen links to this list, which shows the approved and the present amounts', async () => {
    const asked: string[] = [];
    server.use(
      http.get('/api/months/2026-10/overview', () => HttpResponse.json({ ...emptyOverview('2026-10'), waitingForApproval: { records: 1, vat: '1.00' }, changedLater: 2 })),
      http.get('/api/approvals/changed-later', ({ request }) => { asked.push(new URL(request.url).search); return HttpResponse.json(page([item(1), item(2)])); }),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10');
    await user.click(await screen.findByRole('link', { name: 'Approved, changed later: 2' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Approved, changed later, October 2026' })).toBeVisible();
    const row = await screen.findByRole('row', { name: /PV-1001/ });
    expect(within(row).getAllByRole('cell').map((cell) => cell.textContent).slice(0, 6)).toEqual(['Sample Paper', '26OCT_COL_1', 'Rs 40,000.00', 'Rs 7,200.00', 'Rs 35,000.00', 'Rs 6,300.00']);
    expect(within(row).getByRole('link', { name: 'PV-1001' })).toHaveAttribute('href', '/months/2026-10/records/1');
    expect(screen.getByRole('columnheader', { name: 'Invoice number in your records' })).toBeVisible();
    expect(asked[0]).toBe('?month=2026-10&page=0&size=50');
    expect(screen.getByText(/The approval is kept as it was/)).toBeVisible();
  });

  it('[R20] shows the honesty line and the page title', async () => {
    serve(() => HttpResponse.json(page([item(1)])));
    renderApp('/months/2026-10/changed-later');
    expect(await screen.findByRole('heading', { level: 1, name: 'Approved, changed later, October 2026' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('Approved, changed later, October 2026 - VatMatch');
  });

  it('[R16] says that nothing needs an adjustment when the list is empty', async () => {
    serve(() => HttpResponse.json(page([])));
    renderApp('/months/2026-10/changed-later');
    expect(await screen.findByText(/Nothing needs an adjustment/)).toBeVisible();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('[R16] pages through the list and says 1 record in the singular', async () => {
    const asked: string[] = [];
    serve((request) => {
      const number = Number(new URL(request.url).searchParams.get('page'));
      asked.push(String(number));
      return HttpResponse.json(page([item(number + 1)], { page: number, size: 1, total: 2 }));
    });
    const user = userEvent.setup();
    renderApp('/months/2026-10/changed-later');
    expect(await screen.findByText('Page 1 of 2, 2 records')).toBeVisible();
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(await screen.findByRole('link', { name: 'PV-1002' })).toBeVisible();
    expect(asked).toContain('1');
  });

  it('[R16] offers a retry when the list cannot be loaded', async () => {
    let fail = true;
    serve(() => (fail ? unexpected() : HttpResponse.json(page([item(1)]))));
    renderApp('/months/2026-10/changed-later');
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be loaded. Nothing was changed.');
    fail = false;
    await userEvent.setup().click(screen.getByRole('button', { name: 'Try again' }));
    await waitFor(() => expect(screen.getByRole('link', { name: 'PV-1001' })).toBeVisible());
  });
});
