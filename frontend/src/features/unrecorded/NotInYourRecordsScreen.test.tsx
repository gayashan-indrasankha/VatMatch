import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import type { CreditNote, Invoice } from '../../api/types';
import { renderApp } from '../../test/render';
import { server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const note: CreditNote = { supplierTin: '999100002', supplierName: 'Lanka Paper', number: 'CN-9', invoiceNumber: 'INV-77', issueDate: '2026-10-20', net: '-500.00', vat: '-90.00' };
const invoice: Invoice = {
  id: 1, supplierTin: '999100001', supplierName: 'Ceylon Stationers', number: 'INV-0031', issueDate: '2026-10-05', net: '10000.00', vat: '1800.00',
  netLeft: '9500.00', vatLeft: '1710.00', creditNotes: [{ ...note, supplierTin: '999100001', number: 'CN-1', invoiceNumber: 'INV-0031' }],
};
const pageOf = <T,>(items: T[], total = items.length) => HttpResponse.json({ page: 0, size: 50, total, items });

function serve(invoices: () => Response | Promise<Response>, notes: () => Response | Promise<Response>) {
  server.use(http.get('/api/unrecorded-invoices', invoices), http.get('/api/waiting-credit-notes', notes), ...signedInHandlers());
}

describe('NotInYourRecordsScreen', () => {
  it('[R20] shows the honesty line, one h1 and the page title', async () => {
    serve(() => pageOf([invoice]), () => pageOf([note]));
    renderApp('/unrecorded');
    expect(await screen.findByRole('heading', { level: 1, name: 'Not in your records' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('Not in your records - VatMatch');
  });

  it('[R7] lists the supplier invoices that fit no record, with the VAT that is left', async () => {
    serve(() => pageOf([invoice]), () => pageOf([]));
    renderApp('/unrecorded');
    const row = await screen.findByRole('row', { name: /INV-0031/ });
    expect(within(row).getByText('Ceylon Stationers')).toBeVisible();
    expect(within(row).getByText('TIN 999100001')).toBeVisible();
    expect(within(row).getByText('5 Oct 2026')).toBeVisible();
    expect(within(row).getByText('Rs 1,800.00')).toBeVisible();
    expect(within(row).getByText('Rs 1,710.00')).toBeVisible();
    expect(within(row).getByText(/CN-1, -Rs 90.00/)).toBeVisible();
  });

  it('[R5] lists the credit notes that wait for their invoice', async () => {
    serve(() => pageOf([]), () => pageOf([note]));
    renderApp('/unrecorded');
    const row = await screen.findByRole('row', { name: /CN-9/ });
    expect(within(row).getByText('INV-77')).toBeVisible();
    expect(within(row).getByText('Lanka Paper')).toBeVisible();
    expect(within(row).getByText('-Rs 90.00')).toBeVisible();
  });

  it('[R7] sends the search and the supplier of the address, and the page', async () => {
    let asked = '';
    serve(() => pageOf([invoice]), () => pageOf([]));
    server.use(http.get('/api/unrecorded-invoices', ({ request }) => { asked = new URL(request.url).search; return HttpResponse.json({ page: 1, size: 50, total: 120, items: [invoice] }); }));
    renderApp('/unrecorded?search=inv&supplier=999100001&page=1');
    await screen.findByRole('row', { name: /INV-0031/ });
    expect(new URLSearchParams(asked).get('search')).toBe('inv');
    expect(new URLSearchParams(asked).get('supplier')).toBe('999100001');
    expect(new URLSearchParams(asked).get('page')).toBe('1');
    expect(screen.getByText('Page 2 of 3, 120 invoices')).toBeVisible();
  });

  it('[R7] keeps the search in the address when somebody types', async () => {
    serve(() => pageOf([invoice]), () => pageOf([]));
    const router = renderApp('/unrecorded');
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Invoice number'), 'INV');
    expect(router.state.location.search).toBe('?search=INV');
  });

  it('[R5] goes to the credit notes and puts the focus on their heading when the address ends in #credit-notes', async () => {
    const original = Element.prototype.scrollIntoView;
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    try {
      serve(() => pageOf([invoice]), () => pageOf([note]));
      renderApp('/unrecorded#credit-notes');
      const heading = await screen.findByRole('heading', { name: 'Credit notes that wait for their invoice' });
      await waitFor(() => expect(heading).toHaveFocus());
      expect(scroll.mock.contexts).toContain(heading);
    } finally {
      Element.prototype.scrollIntoView = original;
    }
  });

  it('[R5] waits for the invoices above before it goes to the credit notes', async () => {
    const original = Element.prototype.scrollIntoView;
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    try {
      let release: () => void = () => undefined;
      const gate = new Promise<void>((resolve) => { release = resolve; });
      serve(async () => { await gate; return pageOf([invoice]); }, () => pageOf([note]));
      renderApp('/unrecorded#credit-notes');
      const heading = await screen.findByRole('heading', { name: 'Credit notes that wait for their invoice' });
      await screen.findByText('CN-9');
      expect(scroll).not.toHaveBeenCalled();
      expect(heading).not.toHaveFocus();
      release();
      await waitFor(() => expect(heading).toHaveFocus());
      expect(scroll.mock.contexts).toContain(heading);
    } finally {
      Element.prototype.scrollIntoView = original;
    }
  });

  it('[R7] says that a page past the last one is past the end, and leads to the last page', async () => {
    serve(() => HttpResponse.json({ page: 3, size: 50, total: 38, items: [] }), () => pageOf([]));
    const router = renderApp('/unrecorded?page=3');
    expect(await screen.findByText(/This page is past the last page. There are 38 invoices, on 1 page./)).toBeVisible();
    expect(screen.queryByText(/Every supplier invoice fits a record/)).toBeNull();
    await userEvent.setup().click(screen.getByRole('button', { name: 'Go to the last page' }));
    expect(router.state.location.search).toBe('?page=0');
  });

  it('[R7] says that a part-typed TIN is not used and does not keep the old filter', async () => {
    const asked: string[] = [];
    server.use(http.get('/api/unrecorded-invoices', ({ request }) => { asked.push(new URL(request.url).search); return pageOf([invoice]); }), http.get('/api/waiting-credit-notes', () => pageOf([])), ...signedInHandlers());
    const router = renderApp('/unrecorded?supplier=999100001');
    const user = userEvent.setup();
    const field = await screen.findByLabelText('Supplier TIN (9 digits)');
    await user.type(field, '{Backspace}');
    expect(screen.getByText(/Not used yet. A TIN has 9 digits/)).toBeVisible();
    expect(router.state.location.search).toBe('');
  });

  it('shows two empty states with a next step', async () => {
    serve(() => pageOf([]), () => pageOf([]));
    renderApp('/unrecorded');
    expect(await screen.findByText(/Every supplier invoice fits a record/)).toBeVisible();
    expect(within(screen.getByRole('main')).getByRole('link', { name: 'Imports' })).toBeVisible();
    expect(await screen.findByText(/No credit note is waiting/)).toBeVisible();
  });

  it('shows an error with a retry for each list', async () => {
    let fail = true;
    serve(() => (fail ? unexpected() : pageOf([invoice])), () => pageOf([note]));
    renderApp('/unrecorded');
    const user = userEvent.setup();
    expect(await screen.findByRole('alert')).toHaveTextContent('The invoices could not be loaded');
    fail = false;
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('row', { name: /INV-0031/ })).toBeVisible();
  });
});
