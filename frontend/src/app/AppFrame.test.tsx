import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { problemJson } from '../test/approving';
import { HONESTY_LINE } from '../ui/HonestyLine';
import { months, notSignedIn, server, signedInHandlers, unexpected } from '../test/server';
import { queryClientOf, renderApp } from '../test/render';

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
    expect(await screen.findByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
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

  describe('the list of months', () => {
    it('[R10] is a labelled list of the months, newest first, and choosing one opens its Month screen', async () => {
      server.use(...signedInHandlers());
      const user = userEvent.setup();
      const router = renderApp('/history');
      const list = await screen.findByRole('combobox', { name: 'Month' });
      expect(within(list).getAllByRole('option').map((option) => option.textContent)).toEqual(['October 2026', 'September 2026']);
      expect(list).toHaveDisplayValue('October 2026');
      list.focus();
      expect(list).toHaveFocus();
      await user.selectOptions(list, '2026-09');
      await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-09'));
      expect(await screen.findByRole('heading', { level: 1, name: 'Month, September 2026' })).toBeVisible();
    });

    it('[R10] lets an address with a month decide, also when the month is not in the list, and puts it in order', async () => {
      server.use(...signedInHandlers());
      renderApp('/months/2026-12');
      const list = await screen.findByRole('combobox', { name: 'Month' });
      expect(list).toHaveDisplayValue('December 2026');
      await waitFor(() => expect(within(list).getAllByRole('option').map((option) => option.textContent)).toEqual(['December 2026', 'October 2026', 'September 2026']));
      expect(screen.getByRole('link', { name: 'Month' })).toHaveAttribute('href', '/months/2026-12');
      expect(screen.getByRole('link', { name: 'Records' })).toHaveAttribute('href', '/months/2026-12/records');
      expect(screen.getByRole('link', { name: 'Suppliers' })).toHaveAttribute('href', '/months/2026-12/suppliers');
    });

    it('[R10] puts two changes in a row of the list in one history entry, and Back from the first one returns to the screen it was picked on', async () => {
      server.use(...signedInHandlers());
      const user = userEvent.setup();
      const router = renderApp('/history');
      const list = await screen.findByRole('combobox', { name: 'Month' });
      await user.selectOptions(list, '2026-09');
      await user.selectOptions(list, '2026-10');
      expect(router.state.location.pathname).toBe('/months/2026-10');
      await router.navigate(-1);
      expect(router.state.location.pathname).toBe('/history');
    });

    it('[R10] Back from a month picked on a filtered Records screen returns to that screen with its filter', async () => {
      server.use(...signedInHandlers());
      const user = userEvent.setup();
      const router = renderApp('/months/2026-10/records?result=MATCHED');
      await screen.findByRole('option', { name: 'September 2026' });
      await user.selectOptions(screen.getByRole('combobox', { name: 'Month' }), '2026-09');
      expect(router.state.location.pathname).toBe('/months/2026-09');
      await router.navigate(-1);
      expect(router.state.location.pathname).toBe('/months/2026-10/records');
      expect(router.state.location.search).toBe('?result=MATCHED');
    });

    it('[R10] keeps the chosen month on the screens that have no month, and uses it for Month, Records and Suppliers', async () => {
      server.use(...signedInHandlers());
      const user = userEvent.setup();
      renderApp('/history');
      await user.selectOptions(await screen.findByRole('combobox', { name: 'Month' }), '2026-09');
      for (const other of ['Not in your records', 'Imports', 'History']) {
        await user.click(within(screen.getByRole('navigation', { name: 'Screens' })).getByRole('link', { name: other }));
        expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
      }
      expect(screen.getByRole('link', { name: 'Month' })).toHaveAttribute('href', '/months/2026-09');
      expect(screen.getByRole('link', { name: 'Records' })).toHaveAttribute('href', '/months/2026-09/records');
      expect(screen.getByRole('link', { name: 'Suppliers' })).toHaveAttribute('href', '/months/2026-09/suppliers');
    });

    it('[R10] lets an address with a month decide, and remembers it', async () => {
      server.use(...signedInHandlers());
      const user = userEvent.setup();
      renderApp('/months/2026-09/suppliers');
      expect(await screen.findByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
      await user.click(within(screen.getByRole('navigation', { name: 'Screens' })).getByRole('link', { name: 'History' }));
      expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
    });

    it('[R10] shows the newest month when the chosen month no longer exists', async () => {
      let list = months;
      server.use(http.get('/api/months', () => HttpResponse.json(list)), ...signedInHandlers());
      const user = userEvent.setup();
      const router = renderApp('/months/2026-09');
      await screen.findByRole('combobox', { name: 'Month' });
      await user.click(within(screen.getByRole('navigation', { name: 'Screens' })).getByRole('link', { name: 'History' }));
      list = months.slice(0, 1);
      await act(() => queryClientOf().invalidateQueries());
      await waitFor(() => expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('October 2026'));
      expect(router.state.location.pathname).toBe('/history');
    });

    it('[R10] forgets the choice when the visitor signs out', async () => {
      server.use(...signedInHandlers(), http.post('/api/logout', () => new HttpResponse(null, { status: 204 })));
      const user = userEvent.setup();
      const router = renderApp('/months/2026-09');
      await screen.findByRole('combobox', { name: 'Month' });
      await user.click(screen.getByRole('button', { name: 'Sign out' }));
      await screen.findByRole('heading', { level: 1, name: 'Sign in' });
      await router.navigate('/');
      expect(await screen.findByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    });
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

  it('does not tell an approver to upload when there are no records yet', async () => {
    server.use(...signedInHandlers());
    server.use(http.get('/api/months', () => HttpResponse.json([])), http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
    renderApp('/');
    expect(await screen.findByText(/There are no records yet. A preparer uploads the purchase records./)).toBeVisible();
    expect(screen.queryByText(/Upload purchase records/)).toBeNull();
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
    server.use(http.post('/api/logout', () => {
      loggedOut = true;
      // From this answer on, the server says that nobody is signed in.
      server.use(http.get('/api/me', notSignedIn));
      return new HttpResponse(null, { status: 204 });
    }));
    renderApp('/history');
    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }));
    await waitFor(() => expect(loggedOut).toBe(true));
    expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible();
    await screen.findByLabelText('Password');
    // Signing out is no session that ended by itself, so the page has nothing to explain.
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('says that sign out failed, and that the person is still signed in', async () => {
    server.use(...signedInHandlers(), http.post('/api/logout', () => problemJson({ title: 'No', status: 403, code: 'CSRF_TOKEN_MISSING' }, 403)));
    renderApp('/history');
    await userEvent.click(await screen.findByRole('button', { name: 'Sign out' }));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('Sign out did not work. You are still signed in. Reload the page and try again.');
    // It stands in the frame next to the button, because the top of a long page can be out of sight.
    expect(screen.getByRole('banner')).toContainElement(alert);
    expect(screen.getByRole('heading', { level: 1, name: 'History' })).toBeVisible();
  });

});
