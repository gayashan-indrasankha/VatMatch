import { describe, expect, it } from 'vitest';
import { safeNext } from './safeNext';

/** What the screens get from an address bar: the value of `next`, with the percent signs already read. */
const fromAddress = (query: string) => new URLSearchParams(query).get('next');

describe('safeNext', () => {
  it.each([
    ['/months/2026-10/records?page=2'],
    ['/history'],
    ['/months/2026-10/records?search=26OCT%2F1#top'],
    ['/demolition'],
  ])('keeps %s, a path inside the application', (value) => {
    expect(safeNext(value)).toBe(value);
  });

  it.each([
    ['nothing', null],
    ['an empty text', ''],
    ['another website', 'https://example.com/'],
    ['a path without a slash', 'months'],
    ['a start of two slashes', '//example.com'],
    ['three slashes', '///example.com'],
    ['a start of slash and backslash', '/\\example.com'],
    ['a backslash first', '\\\\example.com'],
    ['a tab after the first slash', '/\t/evil.example'],
    ['a line break after the first slash', '/\n/evil.example'],
    ['a carriage return after the first slash', '/\r/evil.example'],
    ['a tab before a backslash', '/\t\\evil.example'],
    ['a tab written in the address', fromAddress('next=%2F%09%2Fevil.example')],
    ['a line break written in the address', fromAddress('next=%2F%0A%2Fevil.example')],
    ['a backslash written in the address', fromAddress('next=%2F%5Cevil.example')],
    ['two slashes written in the address', fromAddress('next=%2F%2Fevil.example')],
    ['two slashes left over after a dot', '/.//evil.example'],
    ['two slashes left over after two dots', '/months/..//evil.example'],
    ['an address that cannot be read', '//['],
    ['a script address', 'javascript:alert(1)'],
  ])('goes to / for %s', (_name, value) => {
    expect(safeNext(value)).toBe('/');
  });

  // A person who has just signed in, or is signed in, would see the form again.
  it.each(['/sign-in', '/sign-in?next=%2Fhistory', '/sign-in/code', '/demo', '/demo/', '/Sign-In', '/months/../demo'])(
    'goes to / for %s, a page of the sign-in',
    (value) => {
      expect(safeNext(value)).toBe('/');
    },
  );
});
