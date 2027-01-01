/** The pages of the sign-in. Going back to one would show a signed-in person the form again. */
const SIGN_IN_PAGES = /^\/(sign-in|demo)(\/|$)/i;

/**
 * Only a path inside this application counts as a place to go back to.
 *
 * The address is read the way a browser reads it, which drops tabs and line breaks and takes a backslash for a slash.
 * So the origin of the result decides, and not the first signs of the text.
 */
export function safeNext(next: string | null): string {
  if (!next?.startsWith('/')) return '/';
  let url: URL;
  try {
    url = new URL(next, window.location.origin);
  } catch {
    return '/';
  }
  // "/.//host" stays on this website here, but its path alone would name another one.
  if (url.origin !== window.location.origin || url.pathname.startsWith('//') || SIGN_IN_PAGES.test(url.pathname)) return '/';
  return url.pathname + url.search + url.hash;
}
