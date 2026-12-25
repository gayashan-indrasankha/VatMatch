import { configure, getConfig, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { info, nimal, notSignedIn, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

// Every wait in this file is for a real answer of the mock server. The default of 1,000 ms is too short on a
// loaded machine (VM-46), so a wait may take up to 3,000 ms.
const defaultWait = getConfig().asyncUtilTimeout;
beforeAll(() => configure({ asyncUtilTimeout: 3000 }));
afterAll(() => configure({ asyncUtilTimeout: defaultWait }));

function signedOut(demo: boolean) {
  server.use(http.get('/api/me', notSignedIn), ...signedInHandlers(demo));
}

describe('SignInScreen', () => {
  it('[R20] shows the honesty line', async () => {
    signedOut(false);
    renderApp('/sign-in');
    expect(await screen.findByText(HONESTY_LINE)).toBeVisible();
  });

  it('has a form with labelled fields and one primary button', async () => {
    signedOut(false);
    renderApp('/sign-in');
    expect(await screen.findByLabelText('Username')).toBeVisible();
    expect(screen.getByLabelText('Password')).toHaveAttribute('type', 'password');
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeVisible();
    expect(document.title).toBe('Sign in - VatMatch');
  });

  it('[R19] has no role buttons when demo mode is off', async () => {
    signedOut(false);
    renderApp('/sign-in');
    await screen.findByLabelText('Username');
    await waitFor(() => expect(screen.queryByText(/Loading the demo accounts/)).toBeNull());
    expect(screen.queryByRole('button', { name: /Sign in as/ })).toBeNull();
  });

  it('[R19] has one button for each role in demo mode, and signs in with it', async () => {
    signedOut(true);
    let body: unknown;
    server.use(http.post('/api/login', async ({ request }) => {
      body = await request.json();
      server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
      return HttpResponse.json(nimal);
    }));
    const router = renderApp('/sign-in');
    const buttons = await screen.findAllByRole('button', { name: /^Sign in as/ });
    expect(buttons.map((b) => b.textContent)).toEqual(['Sign in as Preparer (Nimal)', 'Sign in as Approver (Kamala)']);
    const preparer = buttons.find((b) => b.textContent?.includes('Preparer'));
    if (!preparer) throw new Error('no button for the preparer');
    await userEvent.click(preparer);
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-10'));
    expect(body).toEqual({ username: 'nimal', password: 'demo-pass-1' });
    // Wait until the frame has loaded all it asks for, so that no request is left over for the next test.
    expect(await screen.findByText('(demo)')).toBeVisible();
  });

  it('says that the username or the password is wrong, and stays', async () => {
    signedOut(false);
    server.use(http.post('/api/login', notSignedIn));
    const router = renderApp('/sign-in');
    await userEvent.type(await screen.findByLabelText('Username'), 'nimal');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('The username or the password is wrong.');
    expect(router.state.location.pathname).toBe('/sign-in');
  });

  it('goes back to the address that was asked for', async () => {
    signedOut(true);
    server.use(http.post('/api/login', () => {
      server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
      return HttpResponse.json(nimal);
    }));
    const router = renderApp('/months/2026-09/records');
    await userEvent.type(await screen.findByLabelText('Username'), 'nimal');
    await userEvent.type(screen.getByLabelText('Password'), 'x');
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-09/records'));
    expect(await screen.findByText('(demo)')).toBeVisible();
  });

  it('offers a retry when the demo accounts cannot be loaded', async () => {
    signedOut(true);
    let calls = 0;
    server.use(http.get('/api/info', () => (calls++ === 0 ? unexpected() : HttpResponse.json(info(true)))));
    renderApp('/sign-in');
    expect(await screen.findByRole('alert')).toHaveTextContent('The demo accounts could not be loaded');
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('button', { name: /^Sign in as Approver/ })).toBeVisible();
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull());
  });
});
