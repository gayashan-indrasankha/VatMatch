import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { CodeSent } from '../../api/types';
import { renderApp } from '../../test/render';
import { codeSent, nimal, notSignedIn, refused, server, signedInHandlers, unexpected } from '../../test/server';
import { HONESTY_LINE } from '../../ui/HonestyLine';

const codes: unknown[] = [];

/** Passes the first step, which is the only way to the code step, and returns the field for the code. */
async function codeStep(answer: Partial<CodeSent> = {}, address = '/sign-in') {
  codes.length = 0;
  server.use(
    http.get('/api/me', notSignedIn),
    ...signedInHandlers(false),
    http.post('/api/sign-in', () => HttpResponse.json(codeSent(answer), { status: 202 })),
  );
  const router = renderApp(address);
  await userEvent.type(await screen.findByLabelText('Email address or username'), 'nimal@vatmatch.example');
  await userEvent.type(screen.getByLabelText('Password'), 'a long secret');
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }));
  const field = await screen.findByLabelText('Code');
  return { router, field };
}

function accept() {
  server.use(http.post('/api/sign-in/code', async ({ request }) => {
    codes.push(await request.json());
    server.use(http.get('/api/me', () => HttpResponse.json(nimal)));
    return HttpResponse.json(nimal);
  }));
}

const signInButton = () => screen.getByRole('button', { name: 'Sign in' });
const sendAgain = () => screen.getByRole('button', { name: 'Send a new code' });

describe('CodeScreen', () => {
  it('[R23] names the masked address and has one field for the six digits, which has the focus', async () => {
    const { field } = await codeStep();
    expect(screen.getByRole('heading', { level: 1, name: 'Enter your code' })).toBeVisible();
    expect(screen.getByText(/We sent a 6-digit code to/)).toHaveTextContent('We sent a 6-digit code to n***@vatmatch.example. It works once, within 10 minutes.');
    expect(field).toHaveAttribute('type', 'text');
    expect(field).toHaveAttribute('inputmode', 'numeric');
    expect(field).toHaveAttribute('autocomplete', 'one-time-code');
    expect(field).toHaveFocus();
    expect(screen.getAllByRole('textbox')).toHaveLength(1);
    expect(screen.getAllByText(HONESTY_LINE)).toHaveLength(1);
    expect(document.title).toBe('Enter your code - VatMatch');
    expect(screen.queryByRole('button', { name: 'Use this code' })).toBeNull();
  });

  it.each(['123456', '123 456', ' 123-456 ', '123–456'])('takes the pasted code "%s", and does not send it by itself', async (pasted) => {
    const { field } = await codeStep();
    accept();
    await userEvent.click(field);
    await userEvent.paste(pasted);
    expect(field).toHaveValue('123456');
    expect(codes).toEqual([]);
  });

  it('[R23] signs in with the right code and goes to the address that was asked for', async () => {
    const { router, field } = await codeStep({}, '/sign-in?next=%2Fhistory');
    accept();
    await userEvent.type(field, '482913{Enter}');
    expect(await screen.findByRole('heading', { level: 1, name: 'History' })).toBeVisible();
    expect(router.state.location.pathname).toBe('/history');
    expect(codes).toEqual([{ code: '482913' }]);
    expect(await screen.findByText(/Preparer: Nimal/)).toBeVisible();
  });

  it('does not follow an address to another website after signing in', async () => {
    const { router, field } = await codeStep({}, '/sign-in?next=%2F%2Fevil.example');
    accept();
    await userEvent.type(field, '482913{Enter}');
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-10'));
    expect(await screen.findByText(/Preparer: Nimal/)).toBeVisible();
  });

  it.each(['', '12345', '1234567', '12345a'])('does not send "%s", and says that a code has six digits', async (typed) => {
    const { field } = await codeStep();
    accept();
    if (typed) await userEvent.type(field, typed);
    await userEvent.click(signInButton());
    expect(screen.getByRole('alert')).toHaveTextContent('Enter the six digits of the code.');
    expect(field).toHaveFocus();
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(codes).toEqual([]);
  });

  it('[R23] says that a code is wrong, and keeps the field ready for the next one', async () => {
    const { field } = await codeStep();
    server.use(http.post('/api/sign-in/code', () => refused(401, 'WRONG_CODE')));
    await userEvent.type(field, '111111');
    await userEvent.click(signInButton());
    expect(await screen.findByRole('alert')).toHaveTextContent('The code is wrong. Check the newest code and type it again.');
    expect(field).toHaveFocus();
    expect(field).toHaveAttribute('aria-invalid', 'true');
    expect(field).toHaveAccessibleDescription(/The code is wrong/);
    // What was typed stays and is selected, so typing replaces it.
    await userEvent.keyboard('222222');
    expect(field).toHaveValue('222222');
  });

  it.each([
    [() => refused(429, 'TOO_MANY_ATTEMPTS', 600), 'There were too many attempts. Wait 10 minutes, then try again.'],
    // A code lives 10 minutes, so after a longer wait there is nothing left to try here.
    [() => refused(429, 'TOO_MANY_ATTEMPTS', 601), 'There were too many attempts. Wait 11 minutes, then sign in again from the start.'],
    [() => refused(429, 'TOO_MANY_ATTEMPTS', 18000), 'There were too many attempts. Wait 5 hours, then sign in again from the start.'],
    [() => refused(400, 'INVALID_REQUEST'), 'The code has six digits. Check it and try again.'],
    [() => refused(403, 'CSRF_TOKEN_MISSING'), 'This page is out of date. Reload it and try again.'],
    [unexpected, 'The code could not be checked. Try again in a moment.'],
  ])('has a sentence for another refusal of the code, number %#', async (answer, sentence) => {
    const { field } = await codeStep();
    server.use(http.post('/api/sign-in/code', answer));
    await userEvent.type(field, '111111{Enter}');
    expect(await screen.findByRole('alert')).toHaveTextContent(sentence);
    expect(signInButton()).toBeEnabled();
  });

  it.each([
    ['SIGN_IN_OVER', 'This sign-in has ended. Enter your email address and password again to get a new code.'],
    ['NO_TRIES_LEFT', 'There were too many wrong codes. Enter your email address and password again to get a new code.'],
  ] as const)('[R23] leads back to the first step after %s, and says why', async (code, sentence) => {
    const { router, field } = await codeStep({}, '/sign-in?next=%2Fhistory');
    server.use(http.post('/api/sign-in/code', () => refused(401, code)));
    await userEvent.type(field, '111111{Enter}');
    expect(await screen.findByRole('alert')).toHaveTextContent(sentence);
    expect(router.state.location.pathname).toBe('/sign-in');
    expect(router.state.location.search).toBe('?next=%2Fhistory');
    const email = screen.getByLabelText('Email address or username');
    expect(email).toHaveFocus();
    expect(email).toHaveAccessibleDescription(sentence);
  });

  it('puts the focus on the heading after the back button of the browser, also to the first page opened', async () => {
    const { router } = await codeStep();
    await router.navigate(-1);
    await waitFor(() => expect(screen.getByRole('heading', { level: 1, name: 'Sign in' })).toHaveFocus());
  });

  it('leads back to the first step with a sentence when the page was loaded again', async () => {
    server.use(http.get('/api/me', notSignedIn), ...signedInHandlers(false));
    const router = renderApp('/sign-in/code');
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This page no longer knows your sign-in, for example after a reload. Enter your email address and password again.',
    );
    expect(router.state.location.pathname).toBe('/sign-in');
    expect(screen.queryByLabelText('Code')).toBeNull();
  });

  it('[R23] shows the waiting time before a new code can be asked for', async () => {
    await codeStep();
    expect(sendAgain()).toBeDisabled();
    expect(sendAgain()).toHaveAccessibleDescription('You can ask for a new code in 30 seconds.');
  });

  it('[R23] sends a new code after the waiting time, and says that the old one no longer works', async () => {
    const { field } = await codeStep({ resendAfterSeconds: 1 });
    let sent = 0;
    server.use(http.post('/api/sign-in/resend', () => {
      sent += 1;
      return HttpResponse.json(codeSent(), { status: 202 });
    }));
    await userEvent.type(field, '111111');
    await waitFor(() => expect(sendAgain()).toBeEnabled(), { timeout: 3000 });
    expect(sendAgain()).toHaveAccessibleDescription('You can ask for a new code now.');
    await userEvent.click(sendAgain());
    expect(await screen.findByRole('status')).toHaveTextContent('A new code was sent to n***@vatmatch.example. The earlier one no longer works.');
    expect(sent).toBe(1);
    expect(field).toHaveValue('');
    expect(field).toHaveFocus();
    expect(sendAgain()).toBeDisabled();
  });

  it('[R26] says how long to wait when no new code can be sent yet', async () => {
    await codeStep({ resendAfterSeconds: 0 });
    server.use(http.post('/api/sign-in/resend', () => refused(429, 'TOO_MANY_ATTEMPTS', 20)));
    await userEvent.click(sendAgain());
    expect(await screen.findByRole('alert')).toHaveTextContent('A new code cannot be sent yet. Wait 20 seconds. The code you have may still work.');
    expect(sendAgain()).toBeDisabled();
    expect(sendAgain()).toHaveAccessibleDescription('You can ask for a new code in 20 seconds.');
  });

  // After the third new code the server names the time until this sign-in ends (api.yaml), so no code comes after it.
  it.each([31, 570])('[R26] promises no new code after a wait of %i seconds, and offers to start again', async (seconds) => {
    const { router, field } = await codeStep({ resendAfterSeconds: 0 }, '/sign-in?next=%2Fhistory');
    server.use(http.post('/api/sign-in/resend', () => refused(429, 'TOO_MANY_ATTEMPTS', seconds)));
    await userEvent.click(sendAgain());
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('No new code can be sent for this sign-in. The newest code may still work. Otherwise, sign in again from the start.');
    expect(screen.queryByRole('button', { name: 'Send a new code' })).toBeNull();
    expect(screen.queryByText(/You can ask for a new code/)).toBeNull();
    expect(field).toHaveFocus();

    await userEvent.click(within(alert).getByRole('link', { name: 'sign in again from the start' }));
    expect(await screen.findByLabelText('Password')).toBeVisible();
    expect(router.state.location.pathname).toBe('/sign-in');
    expect(router.state.location.search).toBe('?next=%2Fhistory');
  });

  it.each([
    ['SIGN_IN_OVER', 'This sign-in has ended.'],
    ['NO_TRIES_LEFT', 'There were too many wrong codes.'],
  ] as const)('leads back to the first step when a new code is refused with %s', async (code, start) => {
    const { router } = await codeStep({ resendAfterSeconds: 0 });
    server.use(http.post('/api/sign-in/resend', () => refused(401, code)));
    await userEvent.click(sendAgain());
    expect(await screen.findByRole('alert')).toHaveTextContent(start);
    expect(router.state.location.pathname).toBe('/sign-in');
  });

  it('says so when a new code could not be sent', async () => {
    await codeStep({ resendAfterSeconds: 0 });
    server.use(http.post('/api/sign-in/resend', unexpected));
    await userEvent.click(sendAgain());
    expect(await screen.findByRole('alert')).toHaveTextContent('A new code could not be sent. Try again in a moment.');
    expect(sendAgain()).toBeEnabled();
  });

  it('[R23] shows a demo account its code as the email, and "Use this code" signs in', async () => {
    const { router } = await codeStep({ demoCode: '482913' });
    accept();
    expect(screen.getByText(/This is a demo account/)).toHaveTextContent('This is a demo account, so nothing is sent. The email below has the code.');
    const mail = screen.getByRole('region', { name: 'The email that would have been sent' });
    expect(mail).toHaveTextContent('n***@vatmatch.example');
    expect(mail).toHaveTextContent('Your code to sign in to VatMatch is 482913');
    await userEvent.click(within(mail).getByRole('button', { name: 'Use this code' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/months/2026-10'));
    expect(codes).toEqual([{ code: '482913' }]);
    expect(await screen.findByText(/Preparer: Nimal/)).toBeVisible();
  });
});
