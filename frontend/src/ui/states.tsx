import type { ReactNode } from 'react';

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
