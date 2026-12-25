import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { useNavigate } from 'react-router';
import { ApiError, listMonths, resetDemo } from '../../api/client';
import { Modal } from '../../ui/Modal';
import { keys } from '../../app/session';

function failure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 503) return `Another upload, approval or reset is still running. Nothing was reset. Wait ${error.retryAfter ? `${error.retryAfter} seconds` : 'a moment'} and try again.`;
    if (error.status === 404) return 'This site is not in demo mode, so there is nothing to reset. Nothing was changed.';
    if (error.status === 403) return 'You may not reset the demo. Nothing was changed.';
  }
  return 'The reset did not work. Nothing was reset. Try again.';
}

/** The button of every page in demo mode (R19). It asks once, says that everybody's uploads go, and then opens the Month screen. */
export function DemoReset() {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const client = useQueryClient();
  const navigate = useNavigate();

  async function confirm() {
    setBusy(true);
    setError(null);
    try {
      await resetDemo();
    } catch (problem) {
      setError(failure(problem));
      setBusy(false);
      return;
    }
    // Everything on the screens came from the old data, so none of it is kept.
    const me = client.getQueryData(keys.me);
    const info = client.getQueryData(keys.info);
    client.clear();
    client.setQueryData(keys.me, me);
    client.setQueryData(keys.info, info);
    setOpen(false);
    setBusy(false);
    try {
      const months = await client.fetchQuery({ queryKey: keys.months, queryFn: listMonths });
      void navigate(months[0] ? `/months/${months[0].month}` : '/', { replace: true });
    } catch {
      void navigate('/', { replace: true });
    }
  }

  return (
    <>
      <button type="button" onClick={() => setOpen(true)} className="rounded border border-slate-500 px-3 py-1 text-sm hover:bg-slate-100">Reset the demo</button>
      {open ? (
        <Modal title="Reset the demo?" busy={busy} onClose={() => setOpen(false)}>
          <p>Everything is emptied and the sample data is loaded again. This removes the uploads, approvals and notes of everybody who uses this demo, not only yours. You cannot undo it.</p>
          {error ? <p role="alert" className="font-medium text-red-900">{error}</p> : null}
          <div className="flex flex-wrap gap-2">
            <button type="button" onClick={() => void confirm()} disabled={busy} className="rounded bg-red-800 px-3 py-1 font-medium text-white hover:bg-red-900 disabled:bg-slate-500">
              {busy ? 'Resetting...' : 'Reset the demo for everybody'}
            </button>
            <button type="button" onClick={() => setOpen(false)} disabled={busy} className="rounded border border-slate-500 px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500">Cancel</button>
          </div>
        </Modal>
      ) : null}
    </>
  );
}
