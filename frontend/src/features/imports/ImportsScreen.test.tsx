import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { imp, notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const page = (items: ReturnType<typeof imp>[], total = items.length) => HttpResponse.json({ page: 0, size: 25, total, items });

function serve(answer: () => Response | Promise<Response>) {
  server.use(http.get('/api/imports', answer), ...signedInHandlers());
}

describe('ImportsScreen', () => {
  it('[R20] shows the honesty line, one h1 and the page title', async () => {
    serve(() => page([imp()]));
    renderApp('/imports');
    expect(await screen.findByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(document.title).toBe('Imports - VatMatch');
  });

  it('[R2] shows what each upload added, changed, removed and ignored', async () => {
    serve(() => page([imp({ added: 4821, changed: 3, removed: 12, repeated: 5, outsideMonth: 340 }), imp({ id: 6, kind: 'SUPPLIER_DOCUMENTS', month: null, fileName: 'docs.zip' })]));
    renderApp('/imports');
    const row = await screen.findByRole('row', { name: /october.csv/ });
    expect(within(row).getByText('Purchase records')).toBeVisible();
    expect(within(row).getByText('October 2026')).toBeVisible();
    expect(within(row).getByText('4,821')).toBeVisible();
    expect(within(row).getByText('31 Oct 2026, 10:00 UTC, nimal')).toBeVisible();
    expect(within(row).getByText('12')).toBeVisible();
    expect(within(row).getByText('340')).toBeVisible();
    expect(within(screen.getByRole('row', { name: /docs.zip/ })).getByText('All months')).toBeVisible();
  });

  it('[R1] shows the line and the reason of the rejected rows when asked', async () => {
    serve(() => page([imp({ rejected: 3 })]));
    server.use(http.get('/api/imports/7/problems', () => HttpResponse.json({ page: 0, size: 50, total: 1, items: [{ place: 'line 14', problem: 'supplier_tin must be 9 digits' }] })));
    renderApp('/imports');
    const user = userEvent.setup();
    const toggle = await screen.findByRole('button', { name: 'Show 3 rejected' });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await user.click(toggle);
    expect(await screen.findByRole('row', { name: /line 14 supplier_tin must be 9 digits/ })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Hide 3 rejected' })).toHaveAttribute('aria-expanded', 'true');
  });

  it('says that a page past the last one is past the end, and leads to the last page', async () => {
    serve(() => HttpResponse.json({ page: 4, size: 25, total: 3, items: [] }));
    const router = renderApp('/imports?page=4');
    expect(await screen.findByText(/This page is past the last page. There are 3 uploads, on 1 page./)).toBeVisible();
    expect(screen.queryByText(/Nothing was uploaded yet/)).toBeNull();
    await userEvent.setup().click(screen.getByRole('button', { name: 'Go to the last page' }));
    expect(router.state.location.search).toBe('?page=0');
  });

  it('shows an empty list with a next step for a preparer', async () => {
    serve(() => page([]));
    renderApp('/imports');
    expect(await screen.findByText(/Nothing was uploaded yet/)).toBeVisible();
    expect(screen.getByRole('button', { name: 'Upload purchase records' })).toBeVisible();
    expect(screen.getByRole('button', { name: 'Upload supplier invoices' })).toBeVisible();
  });

  it('[R2] gives an approver no upload buttons and says why', async () => {
    serve(() => page([imp()]));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/imports');
    expect(await screen.findByText('Only a preparer can upload files.')).toBeVisible();
    expect(screen.queryByRole('button', { name: /Upload/ })).toBeNull();
  });

  it('asks the server for the page in the address', async () => {
    let asked = '';
    server.use(http.get('/api/imports', ({ request }) => { asked = new URL(request.url).search; return HttpResponse.json({ page: 1, size: 25, total: 60, items: [imp()] }); }), ...signedInHandlers());
    renderApp('/imports?page=1');
    await screen.findByRole('row', { name: /october.csv/ });
    expect(asked).toBe('?page=1&size=25');
    expect(screen.getByText('Page 2 of 3, 60 uploads')).toBeVisible();
  });

  it('shows an error with a retry', async () => {
    let fail = true;
    serve(() => (fail ? unexpected() : page([imp()])));
    renderApp('/imports');
    const user = userEvent.setup();
    expect(await screen.findByRole('alert')).toHaveTextContent('The uploads could not be loaded. Nothing was changed.');
    fail = false;
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('row', { name: /october.csv/ })).toBeVisible();
  });

  it('leads to the sign-in screen when the session ended', async () => {
    serve(notSignedIn);
    renderApp('/imports');
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
  });
});
