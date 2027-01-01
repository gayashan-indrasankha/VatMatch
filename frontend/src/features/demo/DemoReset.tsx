import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { ApiError, listMonths, resetDemo } from '../../api/client';
import { Modal } from '../../ui/Modal';
import { useMonthChoice } from '../../app/monthChoice';
import { keys } from '../../app/session';

type Failure = { text: string; signIn?: boolean };

function failure(error: unknown): Failure {
  return { signIn: error instanceof ApiError && error.status === 401, text: words(error) };
}

function words(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 401) return 'Your session ended. Nothing was reset.';
    if (error.status === 503) return `Another upload, approval or reset is still running. Nothing was reset. Wait ${error.retryAfter ? `${error.retryAfter} seconds` : 'a moment'} and try again.`;
    if (error.status === 404) return 'This site is not in demo mode, so there is nothing to reset. Nothing was changed.';
    if (error.status === 403) {
      if (error.problem?.code === 'CSRF_TOKEN_MISSING') return 'The security token of this page is missing or has expired. Nothing was reset. Reload the page and try again.';
      return 'The server refused the reset. Nothing was reset.';
    }
  }
  return 'The reset did not work. Nothing was reset. Try again.';
}

/** The button of every page in demo mode (R19). It asks once, says that everybody's uploads go, and then opens the Month screen. */
export function DemoReset() {
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Failure | null>(null);
  const message = useRef<HTMLParagraphElement>(null);
  // Disabling the button that has the focus would send the focus to the page, and Escape would stop working. The message takes it.
  useEffect(() => {
    if (open && (busy || error)) message.current?.focus();
  }, [open, busy, error]);
  const client = useQueryClient();
  const navigate = useNavigate();
  const { choose } = useMonthChoice();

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
    choose(null);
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
          <p ref={message} tabIndex={-1} role={error ? 'alert' : 'status'} className={error ? 'font-medium text-red-900' : 'text-slate-700'}>
            {error ? <>{error.text} {error.signIn ? <Link to="/sign-in" className="text-blue-900 underline hover:bg-blue-50">Sign in again</Link> : null}</> : busy ? 'Resetting the demo...' : ''}
          </p>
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
