import { useQueryClient } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { Link } from 'react-router';
import { ApiError, approve, refusalOf } from '../../api/client';
import type { Approval, ApprovalProblem } from '../../api/types';
import { Modal } from '../../ui/Modal';
import { formatCents, formatCount, formatDateTime, formatMonth, plural, toCents } from '../../ui/money';

/** What the approver decided: these ids, from the list of this run, with this total. The key belongs to the selection. */
export type Decision = { month: string; run: number; ids: number[]; vatCents: number; key: string };

const link = 'text-blue-900 underline hover:bg-blue-50';
const secondary = 'rounded border border-slate-500 bg-white px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500';
const primary = 'rounded bg-blue-800 px-3 py-1 font-medium text-white enabled:hover:bg-blue-900 disabled:bg-slate-500';

/** The sentence for an approval that failed in another way than a refusal. Each says whether anything was approved. */
function failure(error: unknown): { text: string; signIn?: boolean } {
  if (error instanceof ApiError) {
    if (error.status === 401) return { text: 'Your session ended. Nothing was approved.', signIn: true };
    if (error.status === 403) {
      if (error.problem?.code === 'WRONG_ROLE') return { text: 'Only an approver can approve records, and your role is another. Nothing was approved.' };
      if (error.problem?.code === 'CSRF_TOKEN_MISSING') return { text: 'The security token of this page is missing or has expired. Nothing was approved. Reload the page and try again.' };
      return { text: 'The server refused the approval. Nothing was approved.' };
    }
    if (error.status === 422) return { text: 'This decision was already used for a different selection. Nothing was approved. Close this window and select again.' };
    if (error.status === 503) {
      const wait = error.retryAfter ? ` Try again in ${error.retryAfter} seconds.` : ' Try again in a moment.';
      return { text: `The server is busy with an upload, an approval or a reset. Nothing was approved.${wait}` };
    }
    if (error.status === 507) return { text: `${error.problem?.detail ?? 'The demo is full.'} Nothing was approved. A reset of the demo empties it.` };
    if (error.status === 400) return { text: `${error.problem?.detail ?? 'The server refused the selection.'} Nothing was approved.` };
  }
  return { text: 'The approval got no answer from the server, so it is not known if it was saved. You can press the button again: the same decision is sent, so it cannot be approved twice.' };
}

/**
 * The moment of trust (R13 to R15). It repeats the number of records and the VAT to claim, which is the total that will be saved.
 * A retry sends the same key. A refusal closes the dialog and hands the problem to the screen.
 */
export function ApproveDialog({ decision, onRefused, onApproved, onSending, onClose }: {
  decision: Decision;
  onRefused: (problem: ApprovalProblem) => void;
  onApproved: (approval: Approval) => void;
  onSending: (sending: boolean) => void;
  onClose: () => void;
}) {
  const client = useQueryClient();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<{ text: string; signIn?: boolean } | null>(null);
  const [done, setDone] = useState<Approval | null>(null);
  const sending = useRef(false);
  const count = decision.ids.length;

  async function send() {
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    onSending(true);
    setProblem(null);
    try {
      const approval = await approve({ viewedRun: decision.run, recordIds: decision.ids }, decision.key);
      setDone(approval);
      onApproved(approval);
      await client.invalidateQueries();
    } catch (error) {
      const refusal = refusalOf(error);
      if (refusal) onRefused(refusal);
      else setProblem(failure(error));
    } finally {
      sending.current = false;
      setBusy(false);
      onSending(false);
    }
  }

  if (done) {
    const same = toCents(done.vat) === decision.vatCents;
    return (
      <Modal key="approved" title="Records approved" onClose={onClose}>
        <p role="status">
          Approved {plural(done.records, 'record', 'records')} of {formatMonth(decision.month)}. VAT to claim: {formatCents(toCents(done.vat))}.
          {' '}Approved by {done.approvedBy}, {formatDateTime(done.approvedAt)}, from the list of run {done.viewedRun}.
        </p>
        {same ? null : <p role="alert" className="rounded border border-amber-600 bg-amber-50 p-2 text-amber-950">The server saved {formatCents(toCents(done.vat))}, and this window showed {formatCents(decision.vatCents)}. Check the History screen.</p>}
        <div className="flex flex-wrap gap-2">
          <button type="button" className={primary} onClick={onClose}>Close</button>
          <Link to="/history" className={link}>Open the history</Link>
        </div>
      </Modal>
    );
  }

  return (
    <Modal key="ask" title={`Approve ${plural(count, 'record', 'records')}?`} busy={busy} onClose={onClose}>
      <p>
        You are about to approve <strong>{formatCount(count)}</strong> matched {count === 1 ? 'record' : 'records'} of {formatMonth(decision.month)}.
        The VAT to claim is <strong>{formatCents(decision.vatCents)}</strong>.
      </p>
      <p className="text-sm text-slate-700">
        This is the VAT of the supplier's invoices after credit notes, which can differ from the VAT in your own records.
        The list is from run {decision.run}. If any of these records changed since, nothing is approved. An approval cannot be undone.
      </p>
      {problem ? (
        <p role="alert" className="rounded border border-red-300 bg-red-50 p-2 text-red-900">
          {problem.text} {problem.signIn ? <Link to="/sign-in" className={link}>Sign in again</Link> : null}
        </p>
      ) : null}
      <div className="flex flex-wrap gap-2">
        <button type="button" className={primary} disabled={busy} onClick={() => void send()}>
          {busy ? 'Approving...' : problem ? 'Try again' : `Approve ${plural(count, 'record', 'records')}`}
        </button>
        <button type="button" className={secondary} disabled={busy} onClick={onClose}>Cancel, approve nothing</button>
      </div>
    </Modal>
  );
}
