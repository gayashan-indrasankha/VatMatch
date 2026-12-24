/**
 * Only a path inside this application counts as a place to go back to.
 * A start of `//` or `/\` would be read by a browser as another website.
 */
export function safeNext(next: string | null): string {
  if (!next || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) return '/';
  return next;
}
