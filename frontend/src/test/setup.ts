import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, vi } from 'vitest';
import { RecordingFormData, forms } from './formData';
import { server } from './server';

vi.stubGlobal('FormData', RecordingFormData);

// jsdom ignores `inert`, but browsers refuse to focus inside an inert part of the page. Do the same here, so that a test
// can see a focus() that is called too early.
const focus = HTMLElement.prototype.focus;
HTMLElement.prototype.focus = function (this: HTMLElement, options?: FocusOptions) {
  if (this.closest('[inert]')) return;
  focus.call(this, options);
};

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }));
afterEach(() => {
  forms.length = 0;
  cleanup();
  server.resetHandlers();
});
afterAll(() => server.close());
