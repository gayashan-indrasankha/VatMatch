import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { renderApp } from '../../test/render';
import { codeSent, info, nimal, notSignedIn, refused, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

function signedOut(demo = true) {
  server.use(http.get('/api/me', notSignedIn), ...signedInHandlers(demo));
}

const sent: unknown[] = [];

/** The two steps of api.yaml for a demo account. After the right code the server knows who is signed in. */
function demoSignIn() {
  sent.length = 0;
  server.use(
    http.post('/api/sign-in', async ({ request }) => {
      sent.push(await request.json());
      return HttpResponse.json(codeSent({ sentTo: 'n***@vatmatch.example', demoCode: '482913' }), { status: 202 });
    }),
    http.post('/api/sign-in/code', async ({ request }) => {
      sent.push(await request.json());
      server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
      return HttpResponse.json(nimal);
    }),
  );
}

const preparer = () => screen.findByRole('button', { name: 'Continue as Preparer' });

describe('DemoScreen', () => {
  it('[R20] shows the honesty line once', async () => {
    signedOut();
    renderApp('/demo');
    await preparer();
    expect(screen.getAllByText(HONESTY_LINE)).toHaveLength(1);
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    expect(document.title).toBe('Explore the demo - VatMatch');
  });

  it('[R19] has one button for each role, and says what each role does', async () => {
    signedOut();
    renderApp('/demo');
    expect(await preparer()).toHaveAccessibleDescription('Uploads the files and works through the mismatches.');
    expect(screen.getByRole('button', { name: 'Continue as Approver' })).toHaveAccessibleDescription('Checks the matched records and approves them.');
    expect(screen.queryByRole('button', { name: 'Use this code' })).toBeNull();
  });

  it('[R23] shows the code as the email that would have been sent, and two clicks lead inside', async () => {
    signedOut();
    demoSignIn();
    const router = renderApp('/demo');
    await userEvent.click(await preparer());

    const mail = await screen.findByRole('region', { name: 'The email that would have been sent' });
    expect(mail).toHaveTextContent('nimal@vatmatch.example');
    expect(mail).toHaveTextContent('Your VatMatch code');
    expect(mail).toHaveTextContent('Your code to sign in to VatMatch is 482913');
    expect(mail).toHaveTextContent('It works once, within 10 minutes.');
    // The focus goes to the new part, so a keyboard or a screen reader continues there.
    expect(within(mail).getByRole('heading', { level: 2 })).toHaveFocus();
    expect(router.state.location.pathname).toBe('/demo');

    const use = within(mail).getByRole('button', { name: 'Use this code' });
    expect(use).toHaveAccessibleDescription('Signs you in as the Preparer.');
    await userEvent.click(use);
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-10'));
    expect(sent).toEqual([{ email: 'nimal@vatmatch.example', password: 'demo-pass-1' }, { code: '482913' }]);
    expect(await screen.findByText('(demo)')).toBeVisible();
  });

  it('goes to the page that was asked for', async () => {
    signedOut();
    demoSignIn();
    const router = renderApp('/demo?next=%2Fhistory');
    await userEvent.click(await preparer());
    await userEvent.click(await screen.findByRole('button', { name: 'Use this code' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeVisible();
    expect(router.state.location.pathname).toBe('/history');
    expect(await screen.findByText('(demo)')).toBeVisible();
  });

  it('has a way back to the sign-in page that keeps the address asked for', async () => {
    signedOut();
    renderApp('/demo?next=%2Fhistory');
    await preparer();
    expect(screen.getByRole('link', { name: 'Back to sign in' })).toHaveAttribute('href', '/sign-in?next=%2Fhistory');
  });

  it('[R19] leads to the sign-in page when demo mode is off', async () => {
    signedOut(false);
    const router = renderApp('/demo');
    await waitFor(() => expect(router.state.location.pathname).toBe('/sign-in'));
    expect(screen.queryByRole('button', { name: /^Continue as/ })).toBeNull();
  });

  it('[R26] says how long to wait after too many sign-ins', async () => {
    signedOut();
    server.use(http.post('/api/sign-in', () => refused(429, 'TOO_MANY_ATTEMPTS', 840)));
    renderApp('/demo');
    await userEvent.click(await preparer());
    expect(await screen.findByRole('alert')).toHaveTextContent('There were too many attempts. Wait 14 minutes, then try again.');
    expect(screen.queryByRole('button', { name: 'Use this code' })).toBeNull();
  });

  it.each([
    ['SIGN_IN_OVER', 'This code has ended. Choose a role again to get a new one.'],
    ['NO_TRIES_LEFT', 'This code has ended. Choose a role again to get a new one.'],
    ['WRONG_CODE', 'This code is no longer the newest one. Choose a role again to get a new one.'],
  ] as const)('says what to do when the code is refused with %s', async (code, sentence) => {
    signedOut();
    demoSignIn();
    server.use(http.post('/api/sign-in/code', () => refused(401, code)));
    renderApp('/demo');
    await userEvent.click(await preparer());
    await userEvent.click(await screen.findByRole('button', { name: 'Use this code' }));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent(sentence);
    expect(alert).toHaveFocus();
    expect(screen.queryByRole('region', { name: 'The email that would have been sent' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Continue as Preparer' })).toBeEnabled();
  });

  it('sends a person who is signed in onward', async () => {
    server.use(...signedInHandlers());
    const router = renderApp('/demo?next=%2Fhistory');
    await waitFor(() => expect(router.state.location.pathname).toBe('/history'));
    expect(await screen.findByText('(demo)')).toBeVisible();
  });

  it('offers a retry when the page cannot be loaded', async () => {
    signedOut();
    let failing = true;
    server.use(http.get('/api/info', () => (failing ? unexpected() : HttpResponse.json(info(true)))));
    renderApp('/demo');
    expect(await screen.findByRole('alert')).toHaveTextContent('The demo could not be loaded');
    failing = false;
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await preparer()).toBeVisible();
  });
});
