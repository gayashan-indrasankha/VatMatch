import { describe, expect, it } from 'vitest';
import { safeNext } from './safeNext';

describe('safeNext', () => {
  it('keeps a path inside the application', () => {
    expect(safeNext('/months/2026-10/records?page=2')).toBe('/months/2026-10/records?page=2');
  });
  it.each([
    ['nothing', null],
    ['an empty text', ''],
    ['another website', 'https://example.com/'],
    ['a path without a slash', 'months'],
    ['a start of two slashes', '//example.com'],
    ['a start of slash and backslash', '/\\example.com'],
    ['a script address', 'javascript:alert(1)'],
  ])('goes to / for %s', (_name, value) => {
    expect(safeNext(value)).toBe('/');
  });
});
