import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router';
import { getOverview } from '../../api/client';
import { useMe } from '../../app/session';
import type { Import, Overview, Result, Role } from '../../api/types';
import { formatCount, formatMoney, formatMonth, isMonth, plural } from '../../ui/money';
import { Icon } from '../../ui/icons';
import { Money } from '../../ui/MoneyCell';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen, partHeading } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

const MISMATCHES: Result[] = ['AMOUNT_DIFFERS', 'POSSIBLE_DUPLICATE', 'NOT_REPORTED', 'UNCLEAR'];

const recordsLink = (month: string, params: [string, string][]) => `/months/${month}/records?${new URLSearchParams(params)}`;

/** One of the three groups that every record of the month is in: its VAT, and the records behind it. */
function Group({ name, colour, to, records, vat, note }: { name: string; colour: string; to: string; records: number; vat: string; note: string }) {
  return (
    <tr role="row" className="flex flex-col border-line py-4 max-sm:not-last:border-b max-sm:last:pb-0 sm:border-l sm:py-1 sm:pr-4 sm:pl-5 sm:first:border-l-0 sm:first:pl-0">
      <th role="rowheader" scope="row" className="flex items-center gap-2 text-left font-semibold">
        <span aria-hidden="true" className={`size-2.5 rounded-[2px] ${colour}`} />{name}
      </th>
      <td role="cell" className="order-3 mt-1 text-ink-2">
        <Link to={to} className="link">{plural(records, 'record', 'records')}</Link>
        <span className="mt-1 block text-xs text-ink-3">{note}</span>
      </td>
      <td role="cell" className="order-2 mt-1.5 font-display text-[1.625rem] leading-8 font-semibold tracking-[-0.015em] whitespace-nowrap tabular-nums">{formatMoney(vat)}</td>
    </tr>
  );
}

/**
 * Where the month stands. The bar shows how the records are split, in the order and the colours of the three groups below it, which name
 * the numbers. The groups are a table that is laid out in columns, so the roles are written down for browsers that would forget them.
 */
function Standing({ month, data }: { month: string; data: Overview }) {
  const groups = [
    { name: 'Approved', colour: 'bg-green', ...data.approved, note: 'VAT that was saved', params: [['approved', 'true']] },
    { name: 'Waiting for approval', colour: 'bg-amber', ...data.waitingForApproval, note: "VAT to claim, from the suppliers' documents", params: [['result', 'MATCHED'], ['approved', 'false']] },
    { name: 'In mismatches', colour: 'bg-red', ...data.mismatches, note: 'Your own VAT', params: MISMATCHES.map((r) => ['result', r]).concat([['approved', 'false']]) },
  ];
  return (
    <div className="card p-5">
      <div aria-hidden="true" className="mb-4 flex h-3 gap-0.5 overflow-hidden rounded-[3px]">
        {groups.filter((group) => group.records > 0).map((group) => <span key={group.name} className={`min-w-1 ${group.colour}`} style={{ flexGrow: group.records, flexBasis: 0 }} />)}
      </div>
      <table role="table" className="block w-full">
        <caption className="sr-only">Your records</caption>
        <thead role="rowgroup" className="sr-only">
          <tr role="row"><th role="columnheader" scope="col">Group</th><th role="columnheader" scope="col">Records</th><th role="columnheader" scope="col">VAT</th></tr>
        </thead>
        <tbody role="rowgroup" className="grid sm:grid-cols-3">
          {groups.map((group) => <Group key={group.name} name={group.name} colour={group.colour} to={recordsLink(month, group.params as [string, string][])} records={group.records} vat={group.vat} note={group.note} />)}
        </tbody>
      </table>
    </div>
  );
}

function Mismatches({ month, data }: { month: string; data: Overview }) {
  const byResult = new Map(data.results.map((entry) => [entry.result, entry]));
  const diff = data.amountDiffers;
  const ofKind = (kind: string) => recordsLink(month, [['result', 'AMOUNT_DIFFERS'], ['approved', 'false'], ['difference', kind]]);
  return (
    <div className="card self-start overflow-x-auto px-5 pt-4 pb-2">
      <table className="data-table">
        <caption className={`${partHeading} pb-1.5 text-left`}>Mismatches by result</caption>
        <thead>
          <tr>
            <th scope="col">Result</th>
            <th scope="col" className="num">Records</th>
            <th scope="col" className="num">Your own VAT</th>
          </tr>
        </thead>
        <tbody>
          {MISMATCHES.map((result) => {
            const entry = byResult.get(result);
            if (!entry) return null;
            return (
              <tr key={result}>
                <th scope="row">
                  <ResultLabel outcome={result} />
                  {result === 'AMOUNT_DIFFERS' ? (
                    <span className="mt-1.5 block text-xs text-ink-2">
                      Kind of difference:{' '}
                      <Link className="link" to={ofKind('NET')}>net {diff.net}</Link>,{' '}
                      <Link className="link" to={ofKind('VAT')}>VAT {diff.vat}</Link>,{' '}
                      <Link className="link" to={ofKind('BOTH')}>both {diff.both}</Link>
                    </span>
                  ) : null}
                </th>
                <td className="num"><Link to={recordsLink(month, [['result', result], ['approved', 'false']])} className="link">{plural(entry.records, 'record', 'records')}</Link></td>
                <td><Money amount={entry.vat} /></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** Lists that are not one of the results of this month, each with what it means. */
function Elsewhere({ month, data }: { month: string; data: Overview }) {
  const item = 'py-3';
  const note = 'mt-0.5 text-xs text-ink-3';
  return (
    <section aria-labelledby="elsewhere" className="card px-5 pt-4 pb-2">
      <h2 id="elsewhere" className={partHeading}>Other things to look at</h2>
      <ul className="mt-1 divide-y divide-line tabular-nums">
        <li className={item}>
          <Link to="/unrecorded" className="link-quiet">
            Not in your records: {formatCount(data.unrecordedInvoices.invoices)} invoices, {formatMoney(data.unrecordedInvoices.vat)} VAT
          </Link>
          <p className={note}>Suppliers reported them, but your books do not have them. All months.</p>
        </li>
        <li className={item}>
          <Link to="/unrecorded#credit-notes" className="link-quiet">Credit notes waiting: {formatCount(data.waitingCreditNotes)}</Link>
          <p className={note}>Each one takes effect when its invoice arrives. All months.</p>
        </li>
        <li className={item}>
          <Link to={`/months/${month}/changed-later`} className="link-quiet">Approved, changed later: {formatCount(data.changedLater)}</Link>
          <p className={note}>A credit note came after the approval, so the claim may need an adjustment.</p>
        </li>
      </ul>
    </section>
  );
}

function LatestUploads({ uploads }: { uploads: Import[] }) {
  return (
    <section aria-labelledby="uploads" className="card px-5 pt-4 pb-2">
      <h2 id="uploads" className={partHeading}>Latest uploads</h2>
      {uploads.length === 0 ? (
        <p className="mt-1 pb-2 text-ink-2">Nothing was uploaded for this month yet.</p>
      ) : (
        <ul className="mt-1 divide-y divide-line">
          {uploads.map((upload) => (
            <li key={upload.id}>
              <Link to="/imports" className="group block py-3 wrap-anywhere">
                <span>{upload.kind === 'PURCHASES' ? 'Purchase records' : 'Supplier invoices'}:</span>{' '}
                <span className="font-semibold text-blue-ink group-hover:underline">{upload.fileName}</span>
                <span className="sr-only">, </span>
                <span className="mt-0.5 block text-xs text-ink-3 tabular-nums">run {upload.run}, {formatCount(upload.added)} added, {formatCount(upload.changed)} changed, {formatCount(upload.removed)} removed{upload.rejected > 0 ? <span className="font-semibold text-red-ink">, {formatCount(upload.rejected)} rejected</span> : null}</span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

/** What a person starts from here: a preparer uploads, an approver goes to the records that wait. */
function Actions({ month, role, waiting }: { month: string; role: Role; waiting: number }) {
  if (role === 'APPROVER') {
    return waiting > 0 ? <Link to={recordsLink(month, [['result', 'MATCHED'], ['approved', 'false']])} className="btn btn-primary">Check and approve</Link> : null;
  }
  // The Imports screen opens the right dialog.
  return (
    <>
      <Link to={`/imports?${new URLSearchParams({ upload: 'purchases', month })}`} className="btn btn-primary"><Icon name="imports" />Upload purchase records</Link>
      <Link to="/imports?upload=supplier" className="btn btn-secondary"><Icon name="imports" />Upload supplier invoices</Link>
    </>
  );
}

/** The Month screen (R10). Every number is a link to the records behind it. */
export function MonthScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <MonthLoaded month={month} /> : <NotAMonth />;
}

function MonthLoaded({ month }: { month: string }) {
  const role = useMe().data?.role;
  const preparer = role === 'PREPARER';
  const overview = useQuery({ queryKey: ['overview', month], queryFn: () => getOverview(month), retry: false });
  const data = overview.data;
  const empty = data !== undefined && data.waitingForApproval.records + data.approved.records + data.mismatches.records === 0;
  return (
    <Screen
      title={`Month, ${formatMonth(month)}`}
      heading={<><span className="sr-only">Month,</span> {formatMonth(month)}</>}
      meta={data && !empty ? <p className="text-xs text-ink-3">List from run {data.run}</p> : null}
      actions={data && role ? <Actions month={month} role={role} waiting={data.waitingForApproval.records} /> : null}
    >
      {overview.isPending ? <Loading what="the month" /> : null}
      {overview.isError ? <QueryError error={overview.error} what="This month" onRetry={() => void overview.refetch()} /> : null}
      {empty ? (
        <Empty>
          {preparer ? <>There are no records in this month yet. Upload purchase records on the <Link to="/imports" className="link">Imports</Link> screen to start.</> : <>There are no records in this month yet. A preparer uploads them on the <Link to="/imports" className="link">Imports</Link> screen.</>}
        </Empty>
      ) : null}
      {data && !empty ? (
        <div className="space-y-5">
          <Standing month={month} data={data} />
          <div className="grid gap-5 xl:grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)]">
            <Mismatches month={month} data={data} />
            <div className="space-y-5">
              <Elsewhere month={month} data={data} />
              <LatestUploads uploads={data.latestUploads} />
            </div>
          </div>
        </div>
      ) : null}
    </Screen>
  );
}
