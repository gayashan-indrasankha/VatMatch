import { ApiError } from '../../api/client';

/** A time to wait, as a person would say it. The limits of the sign-in reach from seconds to a day. */
export function waitWords(seconds: number): string {
  const [number, unit] = seconds < 60 ? [seconds, 'second'] : seconds < 7200 ? [Math.ceil(seconds / 60), 'minute'] : [Math.ceil(seconds / 3600), 'hour'];
  return `${number} ${unit}${number === 1 ? '' : 's'}`;
}

const codeOf = (error: unknown) => (error instanceof ApiError ? error.problem?.code : undefined);

/** The refusals that every step can get. */
function anyStep(error: unknown): string | undefined {
  if (error instanceof ApiError && error.status === 429) {
    const wait = error.retryAfter ? waitWords(error.retryAfter) : 'a while';
    return `There were too many attempts. Wait ${wait}, then try again.`;
  }
  if (codeOf(error) === 'CSRF_TOKEN_MISSING') return 'This page is out of date. Reload it and try again.';
  return undefined;
}

/** Why the first step is shown again. */
export type Why = 'over' | 'no-tries' | 'reload' | 'ended';

export const WHY: Record<Why, string> = {
  ended: 'Your session has ended. Sign in again to go on.',
  over: 'This sign-in has ended. Enter your email address and password again to get a new code.',
  'no-tries': 'There were too many wrong codes. Enter your email address and password again to get a new code.',
  reload: 'This page no longer knows your sign-in, for example after a reload. Enter your email address and password again.',
};

/** The refusals of the code step after which only the password starts over. */
export function startsOver(error: unknown): Why | undefined {
  const code = codeOf(error);
  if (code === 'SIGN_IN_OVER') return 'over';
  if (code === 'NO_TRIES_LEFT') return 'no-tries';
  return undefined;
}

/** The first step. The sentence is the same whether an account with that name exists or not (R26). */
export function passwordRefusal(error: unknown, byUsername: boolean): string {
  const name = byUsername ? 'username' : 'email address';
  if (codeOf(error) === 'NOT_SIGNED_IN') return `The ${name} or the password is wrong. Check both and try again.`;
  if (codeOf(error) === 'INVALID_REQUEST') return `The ${name} or the password could not be read. Check that neither is much too long.`;
  return anyStep(error) ?? 'You could not be signed in. Try again in a moment.';
}

/** How long a code works, in seconds (api.yaml). */
const CODE_LIFE = 600;

export function codeRefusal(error: unknown): string {
  // Each try also uses up one of the five, so a wait that outlasts the code is no reason to try again here.
  if (error instanceof ApiError && error.status === 429 && error.retryAfter && error.retryAfter > CODE_LIFE) {
    return `There were too many attempts. Wait ${waitWords(error.retryAfter)}, then sign in again from the start.`;
  }
  if (codeOf(error) === 'WRONG_CODE') return 'The code is wrong. Check the newest code and type it again.';
  if (codeOf(error) === 'INVALID_REQUEST') return 'The code has six digits. Check it and try again.';
  return anyStep(error) ?? 'The code could not be checked. Try again in a moment.';
}

export function resendRefusal(error: unknown): string {
  if (error instanceof ApiError && error.status === 429) {
    const wait = error.retryAfter ? waitWords(error.retryAfter) : 'a while';
    return `A new code cannot be sent yet. Wait ${wait}. The code you have may still work.`;
  }
  return anyStep(error) ?? 'A new code could not be sent. Try again in a moment.';
}

/** The demo: a role was chosen, and no code came. */
export function demoRefusal(error: unknown): string {
  return anyStep(error) ?? 'The demo sign-in did not work. Nothing was changed. Try again in a moment.';
}

/** The demo: the code was not taken. Every time, choosing a role again gets a new one. */
export function demoCodeRefusal(error: unknown): string {
  const code = codeOf(error);
  if (code === 'SIGN_IN_OVER' || code === 'NO_TRIES_LEFT') return 'This code has ended. Choose a role again to get a new one.';
  if (code === 'WRONG_CODE') return 'This code is no longer the newest one. Choose a role again to get a new one.';
  return anyStep(error) ?? 'You could not be signed in. Choose a role again to get a new code.';
}
