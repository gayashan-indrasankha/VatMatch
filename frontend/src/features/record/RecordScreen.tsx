import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router';
import { ApiError, getRecord } from '../../api/client';
import type { Invoice, RecordDetail } from '../../api/types';
import { formatCents, formatDate, formatDateTime, formatMoney, formatMonth, isMonth, plural, toCents } from '../../ui/money';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';
import { useMe } from '../../app/session';
import { NoteForm } from './NoteForm';
import { ChangesList, NotesList } from '../../ui/Versions';

const link = 'text-blue-900 underline hover:bg-blue-50';
const cell = 'px-3 py-1.5 text-right tabular-nums whitespace-nowrap';

/** "(7,200.00 less 900.00)" when credit notes took something off the invoice. */
function less(original: string, left: string) {
  const taken = toCents(original) - toCents(left);
  return taken === 0 ? null : `(${formatMoney(original).replace('Rs ', '')} less ${formatCents(taken).replace('Rs ', '')})`;
}

function Sides({ detail, invoice }: { detail: RecordDetail; invoice: Invoice | null }) {
  const { record } = detail;
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[34rem] text-sm">
        <caption className="pb-1 text-left text-base font-semibold">Your record and the supplier's invoice</caption>
        <thead className="text-left text-slate-700">
          <tr>
            <td className="py-1"><span className="sr-only">Field</span></td>
            <th scope="col" className="px-3 text-right font-medium">Your books</th>
            <th scope="col" className="px-3 text-right font-medium">Supplier, after credit notes</th>
          </tr>
        </thead>
        <tbody>
          <tr className="border-t border-slate-200">
            <th scope="row" className="py-1.5 text-left font-medium">Invoice number</th>
            <td className={cell}>{record.invoiceNumber}</td>
            <td className={cell}>{invoice ? invoice.number : 'No invoice'}</td>
          </tr>
          <tr className="border-t border-slate-200">
            <th scope="row" className="py-1.5 text-left font-medium">Date</th>
            <td className={cell}>{formatDate(record.invoiceDate)}</td>
            <td className={cell}>{invoice ? formatDate(invoice.issueDate) : 'No invoice'}</td>
          </tr>
          <tr className="border-t border-slate-200">
            <th scope="row" className="py-1.5 text-left font-medium">Net</th>
            <td className={cell}>{formatMoney(record.net)}</td>
            <td className={cell}>{invoice ? <>{formatMoney(invoice.netLeft)} <span className="text-slate-700">{less(invoice.net, invoice.netLeft)}</span></> : 'No invoice'}</td>
          </tr>
          <tr className="border-t border-slate-200">
            <th scope="row" className="py-1.5 text-left font-medium">VAT</th>
            <td className={cell}>{formatMoney(record.vat)}</td>
            <td className={cell}>{invoice ? <>{formatMoney(invoice.vatLeft)} <span className="text-slate-700">{less(invoice.vat, invoice.vatLeft)}</span></> : 'No invoice'}</td>
          </tr>
        </tbody>
      </table>
    </div>
  );
}

function Loaded({ detail }: { detail: RecordDetail }) {
  const { record, invoice, approval } = detail;
  const preparer = useMe().data?.role === 'PREPARER';
  return (
    <>
      <div className="flex flex-wrap items-center gap-2">
        <ResultLabel outcome={record.result} />
        {record.approved ? <ResultLabel outcome="APPROVED" /> : null}
        <span className="text-sm text-slate-700">Result of run {detail.run}</span>
      </div>
      <p>{record.message}</p>
      <p className="text-sm">
        {record.supplierName}, supplier TIN {record.supplierTin}.{' '}
        {record.vatToClaim === null ? 'There is no VAT to claim for this record.' : `VAT to claim: ${formatMoney(record.vatToClaim)}. This is the supplier's VAT, not yours.`}
      </p>

      <Sides detail={detail} invoice={invoice} />

      {invoice && invoice.creditNotes.length > 0 ? (
        <section aria-labelledby="credit-notes-heading" className="space-y-1">
          <h2 id="credit-notes-heading" className="text-base font-semibold">Credit notes on this invoice</h2>
          <ul className="list-disc pl-5 text-sm">
            {invoice.creditNotes.map((note) => (
              <li key={note.number}>{note.number}, {formatDate(note.issueDate)}: net {formatMoney(note.net)}, VAT {formatMoney(note.vat)}</li>
            ))}
          </ul>
        </section>
      ) : null}

      {detail.usedBy ? (
        <p className="text-sm">The supplier's invoice is already used by record {detail.usedBy}, so this one cannot take it.</p>
      ) : null}

      {detail.couldBeCount > 0 ? (
        <section aria-labelledby="could-be-heading" className="space-y-1">
          <h2 id="could-be-heading" className="text-base font-semibold">Invoices it could be</h2>
          <p className="text-sm">
            {detail.couldBeCount > detail.couldBe.length
              ? `${detail.couldBe.length} of ${plural(detail.couldBeCount, 'invoice', 'invoices')} are shown.`
              : `${plural(detail.couldBeCount, 'invoice', 'invoices')} fit.`}{' '}
            Nothing is chosen for you, because the books stay the only source.
          </p>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[34rem] text-sm">
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 font-medium">Invoice</th>
                  <th scope="col" className="px-2 font-medium">Date</th>
                  <th scope="col" className="px-2 text-right font-medium">Net left</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT left</th>
                </tr>
              </thead>
              <tbody>
                {detail.couldBe.map((candidate) => (
                  <tr key={candidate.id} className="border-t border-slate-200">
                    <th scope="row" className="py-1 text-left font-normal">{candidate.number}</th>
                    <td className="px-2">{formatDate(candidate.issueDate)}</td>
                    <td className="px-2 text-right tabular-nums">{formatMoney(candidate.netLeft)}</td>
                    <td className="px-2 text-right tabular-nums">{formatMoney(candidate.vatLeft)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ) : null}

      {approval ? (
        <section aria-labelledby="approval-heading" className="space-y-1">
          <h2 id="approval-heading" className="text-base font-semibold">Approval</h2>
          <p className="text-sm">
            Approved by {approval.approvedBy}, {formatDateTime(approval.approvedAt)}. Saved: net {formatMoney(approval.net)}, VAT to claim {formatMoney(approval.vat)}.
          </p>
          {approval.changedLater ? <p className="text-sm font-medium text-amber-900">This record changed after it was approved. The saved amounts are not changed. Check whether they still hold.</p> : null}
        </section>
      ) : null}

      <section aria-labelledby="notes-heading" className="space-y-1">
        <h2 id="notes-heading" className="text-base font-semibold">Notes</h2>
        {detail.notes.length === 0 ? <Empty>No note was written about this record.</Empty> : <NotesList notes={detail.notes} />}
        {preparer && record.result !== 'MATCHED' ? <NoteForm recordId={record.id} /> : null}
      </section>

      <section aria-labelledby="earlier-heading" className="space-y-1">
        <h2 id="earlier-heading" className="text-base font-semibold">Earlier versions</h2>
        {detail.changes.length === 0 ? <Empty>No upload has changed this record since it was first added.</Empty> : <ChangesList changes={detail.changes} />}
      </section>
    </>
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
          This address does not name a record. <Link to={`/months/${month}/records`} className={link}>Go to the records of {formatMonth(month)}</Link>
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
  return (
    <Screen title={title}>
      <p className="text-sm">
        <Link to={`/months/${month}/records`} className={link}>Back to the records of {formatMonth(month)}</Link>
      </p>
      {query.isPending ? <Loading what="the record" /> : null}
      {notFound ? (
        <Empty>
          <p>This record does not exist, or it was removed by a later upload.</p>
          <p className="mt-1">Search the <Link to="/history" className={link}>History</Link> for its reference to see its earlier versions.</p>
        </Empty>
      ) : query.isError ? (
        <QueryError error={query.error} what="The record" onRetry={() => void query.refetch()} />
      ) : null}
      {query.data ? <Loaded detail={query.data} /> : null}
    </Screen>
  );
}
