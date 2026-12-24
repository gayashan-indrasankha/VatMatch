import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, vi } from 'vitest';
import { RecordingFormData, forms } from './formData';
import { server } from './server';

vi.stubGlobal('FormData', RecordingFormData);

beforeAll(() => server.listen({ onUnhandledFrame: 'error' }));
afterEach(() => {
  forms.length = 0;
  cleanup();
  server.resetHandlers();
});
afterAll(() => server.close());
