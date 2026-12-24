import type { ReactNode } from 'react';
import { Link, Navigate, useLocation } from 'react-router';
import { ApiError } from '../api/client';
import { Screen } from './Screen';

export function Loading({ what }: { what: string }) {
  return (
    <p role="status" className="text-slate-700">
      Loading {what}...
    </p>
  );
}

export function ErrorWithRetry({ what, onRetry }: { what: string; onRetry: () => void }) {
  return (
    <div role="alert" className="space-y-2 rounded border border-red-300 bg-red-50 p-3 text-red-900">
      <p>{what} could not be loaded. Nothing was changed.</p>
      <button type="button" onClick={onRetry} className="rounded border border-red-800 px-3 py-1 font-medium hover:bg-red-100">
        Try again
      </button>
    </div>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <div className="rounded border border-dashed border-slate-400 p-4 text-slate-800">{children}</div>;
}

/** An error of a query. An expired session leads to the sign-in screen and back, all else can be retried. */
export function QueryError({ error, what, onRetry }: { error: unknown; what: string; onRetry: () => void }) {
  const location = useLocation();
  if (error instanceof ApiError && error.status === 401) {
    return <Navigate to={`/sign-in?next=${encodeURIComponent(location.pathname + location.search)}`} replace />;
  }
  return <ErrorWithRetry what={what} onRetry={onRetry} />;
}

/** An address whose month does not fit the pattern of the contract. Nothing is asked of the server, and there is nothing to retry. */
export function NotAMonth() {
  return (
    <Screen title="Not a month">
      <div className="rounded border border-slate-400 p-4">
        <p>This address does not name a month.</p>
        <p><Link to="/" className="text-blue-900 underline hover:bg-blue-50">Go to the start</Link></p>
      </div>
    </Screen>
  );
}
