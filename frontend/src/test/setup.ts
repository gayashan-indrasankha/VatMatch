import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, vi } from 'vitest';
import { server } from './server';

/**
 * Vitest 5 cannot turn a jsdom File inside a jsdom FormData into the bytes that its fetch needs, and a request with such a body
 * fails before MSW sees it. The handlers only look at the address and the method, so a plain stand-in is enough here. The browser
 * sends the real multipart body.
 */
vi.stubGlobal(
  'FormData',
  class {
    append() {}
  },
);

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }));
afterEach(() => {
  cleanup();
  server.resetHandlers();
});
afterAll(() => server.close());
