import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { RouterProvider, createMemoryRouter } from 'react-router';
import { routes } from '../app/routes';

let latest: QueryClient | undefined;

/** The query client of the app that was rendered last, for a test that has to refresh the server data. */
export function queryClientOf(): QueryClient {
  if (!latest) throw new Error('renderApp was not called');
  return latest;
}

export function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  latest = client;
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}
