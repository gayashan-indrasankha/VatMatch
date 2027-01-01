import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { SupplierToAsk } from '../../api/types';
import { renderApp } from '../../test/render';
import { server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const paper: SupplierToAsk = {
  supplierTin: '999100001',
  supplierName: 'Sample Paper',
  records: [
    { recordRef: 'PV-1006', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12', net: '40000.00', vat: '7200.00', result: 'AMOUNT_DIFFERS', message: 'Your invoice 26OCT_COL_00140 is Rs 5,000.00 lower in our books.', supplierInvoiceNumber: '26OCT_COL_00140', supplierNet: '35000.00', supplierVat: '6300.00' },
    { recordRef: 'PV-1009', invoiceNumber: 'KAN-9', invoiceDate: '2026-10-14', net: '1000.00', vat: '180.00', result: 'NOT_REPORTED', message: 'We could not find your invoice KAN-9.', supplierInvoiceNumber: null, supplierNet: null, supplierVat: null },
  ],
};
const ink: SupplierToAsk = {
  supplierTin: '999100002',
  supplierName: 'Sample Ink',
  records: [{ recordRef: 'PV-1012', invoiceNumber: 'INK-1', invoiceDate: '2026-10-15', net: '500.00', vat: '90.00', result: 'NOT_REPORTED', message: 'We could not find your invoice INK-1.', supplierInvoiceNumber: null, supplierNet: null, supplierVat: null }],
};

const CSV_HEADER = ['Supplier TIN', 'Supplier', 'Record', 'Our invoice number', 'Invoice date', 'Our net', 'Our VAT', 'What to check', 'Your invoice number', 'Your net', 'Your VAT', 'Message'];
const quoted = (cells: (string | null)[]) => cells.map((cell) => `"${(cell ?? '').replaceAll('"', '""')}"`).join(',') + '\r\n';

/** The file as the server writes it (SupplierCsv): twelve quoted columns, the record in the third, and CRLF at the end of each line. */
function csvOf(list: SupplierToAsk[]) {
  return quoted(CSV_HEADER) + list.flatMap((entry) => entry.records.map((row) => quoted([
    entry.supplierTin, entry.supplierName, row.recordRef, row.invoiceNumber, row.invoiceDate, row.net, row.vat, row.result, row.supplierInvoiceNumber, row.supplierNet, row.supplierVat, row.message,
  ]))).join('');
}

/** The Record column of a CSV text, read with the quotes and the line ends of the file. */
function recordsOfCsv(text: string): string[] {
  const lines = text.split('\r\n');
  expect(lines.pop()).toBe('');
  expect(lines[0]).toMatch(/^"Supplier TIN","Supplier","Record",/);
  return lines.slice(1).map((line) => {
    const cells = line.match(/"(?:[^"]|"")*"/g) ?? [];
    expect(cells).toHaveLength(12);
    return (cells[2] ?? '').slice(1, -1).replaceAll('""', '"');
  });
}

/** The server of the contract: the list and the CSV come from the same rows, and both obey the supplier filter. */
function serve(all: SupplierToAsk[] = [paper, ink]) {
  const pick = (request: Request) => {
    const tin = new URL(request.url).searchParams.get('supplier');
    return tin ? all.filter((entry) => entry.supplierTin === tin) : all;
  };
  server.use(
    http.get('/api/months/2026-10/suppliers', () => HttpResponse.json(all.map((entry) => ({ supplierTin: entry.supplierTin, supplierName: entry.supplierName, records: entry.records.length })))),
    http.get('/api/months/2026-10/supplier-list', ({ request }) => HttpResponse.json(pick(request))),
    http.get('/api/months/2026-10/supplier-list.csv', ({ request }) => new HttpResponse(csvOf(pick(request)), { headers: { 'Content-Type': 'text/csv' } })),
    ...signedInHandlers(),
  );
}

describe('SuppliersScreen', () => {
  it('[R12] marks only the amount that the rules do not accept', async () => {
    const [first] = paper.records;
    if (!first) throw new Error('The sample has no record');
    serve([{ ...paper, records: [{ ...first, net: '35000.50', vat: '7200.00' }] }]);
    renderApp('/months/2026-10/suppliers');
    expect(await screen.findByText('Rs 35,000.00')).not.toHaveClass('text-red-ink');
    expect(screen.getByText('Rs 6,300.00')).toHaveClass('text-red-ink');
  });
  it('[R12] marks both amounts when nothing is left on the invoice', async () => {
    const [first] = paper.records;
    if (!first) throw new Error('The sample has no record');
    serve([{ ...paper, records: [{ ...first, net: '0.90', vat: '0.16', supplierNet: '0.00', supplierVat: '0.00' }] }]);
    renderApp('/months/2026-10/suppliers');
    const amounts = await screen.findAllByText('Rs 0.00');
    expect(amounts).toHaveLength(2);
    for (const amount of amounts) expect(amount).toHaveClass('text-red-ink');
  });

  it('[R20] shows the honesty line, one h1 and the page title', async () => {
    serve();
    renderApp('/months/2026-10/suppliers');
    expect(await screen.findByRole('heading', { level: 1, name: 'Suppliers, October 2026' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('Suppliers, October 2026 - VatMatch');
  });

  it('[R12] lists each supplier with the sentence of the server and both sides of every record', async () => {
    serve();
    renderApp('/months/2026-10/suppliers');
    const table = await screen.findByRole('table', { name: 'What Sample Paper has to check' });
    const row = within(table).getByRole('row', { name: /PV-1006/ });
    expect(within(row).getAllByRole('cell').map((cell) => cell.textContent)).toEqual([
      '26OCT_COL_00140', '12 Oct 2026', 'Rs 40,000.00', 'Rs 7,200.00', '26OCT_COL_00140', 'Rs 35,000.00', 'Rs 6,300.00',
      expect.stringContaining('Amount differs'),
    ]);
    expect(within(row).getByText('Your invoice 26OCT_COL_00140 is Rs 5,000.00 lower in our books.')).toBeVisible();
    const missing = within(table).getByRole('row', { name: /PV-1009/ });
    expect(within(missing).getByText('Not reported')).toBeVisible();
    expect(within(missing).getAllByText('None')).toHaveLength(2);
  });

  it('[R12] the download has the same rows as the screen, for all suppliers and for one', async () => {
    serve();
    const user = userEvent.setup();
    renderApp('/months/2026-10/suppliers');
    await screen.findByRole('table', { name: 'What Sample Ink has to check' });
    const all = screen.getByRole('link', { name: 'Download all suppliers as CSV' });
    const shown = () => screen.getAllByRole('rowheader').map((cell) => cell.textContent).filter((text) => text?.startsWith('PV-'));
    const downloaded = async (href: string | null) => recordsOfCsv(await (await fetch(href ?? '')).text());
    expect(await downloaded(all.getAttribute('href'))).toEqual(shown());
    expect(shown()).toEqual(['PV-1006', 'PV-1009', 'PV-1012']);

    await user.selectOptions(screen.getByLabelText('Supplier'), 'Sample Ink');
    const one = await screen.findByRole('link', { name: 'Download this supplier as CSV' });
    expect(one.getAttribute('href')).toBe('/api/months/2026-10/supplier-list.csv?supplier=999100002');
    await waitFor(() => expect(shown()).toEqual(['PV-1012']));
    expect(await downloaded(one.getAttribute('href'))).toEqual(['PV-1012']);
    expect(screen.getByRole('link', { name: 'Download the list of Sample Ink as CSV' })).toHaveAttribute('href', '/api/months/2026-10/supplier-list.csv?supplier=999100002');
  });

  it('[R12] keeps the supplier in the address, so a bookmark opens the same list', async () => {
    serve();
    renderApp('/months/2026-10/suppliers?supplier=999100001');
    expect(await screen.findByRole('table', { name: 'What Sample Paper has to check' })).toBeVisible();
    expect(screen.queryByRole('table', { name: 'What Sample Ink has to check' })).toBeNull();
    expect(screen.getByLabelText('Supplier')).toHaveValue('999100001');
  });

  it('[R12] the select shows the supplier of the address even when this month does not list it', async () => {
    serve();
    renderApp('/months/2026-10/suppliers?supplier=999100009');
    expect(await screen.findByText(/This supplier has nothing to check/)).toBeVisible();
    expect(screen.getByLabelText('Supplier')).toHaveValue('999100009');
    expect(screen.getByRole('option', { name: 'TIN 999100009' })).toBeVisible();
  });

  it('[R12] names the two invoice numbers without saying your for the supplier', async () => {
    serve();
    renderApp('/months/2026-10/suppliers');
    await screen.findByRole('table', { name: 'What Sample Ink has to check' });
    expect(screen.getAllByRole('columnheader', { name: 'Invoice number in your records' }).length).toBeGreaterThan(0);
    expect(screen.getAllByRole('columnheader', { name: "Supplier's invoice number" }).length).toBeGreaterThan(0);
  });

  it('[R12] says what to do next when no supplier has anything to check', async () => {
    serve([]);
    renderApp('/months/2026-10/suppliers');
    expect(await screen.findByText(/No supplier has anything to check in October 2026/)).toBeVisible();
    expect(screen.getAllByRole('link', { name: 'Imports' })).toHaveLength(2);
    expect(screen.getByRole('link', { name: 'records' })).toHaveAttribute('href', '/months/2026-10/records');
  });

  it('[R12] does not tell an approver to upload when no supplier has anything to check', async () => {
    serve([]);
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/months/2026-10/suppliers');
    expect(await screen.findByText(/No supplier has anything to check in October 2026. A preparer uploads/)).toBeVisible();
    expect(screen.queryByText(/Upload purchase records/)).toBeNull();
  });

  it('[R12] says that the list could not be loaded and loads it again after Try again', async () => {
    let fail = true;
    server.use(http.get('/api/months/2026-10/supplier-list', () => (fail ? unexpected() : HttpResponse.json([ink]))), ...signedInHandlers());
    const user = userEvent.setup();
    renderApp('/months/2026-10/suppliers');
    expect(await screen.findByText('The suppliers could not be loaded. Nothing was changed.')).toBeVisible();
    fail = false;
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('table', { name: 'What Sample Ink has to check' })).toBeVisible();
  });

  it('says that an address does not name a month', async () => {
    serve();
    renderApp('/months/2026-13/suppliers');
    expect(await screen.findByText('This address does not name a month.')).toBeVisible();
  });
});
