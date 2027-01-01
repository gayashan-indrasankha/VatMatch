import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { problemJson } from '../../test/approving';
import { renderApp } from '../../test/render';
import { notSignedIn, server, signedInHandlers } from '../../test/server';

function serve(demo: boolean, reset: () => Response | Promise<Response>) {
  server.use(http.post('/api/demo/reset', reset), ...signedInHandlers(demo));
}

describe('Reset the demo', () => {
  it('[R19] every page has the button in demo mode, and the dialog says that everybody loses their uploads', async () => {
    serve(true, () => new HttpResponse(null, { status: 204 }));
    const user = userEvent.setup();
    renderApp('/imports');
    const open = await screen.findByRole('button', { name: 'Reset the demo' });
    await user.click(open);
    const dialog = await screen.findByRole('dialog', { name: 'Reset the demo?' });
    expect(within(dialog).getByText(/uploads, approvals and notes of everybody who uses this demo, not only yours/)).toBeVisible();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
    await waitFor(() => expect(open).toHaveFocus());
  });

  it('[R19] without demo mode the button is not there', async () => {
    serve(false, () => new HttpResponse(null, { status: 204 }));
    renderApp('/imports');
    await screen.findByRole('heading', { level: 1, name: 'Imports' });
    await screen.findByRole('button', { name: 'Sign out' });
    expect(screen.queryByRole('button', { name: 'Reset the demo' })).toBeNull();
  });

  it('[R19] asks once, resets and opens the Month screen of the newest month', async () => {
    let resets = 0;
    let months = [{ month: '2026-09', records: 10 }];
    server.use(
      http.post('/api/demo/reset', () => { resets++; months = [{ month: '2026-10', records: 4411 }, ...months]; return new HttpResponse(null, { status: 204 }); }),
      http.get('/api/months', () => HttpResponse.json(months)),
      ...signedInHandlers(true),
    );
    const user = userEvent.setup();
    const router = renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    expect(resets).toBe(0);
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Reset the demo for everybody' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-10'));
    expect(resets).toBe(1);
    expect(await screen.findByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('[R10] forgets an older chosen month at the reset, and shows the newest month in the menu', async () => {
    // The list of months fails once right after the reset, so the visitor lands on / and the screen must choose the month itself.
    let reset = false;
    let failed = false;
    server.use(
      http.post('/api/demo/reset', () => { reset = true; return new HttpResponse(null, { status: 204 }); }),
      http.get('/api/months', () => {
        if (reset && !failed) { failed = true; return new HttpResponse(null, { status: 500 }); }
        return HttpResponse.json([{ month: '2026-10', records: 12 }, { month: '2026-09', records: 2000 }]);
      }),
      ...signedInHandlers(true),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-09');
    await screen.findByRole('heading', { level: 1, name: 'Month, September 2026' });
    await user.click(within(screen.getByRole('navigation', { name: 'Screens' })).getByRole('link', { name: 'Imports' }));
    expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('September 2026');
    await user.click(screen.getByRole('button', { name: 'Reset the demo' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Reset the demo for everybody' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Month, October 2026' })).toBeVisible();
    await user.click(within(screen.getByRole('navigation', { name: 'Screens' })).getByRole('link', { name: 'History' }));
    expect(screen.getByRole('combobox', { name: 'Month' })).toHaveDisplayValue('October 2026');
  });

  it('[R19] Cancel resets nothing', async () => {
    let resets = 0;
    serve(true, () => { resets++; return new HttpResponse(null, { status: 204 }); });
    const user = userEvent.setup();
    renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    await user.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Cancel' }));
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(resets).toBe(0);
  });

  it('[R19] keeps the dialog open and says so when the server is busy', async () => {
    serve(true, () => problemJson({ title: 'Busy', status: 503, code: 'BUSY' }, 503, { 'Retry-After': '5' }));
    const user = userEvent.setup();
    const router = renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Nothing was reset. Wait 5 seconds and try again.');
    expect(router.state.location.pathname).toBe('/imports');
  });

  it('[R19] a 403 is worded by its code: the missing token asks for a reload, and no role sentence is used', async () => {
    let code = 'CSRF_TOKEN_MISSING';
    serve(true, () => problemJson({ title: 'Refused', status: 403, code }, 403));
    const user = userEvent.setup();
    renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Nothing was reset. Reload the page and try again.');
    code = 'WRONG_ROLE';
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    await waitFor(() => expect(within(dialog).getByRole('alert')).toHaveTextContent('The server refused the reset. Nothing was reset.'));
    expect(within(dialog).getByRole('alert')).not.toHaveTextContent(/role/);
  });

  it('[R19] after a refusal the focus stays inside the dialog, so Escape still closes it', async () => {
    serve(true, () => problemJson({ title: 'Busy', status: 503, code: 'BUSY' }, 503));
    const user = userEvent.setup();
    renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    const alert = await within(dialog).findByRole('alert');
    await waitFor(() => expect(alert).toHaveFocus());
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('[R19] Shift+Tab and Tab from the message keep the focus inside the dialog', async () => {
    serve(true, () => problemJson({ title: 'Busy', status: 503, code: 'BUSY' }, 503));
    const user = userEvent.setup();
    renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    const alert = await within(dialog).findByRole('alert');
    await waitFor(() => expect(alert).toHaveFocus());
    await user.tab({ shift: true });
    expect(dialog).toContainElement(document.activeElement as HTMLElement);
    expect(within(dialog).getByRole('button', { name: 'Cancel' })).toHaveFocus();
    await user.click(alert);
    alert.focus();
    await user.tab();
    expect(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' })).toHaveFocus();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('[R19] an ended session says so and offers to sign in again', async () => {
    serve(true, () => problemJson({ title: 'Not signed in', status: 401, code: 'NOT_SIGNED_IN' }, 401));
    const user = userEvent.setup();
    const router = renderApp('/imports');
    await user.click(await screen.findByRole('button', { name: 'Reset the demo' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Reset the demo for everybody' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Your session ended. Nothing was reset.');
    expect(within(dialog).getByRole('alert')).not.toHaveTextContent(/Try again/);
    // The session is over, so the server no longer says who is signed in.
    server.use(http.get('/api/me', notSignedIn));
    await user.click(within(dialog).getByRole('link', { name: 'Sign in again' }));
    expect(await screen.findByLabelText('Password')).toBeVisible();
    expect(router.state.location.pathname).toBe('/sign-in');
  });
});
