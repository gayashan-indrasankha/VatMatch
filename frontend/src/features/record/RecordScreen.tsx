import { useQuery } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import { Link, useParams } from 'react-router';
import { ApiError, getRecord } from '../../api/client';
import type { Invoice, RecordDetail } from '../../api/types';
import { Sign, type Comparison } from '../../ui/icons';
import { agree, formatCents, formatDate, formatDateTime, formatMoney, formatMonth, isMonth, plural, somethingLeft, toCents } from '../../ui/money';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen, partHeading } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';
import { useMe } from '../../app/session';
import { NoteForm } from './NoteForm';
import { ChangesList, NotesList } from '../../ui/Versions';

/** "(7,200.00 less 900.00)" when credit notes took something off the invoice. */
function less(original: string, left: string) {
  const taken = toCents(original) - toCents(left);
  return taken === 0 ? null : `(${formatMoney(original).replace('Rs ', '')} less ${formatCents(taken).replace('Rs ', '')})`;
}

/** The groups of a number as the matching rules see them: letters or digits, without zeros at the start of a group of digits. */
function groupsOf(number: string) {
  return [...number.matchAll(/[A-Za-z]+|[0-9]+/g)].map((found) => {
    const text = found[0].replace(/^0+(?=[0-9])/, '');
    return { text: text.toUpperCase(), start: found.index + found[0].length - text.length };
  });
}

/** The two numbers with the characters that differ marked, for a number that has one slip. Any other pair stays as it is. What the rules ignore, such as capitals and separators, is not marked. */
function slip(ours: string, theirs: string): [ReactNode, ReactNode] {
  const a = groupsOf(ours);
  const b = groupsOf(theirs);
  const at = a.findIndex((group, i) => group.text !== b[i]?.text);
  const mine = a[at];
  const other = b[at];
  if (!mine || !other || a.length !== b.length) return [ours, theirs];
  const shorter = Math.min(mine.text.length, other.text.length);
  let start = 0;
  while (start < shorter && mine.text[start] === other.text[start]) start += 1;
  let end = 0;
  while (end < shorter - start && mine.text.at(-1 - end) === other.text.at(-1 - end)) end += 1;
  const marked = (number: string, group: { text: string; start: number }) => {
    const from = group.start + start;
    const to = group.start + group.text.length - end;
    return <>{number.slice(0, from)}{to > from ? <mark className="rounded-[2px] bg-teal/25 text-ink">{number.slice(from, to)}</mark> : null}{number.slice(to)}</>;
  };
  return [marked(ours, mine), marked(theirs, other)];
}

const SIGN_LOOK: Record<Comparison, string> = { same: 'bg-line text-ink-2', accepted: 'bg-teal-soft text-teal-ink', different: 'bg-red text-white', nothing: 'bg-line text-ink-2' };

/** One line of the comparison. The sign between the two sides is a drawing, because both values are there to read. */
function Side({ name, ours, theirs, sign }: { name: string; ours: ReactNode; theirs: ReactNode; sign: Comparison }) {
  const off = sign === 'different';
  const cell = `border-b border-line py-3 align-top ${off ? 'bg-red-soft' : ''}`;
  return (
    <tr className="[&:last-child>*]:border-b-0">
      <th scope="row" className="w-36 border-b border-line py-3 pr-2 text-left align-top font-medium text-ink-2 max-sm:text-xs max-sm:w-16">{name}</th>
      <td className={`${cell} pr-7 pl-3 text-right max-sm:pr-5 max-sm:pl-1`}>{ours}</td>
      <td className={`${cell} relative pr-3 pl-7 max-sm:pr-1 max-sm:pl-5`}>
        <span className={`absolute top-2.5 left-0 grid size-6.5 -translate-x-1/2 place-items-center rounded-full ${SIGN_LOOK[sign]}`}><Sign of={sign} /></span>
        {theirs}
      </td>
    </tr>
  );
}

function Sides({ detail, invoice }: { detail: RecordDetail; invoice: Invoice | null }) {
  const { record } = detail;
  const none = <span className="text-ink-3">No invoice</span>;
  // The signs follow the matching rules. An invoice is only named here when its number fits, so the number is never a fault, and
  // amounts agree within Rs 1.00. Nothing agrees with an invoice that has nothing left. The server says which amounts differ when that is the result.
  const numberSign: Comparison = !invoice ? 'nothing' : invoice.number === record.invoiceNumber ? 'same' : 'accepted';
  // The date does not decide whether an invoice fits, so another date is neither accepted nor a fault.
  const dateSign: Comparison = invoice?.issueDate === record.invoiceDate ? 'same' : 'nothing';
  const amountSign = (name: 'NET' | 'VAT', ours: string, theirs: string | undefined): Comparison => {
    if (!invoice || theirs === undefined) return 'nothing';
    if (!somethingLeft(invoice.netLeft, invoice.vatLeft)) return 'different';
    const fits = record.difference ? record.difference !== 'BOTH' && record.difference !== name : agree(ours, theirs);
    return !fits ? 'different' : ours === theirs ? 'same' : 'accepted';
  };
  const [ourNumber, theirNumber] = invoice ? slip(record.invoiceNumber, invoice.number) : [record.invoiceNumber, null];
  return (
    <table className="w-full table-fixed border-separate border-spacing-0 tabular-nums">
      <caption className="sr-only">Your record and the supplier's invoice</caption>
      <thead>
        <tr className="align-bottom text-xs">
          <td className="w-36 border-b border-control/50 py-2 max-sm:w-16"><span className="sr-only">Field</span></td>
          <th scope="col" className="border-b border-control/50 py-2 pr-7 pl-3 max-sm:pr-5 max-sm:pl-1 text-right font-semibold text-ink-2">Your books</th>
          <th scope="col" className="border-b border-control/50 py-2 pr-3 pl-7 max-sm:pr-1 max-sm:pl-5 text-left font-semibold text-ink-2">Supplier, after credit notes</th>
        </tr>
      </thead>
      <tbody>
        <Side name="Invoice number" sign={numberSign} ours={<span className="number wrap-anywhere max-sm:text-2xs">{ourNumber}</span>} theirs={invoice ? <span className="number wrap-anywhere max-sm:text-2xs">{theirNumber}</span> : none} />
        <Side name="Date" sign={dateSign} ours={formatDate(record.invoiceDate)} theirs={invoice ? formatDate(invoice.issueDate) : none} />
        <Side name="Net" sign={amountSign('NET', record.net, invoice?.netLeft)} ours={<span className="font-semibold">{formatMoney(record.net)}</span>} theirs={invoice ? <><span className="font-semibold">{formatMoney(invoice.netLeft)}</span> <span className="inline-block text-xs text-ink-2 sm:whitespace-nowrap">{less(invoice.net, invoice.netLeft)}</span></> : none} />
        <Side name="VAT" sign={amountSign('VAT', record.vat, invoice?.vatLeft)} ours={<span className="font-semibold">{formatMoney(record.vat)}</span>} theirs={invoice ? <><span className="font-semibold">{formatMoney(invoice.vatLeft)}</span> <span className="inline-block text-xs text-ink-2 sm:whitespace-nowrap">{less(invoice.vat, invoice.vatLeft)}</span></> : none} />
      </tbody>
    </table>
  );
}

function Loaded({ detail }: { detail: RecordDetail }) {
  const { record, invoice, approval } = detail;
  const preparer = useMe().data?.role === 'PREPARER';
  return (
    <div className="grid gap-x-8 gap-y-9 xl:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)]">
      <div className="min-w-0 space-y-9">
        <div>
          <p className="max-w-3xl text-base">{record.message}</p>
          <div className="card mt-4 px-5 pt-2 pb-1 max-sm:px-2"><Sides detail={detail} invoice={invoice} /></div>
          <p className="mt-3 text-ink-2">
            {record.vatToClaim === null ? 'There is no VAT to claim for this record.' : `VAT to claim: ${formatMoney(record.vatToClaim)}. This is the supplier's VAT, not yours.`}
          </p>
          {detail.usedBy ? (
            <p className="mt-1 text-ink-2">The supplier's invoice is already used by record {detail.usedBy}, so this one cannot take it.</p>
          ) : null}
        </div>

        {approval ? (
          <section aria-labelledby="approval-heading" className="space-y-2">
            <h2 id="approval-heading" className={partHeading}>Approval</h2>
            <p className="tabular-nums">
              Approved by {approval.approvedBy}, {formatDateTime(approval.approvedAt)}. Saved: net {formatMoney(approval.net)}, VAT to claim {formatMoney(approval.vat)}.
            </p>
            {approval.changedLater ? <p className="notice notice-warn">This record changed after it was approved. The saved amounts are not changed. Check whether they still hold.</p> : null}
          </section>
        ) : null}

        {invoice && invoice.creditNotes.length > 0 ? (
          <section aria-labelledby="credit-notes-heading">
            <h2 id="credit-notes-heading" className={partHeading}>Credit notes on this invoice</h2>
            <ul className="card mt-2 divide-y divide-line px-5 tabular-nums">
              {invoice.creditNotes.map((note) => (
                <li key={note.number} className="py-2.5">{note.number}, {formatDate(note.issueDate)}: net {formatMoney(note.net)}, VAT {formatMoney(note.vat)}</li>
              ))}
            </ul>
          </section>
        ) : null}

        {detail.couldBeCount > 0 ? (
          <section aria-labelledby="could-be-heading">
            <h2 id="could-be-heading" className={partHeading}>Invoices it could be</h2>
            <p className="mt-1 text-ink-2">
              {detail.couldBeCount > detail.couldBe.length
                ? `${detail.couldBe.length} of ${plural(detail.couldBeCount, 'invoice', 'invoices')} are shown.`
                : `${plural(detail.couldBeCount, 'invoice fits', 'invoices fit')}.`}{' '}
              Nothing is chosen for you, because the books stay the only source.
            </p>
            <div className="card mt-2 overflow-x-auto px-5 py-1">
              <table className="data-table">
                <thead>
                  <tr>
                    <th scope="col">Invoice</th>
                    <th scope="col">Date</th>
                    <th scope="col" className="num">Net left</th>
                    <th scope="col" className="num">VAT left</th>
                  </tr>
                </thead>
                <tbody>
                  {detail.couldBe.map((candidate) => (
                    <tr key={candidate.id}>
                      <th scope="row" className="number">{candidate.number}</th>
                      <td className="whitespace-nowrap">{formatDate(candidate.issueDate)}</td>
                      <td className="num">{formatMoney(candidate.netLeft)}</td>
                      <td className="num">{formatMoney(candidate.vatLeft)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>
        ) : null}
      </div>

      <div className="min-w-0 space-y-9">
        <section aria-labelledby="notes-heading" className="space-y-3">
          <h2 id="notes-heading" className={partHeading}>Notes</h2>
          {detail.notes.length === 0 ? <Empty>No note was written about this record.</Empty> : <NotesList notes={detail.notes} />}
          {preparer && record.result !== 'MATCHED' ? <NoteForm recordId={record.id} /> : null}
        </section>

        <section aria-labelledby="earlier-heading" className="space-y-3">
          <h2 id="earlier-heading" className={partHeading}>Earlier versions</h2>
          {detail.changes.length === 0 ? <Empty>No upload has changed this record since it was first added.</Empty> : <ChangesList changes={detail.changes} />}
        </section>
      </div>
    </div>
  );
}

/** The Record screen (R11, R22): both sides next to each other, the reason, notes and earlier versions. */
export function RecordScreen() {
  const { month = '', id = '' } = useParams();
  if (!isMonth(month)) return <NotAMonth />;
  if (!/^\d{1,15}$/.test(id)) {
    return (
      <Screen title="Not a record">
        <Empty>
          This address does not name a record. <Link to={`/months/${month}/records`} className="link">Go to the records of {formatMonth(month)}</Link>
        </Empty>
      </Screen>
    );
  }
  return <RecordLoaded month={month} id={Number(id)} />;
}

function RecordLoaded({ month, id }: { month: string; id: number }) {
  const query = useQuery({ queryKey: ['record', id], queryFn: () => getRecord(id), retry: false });
  const notFound = query.error instanceof ApiError && query.error.status === 404;
  const title = query.data ? `Record ${query.data.record.recordRef}` : 'Record';
  const record = query.data?.record;
  return (
    <Screen
      title={title}
      back={{ to: `/months/${month}/records`, words: `Back to the records of ${formatMonth(month)}` }}
      meta={record ? (
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5 pt-0.5">
          <ResultLabel outcome={record.result} />
          {record.approved ? <ResultLabel outcome="APPROVED" /> : null}
          <span className="text-ink-2">{record.supplierName}, TIN {record.supplierTin}</span>
          <span className="text-xs text-ink-3">Result of run {query.data?.run}</span>
        </div>
      ) : null}
    >
      {query.isPending ? <Loading what="the record" /> : null}
      {notFound ? (
        <Empty>
          <p>This record does not exist, or it was removed by a later upload.</p>
          <p className="mt-1">Search the <Link to="/history" className="link">History</Link> for its reference to see its earlier versions.</p>
        </Empty>
      ) : query.isError ? (
        <QueryError error={query.error} what="The record" onRetry={() => void query.refetch()} />
      ) : null}
      {query.data ? <Loaded detail={query.data} /> : null}
    </Screen>
  );
}
