import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { queryClientOf, renderApp } from '../../test/render';
import { codeSent, imp, info, nimal, notSignedIn, refused, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

function signedOut(demo: boolean) {
  server.use(http.get('/api/me', notSignedIn), ...signedInHandlers(demo));
}

const password = () => screen.findByLabelText('Password');

async function signInWith(who: string, secret: string, label = 'Email address or username') {
  await userEvent.type(await screen.findByLabelText(label), who);
  await userEvent.type(screen.getByLabelText('Password'), secret);
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
}

describe('SignInScreen', () => {
  it('[R20] shows the honesty line once', async () => {
    signedOut(false);
    renderApp('/sign-in');
    await password();
    expect(screen.getAllByText(HONESTY_LINE)).toHaveLength(1);
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1);
    expect(document.title).toBe('Sign in - VatMatch');
  });

  it('[R19] asks for the email address in demo mode, with one button and a quiet link to the demo', async () => {
    signedOut(true);
    renderApp('/sign-in?next=%2Fhistory');
    const email = await screen.findByLabelText('Email address');
    expect(email).toHaveAttribute('type', 'email');
    expect(email).toHaveAttribute('autocomplete', 'username');
    expect(screen.getByLabelText('Password')).toHaveAttribute('autocomplete', 'current-password');
    expect(screen.getAllByRole('button')).toEqual([screen.getByRole('button', { name: 'Sign in' })]);
    const demo = screen.getByRole('link', { name: 'Explore the demo' });
    expect(demo).toHaveAttribute('href', '/demo?next=%2Fhistory');
    expect(demo).not.toHaveClass('btn');
  });

  it('[R19] has no ready-made users and no role buttons', async () => {
    signedOut(true);
    renderApp('/sign-in');
    await screen.findByLabelText('Email address');
    expect(screen.queryByRole('button', { name: /Sign in as|Continue as/ })).toBeNull();
    expect(screen.queryByText(/Nimal|Kamala|vatmatch\.example/)).toBeNull();
  });

  it('takes an email address or a username when demo mode is off, and has no link to the demo', async () => {
    signedOut(false);
    renderApp('/sign-in');
    expect(await screen.findByLabelText('Email address or username')).toHaveAttribute('type', 'text');
    expect(screen.queryByRole('link', { name: 'Explore the demo' })).toBeNull();
  });

  it('[R23] sends an email address and the password, and goes on to the code without keeping the password', async () => {
    signedOut(false);
    let body: unknown;
    server.use(http.post('/api/sign-in', async ({ request }) => {
      body = await request.json();
      return HttpResponse.json(codeSent(), { status: 202 });
    }));
    const router = renderApp('/sign-in?next=%2Fhistory');
    await signInWith('nimal@vatmatch.example', 'a long secret');
    expect(await screen.findByRole('heading', { level: 1, name: 'Enter your code' })).toBeVisible();
    expect(body).toEqual({ email: 'nimal@vatmatch.example', password: 'a long secret' });
    expect(router.state.location.pathname).toBe('/sign-in/code');
    expect(router.state.location.search).toBe('?next=%2Fhistory');
    expect(router.state.location.state).toBeNull();

    await userEvent.click(screen.getByRole('link', { name: 'Back to sign in' }));
    expect(await password()).toHaveValue('');
  });

  it('signs a username in with the password alone, and goes to the address that was asked for', async () => {
    signedOut(false);
    let body: unknown;
    server.use(http.post('/api/login', async ({ request }) => {
      body = await request.json();
      server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
      return HttpResponse.json(nimal);
    }));
    const router = renderApp('/months/2026-09/records');
    await signInWith(' preparer ', 'a long secret');
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-09/records'));
    expect(body).toEqual({ username: 'preparer', password: 'a long secret' });
    expect(await screen.findByText(/Preparer: Nimal/)).toBeVisible();
  });

  it.each([
    ['/api/sign-in', 'nimal@vatmatch.example', 'The email address or the password is wrong. Check both and try again.'],
    ['/api/login', 'preparer', 'The username or the password is wrong. Check both and try again.'],
  ])('says what is wrong after a refusal of %s, and stays on the page', async (address, who, sentence) => {
    signedOut(false);
    server.use(http.post(address, notSignedIn));
    const router = renderApp('/sign-in');
    await signInWith(who, 'wrong');
    expect(await screen.findByRole('alert')).toHaveTextContent(sentence);
    const field = screen.getByLabelText('Password');
    expect(field).toHaveFocus();
    expect(field).toHaveAccessibleDescription(sentence);
    expect(router.state.location.pathname).toBe('/sign-in');
  });

  it.each([
    [1, '1 second'],
    [40, '40 seconds'],
    [61, '2 minutes'],
    [840, '14 minutes'],
    [86400, '24 hours'],
  ])('[R26] says to wait when the server says %i seconds', async (seconds, words) => {
    signedOut(false);
    server.use(http.post('/api/sign-in', () => refused(429, 'TOO_MANY_ATTEMPTS', seconds)));
    renderApp('/sign-in');
    await signInWith('nimal@vatmatch.example', 'x');
    expect(await screen.findByRole('alert')).toHaveTextContent(`There were too many attempts. Wait ${words}, then try again.`);
  });

  it.each([
    [() => refused(400, 'INVALID_REQUEST'), 'The email address or the password could not be read. Check that neither is much too long.'],
    [() => refused(403, 'CSRF_TOKEN_MISSING'), 'This page is out of date. Reload it and try again.'],
    [unexpected, 'You could not be signed in. Try again in a moment.'],
  ])('has a sentence for another refusal, number %#', async (answer, sentence) => {
    signedOut(false);
    server.use(http.post('/api/sign-in', answer));
    renderApp('/sign-in');
    await signInWith('nimal@vatmatch.example', 'x');
    expect(await screen.findByRole('alert')).toHaveTextContent(sentence);
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeEnabled();
  });

  it('shows the password only while "Show password" is on', async () => {
    signedOut(false);
    renderApp('/sign-in');
    const field = await password();
    expect(field).toHaveAttribute('type', 'password');
    await userEvent.click(screen.getByRole('checkbox', { name: 'Show password' }));
    expect(field).toHaveAttribute('type', 'text');
    await userEvent.click(screen.getByRole('checkbox', { name: 'Show password' }));
    expect(field).toHaveAttribute('type', 'password');
  });

  it.each([
    ['/sign-in?next=%2Fhistory', '/history'],
    ['/sign-in', '/months/2026-10'],
    ['/sign-in?next=%2F%2Fevil.example', '/months/2026-10'],
  ])('sends a person who is signed in onward from %s', async (from, to) => {
    server.use(...signedInHandlers());
    const router = renderApp(from);
    await waitFor(() => expect(router.state.location.pathname).toBe(to));
    expect(await screen.findByText(/Preparer: Nimal/)).toBeVisible();
  });

  describe('after a session has ended', () => {
    const SENTENCE = 'Your session has ended. Sign in again to go on.';

    it('says so when a screen is refused, and leads back to the same screen', async () => {
      server.use(...signedInHandlers(false));
      server.use(http.get('/api/history', () => {
        server.use(http.get('/api/me', notSignedIn));
        return notSignedIn();
      }));
      const router = renderApp('/history');
      expect(await screen.findByRole('alert')).toHaveTextContent(SENTENCE);
      expect(router.state.location.pathname).toBe('/sign-in');
      expect(router.state.location.search).toBe('?next=%2Fhistory');
      expect(screen.getByLabelText('Email address or username')).toHaveFocus();
    });

    it('says so when the session is found to be over while a screen is open', async () => {
      server.use(...signedInHandlers(false));
      renderApp('/history');
      await screen.findByText(/Preparer: Nimal/);
      server.use(http.get('/api/me', notSignedIn));
      await queryClientOf().invalidateQueries({ queryKey: ['me'] });
      expect(await screen.findByRole('alert')).toHaveTextContent(SENTENCE);
    });

    it('says nothing about a session to somebody who opens a screen without one', async () => {
      signedOut(false);
      renderApp('/history');
      await password();
      expect(screen.queryByRole('alert')).toBeNull();
    });
  });

  describe('the answers that an earlier person loaded', () => {
    const uploads = (fileName: string) => HttpResponse.json({ page: 0, size: 25, total: 1, items: [imp({ fileName })] });
    const unanswered = () => new Promise<never>(() => {});

    /** Somebody looked at the uploads, and the next answer of that list does not come. */
    async function looked() {
      server.use(...signedInHandlers(false));
      server.use(http.get('/api/imports', () => uploads('earlier.csv')));
      const router = renderApp('/imports');
      expect(await screen.findByText('earlier.csv')).toBeVisible();
      server.use(http.get('/api/imports', unanswered));
      return router;
    }

    it('are not shown to the person who signs in next', async () => {
      const router = await looked();
      server.use(
        http.get('/api/me', notSignedIn),
        http.post('/api/login', () => {
          server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
          return HttpResponse.json(nimal);
        }),
      );
      await router.navigate('/sign-in?next=%2Fimports');
      await signInWith('preparer', 'a long secret');
      expect(await screen.findByRole('heading', { level: 1, name: 'Imports' })).toBeVisible();
      expect(screen.queryByText('earlier.csv')).toBeNull();
    });

    it('are not shown to a person who is sent on because they are signed in already', async () => {
      const router = await looked();
      // Somebody else signed in meanwhile, in another tab.
      server.use(http.get('/api/me', () => HttpResponse.json({ username: 'kamala', displayName: 'Kamala', role: 'APPROVER' })));
      await router.navigate('/sign-in?next=%2Fimports');
      expect(await screen.findByText(/Approver: Kamala/)).toBeVisible();
      expect(router.state.location.pathname).toBe('/imports');
      expect(screen.queryByText('earlier.csv')).toBeNull();
    });
  });

  it('keeps the form usable and offers a retry when the facts about this copy cannot be loaded', async () => {
    signedOut(true);
    let failing = true;
    server.use(http.get('/api/info', () => (failing ? unexpected() : HttpResponse.json(info(true)))));
    renderApp('/sign-in');
    expect(await screen.findByRole('alert')).toHaveTextContent('Parts of this page could not be loaded');
    expect(screen.getByLabelText('Email address or username')).toBeVisible();
    failing = false;
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByRole('link', { name: 'Explore the demo' })).toBeVisible();
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull());
  });
});
