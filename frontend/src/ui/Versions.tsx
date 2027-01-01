import type { Decision, Difference, Note, RecordChange, RecordVersion } from '../api/types';
import { formatDate, formatDateTime, formatMoney } from './money';
import { Icon } from './icons';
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
    <ul className="card divide-y divide-line px-4">
      {notes.map((note) => (
        <li key={`${note.writtenAt}|${note.writtenBy}|${note.decision}`} className="space-y-1 py-3">
          <p className="font-semibold wrap-break-word">{DECISION_WORD[note.decision]}{note.note ? `: ${note.note}` : ''}</p>
          <p className="text-xs text-ink-3">Written by {note.writtenBy}, {formatDateTime(note.writtenAt)}</p>
          {note.resultChangedSince ? <p className="notice notice-warn">The result has changed since this note was written. Check whether it still holds.</p> : null}
        </li>
      ))}
    </ul>
  );
}

const REASON_WORD: Record<RecordVersion['reason'], string> = {
  SAME_NUMBER: 'same number',
  SHORT_NUMBER: 'short form of the number',
  MISTYPED_NUMBER: 'one slip in the number',
  AMOUNTS_DIFFER: 'amounts differ',
  CREDIT_NOTE_NOT_DEDUCTED: 'credit note not deducted',
  INVOICE_ALREADY_USED: 'invoice already used',
  SEVERAL_INVOICES_FIT: 'several invoices fit',
  SEVERAL_RECORDS_FIT: 'several records fit',
  NUMBER_AND_AMOUNT_DISAGREE: 'number and amount disagree',
  OTHER_SUPPLIER_FITS: 'another supplier fits',
  ONLY_AMOUNT_FITS: 'only the amount fits',
  NOTHING_FOUND: 'nothing found',
};

/** What differs between two versions of a record, field by field, so that no change goes unsaid. */
function differences(before: RecordVersion, after: RecordVersion): string[] {
  const lines: string[] = [];
  const money = (value: string | null) => (value === null ? 'none' : formatMoney(value));
  const text = (value: string | null) => (value === null ? 'none' : value);
  const diff = (value: Difference | null) => (value === null ? 'none' : DIFFERENCE_WORD[value]);
  if (before.supplierTin !== after.supplierTin) lines.push(`Supplier TIN ${before.supplierTin} became ${after.supplierTin}`);
  if (before.invoiceNumber !== after.invoiceNumber) lines.push(`Invoice number ${before.invoiceNumber} became ${after.invoiceNumber}`);
  if (before.invoiceDate !== after.invoiceDate) lines.push(`Date ${formatDate(before.invoiceDate)} became ${formatDate(after.invoiceDate)}`);
  if (before.net !== after.net) lines.push(`Net ${formatMoney(before.net)} became ${formatMoney(after.net)}`);
  if (before.vat !== after.vat) lines.push(`VAT ${formatMoney(before.vat)} became ${formatMoney(after.vat)}`);
  if (before.difference !== after.difference) lines.push(`Difference in ${diff(before.difference)} became ${diff(after.difference)}`);
  if (before.reason !== after.reason) lines.push(`Reason "${REASON_WORD[before.reason]}" became "${REASON_WORD[after.reason]}"`);
  if (before.matchedNumber !== after.matchedNumber) lines.push(`Supplier's invoice ${text(before.matchedNumber)} became ${text(after.matchedNumber)}`);
  if (before.netLeft !== after.netLeft) lines.push(`Net left on the supplier's invoice ${money(before.netLeft)} became ${money(after.netLeft)}`);
  if (before.vatLeft !== after.vatLeft) lines.push(`VAT left on the supplier's invoice ${money(before.vatLeft)} became ${money(after.vatLeft)}`);
  return lines;
}

const resultLine = (version: RecordVersion) => (
  <span className="inline-flex flex-wrap items-center gap-1.5">
    <ResultLabel outcome={version.result} />
    {version.result === 'AMOUNT_DIFFERS' && version.difference ? <span className="text-xs">in {DIFFERENCE_WORD[version.difference]}</span> : null}
  </span>
);

function Change({ change }: { change: RecordChange }) {
  const { before, after } = change;
  const removed = change.kind === 'REMOVED' || after === null;
  const title = removed ? 'Removed from your records' : change.kind === 'VALUES_CHANGED' ? 'Your values changed' : 'The result changed';
  const lines = after ? differences(before, after) : [];
  return (
    <li className="relative space-y-1.5 pb-5 pl-6 before:absolute before:top-[7px] before:left-0.5 before:size-2 before:rounded-full before:bg-blue before:content-[''] after:absolute after:top-5 after:bottom-0 after:left-[5px] after:w-px after:bg-line after:content-[''] last:pb-0 last:after:hidden">
      <p className="font-semibold">Run {change.run}: {title}</p>
      <p className="flex flex-wrap items-center gap-2">
        {resultLine(before)}
        {after && (after.result !== before.result || after.difference !== before.difference) ? <><Icon name="right" className="size-3.5 text-ink-3" /><span className="sr-only">became</span>{resultLine(after)}</> : null}
        {removed ? <span className="text-ink-2">Last version before it was removed: net {formatMoney(before.net)}, VAT {formatMoney(before.vat)}, invoice {before.invoiceNumber}.</span> : null}
      </p>
      {lines.length > 0 ? <ul className="space-y-0.5 text-ink-2 tabular-nums">{lines.map((line) => <li key={line}>{line}</li>)}</ul> : null}
      <p className="text-xs wrap-anywhere text-ink-3">{change.fileName}, uploaded by {change.by}, {formatDateTime(change.at)}</p>
    </li>
  );
}

/** The earlier versions of a record, one for each upload that changed it. */
export function ChangesList({ changes }: { changes: RecordChange[] }) {
  return <ul className="card p-4">{changes.map((change) => <Change key={`${change.run}|${change.at}|${change.kind}`} change={change} />)}</ul>;
}
