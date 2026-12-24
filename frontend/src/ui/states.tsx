import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import { ApiError } from '../api/client';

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

/** An error of a query. An expired session leads to the sign-in screen and back, an unknown month is said plainly, all else can be retried. */
export function QueryError({ error, what, onRetry }: { error: unknown; what: string; onRetry: () => void }) {
  const location = useLocation();
  if (error instanceof ApiError && error.status === 401) {
    return <Navigate to={`/sign-in?next=${encodeURIComponent(location.pathname + location.search)}`} replace />;
  }
  if (error instanceof ApiError && error.status === 404) {
    return (
      <div role="alert" className="rounded border border-red-300 bg-red-50 p-3 text-red-900">
        <p>{what} was not found. Choose a month from the Month link above.</p>
      </div>
    );
  }
  return <ErrorWithRetry what={what} onRetry={onRetry} />;
}
