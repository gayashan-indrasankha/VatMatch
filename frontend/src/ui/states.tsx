import type { ReactNode } from 'react';
import { Link, Navigate, useLocation } from 'react-router';
import { ApiError } from '../api/client';
import { SESSION_ENDED } from '../app/session';
import { Screen } from './Screen';

export function Loading({ what }: { what: string }) {
  return (
    <p role="status" className="appear-late spin relative py-1 pl-6 text-ink-2 before:absolute before:top-1/2 before:left-0 before:-mt-[7px] before:size-3.5 before:rounded-full before:border-2 before:border-line before:border-t-blue before:content-['']">
      Loading {what}...
    </p>
  );
}

export function ErrorWithRetry({ what, onRetry }: { what: string; onRetry: () => void }) {
  return (
    <div role="alert" className="notice notice-bad flex flex-wrap items-center justify-between gap-3">
      <p>{what} could not be loaded. Nothing was changed.</p>
      <button type="button" onClick={onRetry} className="btn btn-secondary btn-small">
        Try again
      </button>
    </div>
  );
}

/** What stands in place of a list that has nothing in it, with the next step. */
export function Empty({ children }: { children: ReactNode }) {
  return <div className="card max-w-3xl px-4 py-3.5 text-ink-2">{children}</div>;
}

/** An error of a query. An expired session leads to the sign-in screen and back, all else can be retried. */
export function QueryError({ error, what, onRetry }: { error: unknown; what: string; onRetry: () => void }) {
  const location = useLocation();
  if (error instanceof ApiError && error.status === 401) {
    return <Navigate to={`/sign-in?next=${encodeURIComponent(location.pathname + location.search)}`} replace state={SESSION_ENDED} />;
  }
  return <ErrorWithRetry what={what} onRetry={onRetry} />;
}

/** An address whose month does not fit the pattern of the contract. Nothing is asked of the server, and there is nothing to retry. */
export function NotAMonth() {
  return (
    <Screen title="Not a month">
      <Empty>
        <p>This address does not name a month.</p>
        <p className="mt-1"><Link to="/" className="link">Go to the start</Link></p>
      </Empty>
    </Screen>
  );
}
