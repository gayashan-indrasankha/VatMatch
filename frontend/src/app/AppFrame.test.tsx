import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { HONESTY_LINE } from '../ui/HonestyLine';
import { notSignedIn, server, signedInHandlers, unexpected } from '../test/server';
import { renderApp } from '../test/render';

describe('AppFrame', () => {
  it.each([
    ['the month', '/months/2026-10'],
    ['the records', '/months/2026-10/records'],
    ['the suppliers', '/months/2026-10/suppliers'],
    ['not in your records', '/unrecorded'],
    ['the imports', '/imports'],
    ['the history', '/history'],
  ])('[R20] shows the honesty line on %s', async (_name, path) => {
    server.use(...signedInHandlers());
    renderApp(path);
    expect(await screen.findByText(HONESTY_LINE)).toBeVisible();
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
  });

  it('[R19] writes (demo) once when the display name already ends in it', async () => {
    server.use(...signedInHandlers(true));
    let infoAnswered = false;
    server.use(http.get('/api/info', () => { infoAnswered = true; return HttpResponse.json({ version: '1.0.0', commit: 'abc1234', demo: true, demoAccounts: [] }); }));
    server.use(http.get('/api/me', () => HttpResponse.json({ username: 'demo-preparer', displayName: 'Nimal (demo)', role: 'PREPARER' })));
    renderApp('/');
    await screen.findByText('Preparer: Nimal (demo)');
    // The text of the demo flag comes from a second request, so wait until it has been answered.
    await screen.findByRole('link', { name: 'Month' });
    await waitFor(() => expect(infoAnswered).toBe(true));
    expect(screen.getByText('Preparer: Nimal (demo)').parentElement?.textContent).toBe('Preparer: Nimal (demo)');
  });

  it('[R20] shows the honesty line on the sign-in screen', async () => {
    server.use(http.get('/api/me', notSignedIn), ...signedInHandlers());
    renderApp('/months/2026-10');
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
  });

  it('says who is signed in, which month it is, and where each link goes', async () => {
    server.use(...signedInHandlers());
    renderApp('/months/2026-09/records');
    expect(await screen.findByText('Month: September 2026')).toBeVisible();
    expect(screen.getByText(/Preparer: Nimal/)).toBeVisible();
    const nav = screen.getByRole('navigation', { name: 'Screens' });
    expect(nav).toHaveTextContent('Records');
    expect(screen.getByRole('link', { name: 'Records' })).toHaveAttribute('href', '/months/2026-09/records');
    expect(screen.getByRole('link', { name: 'Records' })).toHaveAttribute('aria-current', 'page');
    expect(document.title).toBe('Records, September 2026 - VatMatch');
  });

  it('opens the newest month at the address /', async () => {
    server.use(...signedInHandlers());
    const router = renderApp('/');
    expect(await screen.findByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    expect(router.state.location.pathname).toBe('/months/2026-10');
  });

  it('leads to the sign-in screen when the session is over, and remembers the address', async () => {
    server.use(...signedInHandlers());
    server.use(http.get('/api/me', notSignedIn));
    const router = renderApp('/months/2026-10/records');
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    expect(router.state.location.search).toBe('?next=%2Fmonths%2F2026-10%2Frecords');
  });

  it('says what to do when there are no records yet', async () => {
    server.use(...signedInHandlers());
    server.use(http.get('/api/months', () => HttpResponse.json([])));
    renderApp('/');
    expect(await screen.findByText(/There are no records yet. Upload purchase records to start./)).toBeVisible();
    expect(screen.getByText('Month: none yet')).toBeVisible();
  });

  it('[R20] shows the honesty line and a title while the session loads', async () => {
    server.use(...signedInHandlers());
    renderApp('/history');
    expect(screen.getByRole('heading', { level: 1, name: 'Checking your session' })).toBeVisible();
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    await screen.findByRole('heading', { level: 1, name: 'History' });
    await screen.findByText(/Preparer: Nimal/);
  });

  it('says that the months could not be loaded, and does not say there are none', async () => {
    server.use(http.get('/api/months', unexpected), ...signedInHandlers());
    renderApp('/history');
    expect(await screen.findByText('Month: the months could not be loaded')).toBeVisible();
    expect(screen.queryByText('Month: none yet')).toBeNull();
  });

  it('offers a retry when the session cannot be read', async () => {
    server.use(...signedInHandlers());
    let calls = 0;
    server.use(http.get('/api/me', () => (calls++ === 0 ? unexpected() : HttpResponse.json({ username: 'nimal', displayName: 'Nimal', role: 'PREPARER' }))));
    renderApp('/history');
    expect(await screen.findByRole('alert')).toHaveTextContent('Your session could not be loaded');
    expect(screen.getByText(HONESTY_LINE)).toBeVisible();
    expect(screen.getByRole('heading', { level: 1, name: 'Your session' })).toBeVisible();
    expect(document.title).toBe('Your session - VatMatch');
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeVisible();
  });

  it('signs out and leads to the sign-in screen', async () => {
    server.use(...signedInHandlers());
    let loggedOut = false;
    server.use(http.post('/api/logout', () => { loggedOut = true; return new HttpResponse(null, { status: 204 }); }));
    renderApp('/history');
    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }));
    await waitFor(() => expect(loggedOut).toBe(true));
    server.use(http.get('/api/me', notSignedIn));
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
  });

});
