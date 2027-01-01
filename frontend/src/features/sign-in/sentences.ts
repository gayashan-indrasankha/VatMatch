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
