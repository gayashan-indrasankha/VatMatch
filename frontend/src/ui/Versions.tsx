import type { Decision, Difference, Note, RecordChange, RecordVersion } from '../api/types';
import { formatDate, formatDateTime, formatMoney } from './money';
import { ResultLabel } from './ResultLabel';

export const DECISION_WORD: Record<Decision, string> = {
  ASKED_SUPPLIER: 'Asked the supplier',
  FIXING_OUR_BOOKS: 'Fixing our books',
  NO_ACTION: 'No action',
  OTHER: 'Other',
};

const DIFFERENCE_WORD: Record<Difference, string> = { NET: 'net', VAT: 'VAT', BOTH: 'net and VAT' };

/** Notes that were written about a record, newest as the server sends them. */
export function NotesList({ notes }: { notes: Note[] }) {
  return (
    <ul className="space-y-2">
      {notes.map((note) => (
        <li key={`${note.writtenAt}|${note.writtenBy}|${note.decision}`} className="rounded border border-slate-300 p-2">
          <p className="font-medium">{DECISION_WORD[note.decision]}{note.note ? `: ${note.note}` : ''}</p>
          <p className="text-sm text-slate-700">Written by {note.writtenBy}, {formatDateTime(note.writtenAt)}</p>
          {note.resultChangedSince ? <p className="text-sm font-medium text-amber-900">The result has changed since this note was written. Check whether it still holds.</p> : null}
        </li>
      ))}
    </ul>
  );
}

/** What differs between two versions of a record, in words and figures. */
function differences(before: RecordVersion, after: RecordVersion): string[] {
  const lines: string[] = [];
  if (before.invoiceNumber !== after.invoiceNumber) lines.push(`Invoice number ${before.invoiceNumber} became ${after.invoiceNumber}`);
  if (before.invoiceDate !== after.invoiceDate) lines.push(`Date ${formatDate(before.invoiceDate)} became ${formatDate(after.invoiceDate)}`);
  if (before.net !== after.net) lines.push(`Net ${formatMoney(before.net)} became ${formatMoney(after.net)}`);
  if (before.vat !== after.vat) lines.push(`VAT ${formatMoney(before.vat)} became ${formatMoney(after.vat)}`);
  if (before.vatLeft !== after.vatLeft) {
    const left = (value: string | null) => (value === null ? 'none' : formatMoney(value));
    lines.push(`VAT left on the supplier's invoice ${left(before.vatLeft)} became ${left(after.vatLeft)}`);
  }
  return lines;
}

const resultLine = (version: RecordVersion) => (
  <span className="inline-flex flex-wrap items-center gap-1">
    <ResultLabel outcome={version.result} />
    {version.result === 'AMOUNT_DIFFERS' && version.difference ? <span className="text-sm">in {DIFFERENCE_WORD[version.difference]}</span> : null}
  </span>
);

function Change({ change }: { change: RecordChange }) {
  const { before, after } = change;
  const removed = change.kind === 'REMOVED' || after === null;
  const title = removed ? 'Removed from your records' : change.kind === 'VALUES_CHANGED' ? 'Your values changed' : 'The result changed';
  const lines = after ? differences(before, after) : [];
  return (
    <li className="rounded border border-slate-300 p-2">
      <p className="font-medium">Run {change.run}: {title}</p>
      <p className="flex flex-wrap items-center gap-2 text-sm">
        {resultLine(before)}
        {after && after.result !== before.result ? <><span aria-hidden="true">to</span><span className="sr-only">became</span>{resultLine(after)}</> : null}
        {removed ? <span>Last version before it was removed: net {formatMoney(before.net)}, VAT {formatMoney(before.vat)}, invoice {before.invoiceNumber}.</span> : null}
      </p>
      {lines.length > 0 ? <ul className="mt-1 list-disc pl-5 text-sm">{lines.map((line) => <li key={line}>{line}</li>)}</ul> : null}
      <p className="text-sm text-slate-700">{change.fileName}, uploaded by {change.by}, {formatDateTime(change.at)}</p>
    </li>
  );
}

/** The earlier versions of a record, one for each upload that changed it. */
export function ChangesList({ changes }: { changes: RecordChange[] }) {
  return <ul className="space-y-2">{changes.map((change) => <Change key={`${change.run}|${change.at}|${change.kind}`} change={change} />)}</ul>;
}
