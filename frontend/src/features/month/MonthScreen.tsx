import { useQuery } from '@tanstack/react-query';
import { Link, useParams } from 'react-router';
import { getOverview } from '../../api/client';
import { useMe } from '../../app/session';
import type { Import, Overview, Result } from '../../api/types';
import { formatMoney, formatMonth, isMonth } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen } from '../../ui/Screen';
import { Loading, NotAMonth, QueryError } from '../../ui/states';

const MISMATCHES: Result[] = ['AMOUNT_DIFFERS', 'POSSIBLE_DUPLICATE', 'NOT_REPORTED', 'UNCLEAR'];

const link = 'text-blue-900 underline hover:bg-blue-50';

const recordsLink = (month: string, params: [string, string][]) => `/months/${month}/records?${new URLSearchParams(params)}`;
const count = (n: number) => n.toLocaleString('en-US');

function Row({ label, to, records, vat, note }: { label: React.ReactNode; to: string; records: number; vat: string; note?: React.ReactNode }) {
  return (
    <tr className="border-t border-slate-200">
      <th scope="row" className="py-1.5 pr-3 text-left font-normal">
        {label}
        {note ? <span className="mt-0.5 block text-sm text-slate-700">{note}</span> : null}
      </th>
      <td className="px-2 text-right tabular-nums">
        <Link to={to} className={link}>
          {count(records)} <span className="sr-only">records</span>
        </Link>
      </td>
      <td className="pl-2"><Money amount={vat} /></td>
    </tr>
  );
}

function Table({ caption, vatHeading, children }: { caption: string; vatHeading: string; children: React.ReactNode }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <caption className="pb-1 text-left text-base font-semibold">{caption}</caption>
        <thead className="text-left text-slate-700">
          <tr>
            <th scope="col" className="py-1 font-medium"><span className="sr-only">Group</span></th>
            <th scope="col" className="px-2 text-right font-medium">Records</th>
            <th scope="col" className="pl-2 text-right font-medium">{vatHeading}</th>
          </tr>
        </thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

/** Links to the Imports screen, which opens the right dialog. Only a preparer can upload. */
function UploadLinks({ month }: { month: string }) {
  const button = 'inline-block rounded border border-blue-800 px-3 py-1 font-medium text-blue-900 hover:bg-blue-50';
  return (
    <p className="flex flex-wrap gap-2">
      <Link to={`/imports?${new URLSearchParams({ upload: 'purchases', month })}`} className={button}>Upload purchase records</Link>
      <Link to="/imports?upload=supplier" className={button}>Upload supplier invoices</Link>
    </p>
  );
}

function uploadLine(upload: Import) {
  const what = upload.kind === 'PURCHASES' ? 'Purchase records' : 'Supplier invoices';
  const rejected = upload.rejected > 0 ? `, ${upload.rejected} rejected` : '';
  return `${what}: ${upload.fileName}, run ${upload.run}, ${upload.added} added, ${upload.changed} changed, ${upload.removed} removed${rejected}`;
}

function MonthNumbers({ month, data }: { month: string; data: Overview }) {
  const byResult = new Map(data.results.map((entry) => [entry.result, entry]));
  const diff = data.amountDiffers;
  const recordsOf = (params: [string, string][]) => recordsLink(month, params);
  return (
    <div className="space-y-6">
      <p className="text-sm text-slate-700">List from run {data.run}</p>

      <Table caption="Your records" vatHeading="VAT">
        <Row
          label="Waiting for approval"
          to={recordsOf([['result', 'MATCHED'], ['approved', 'false']])}
          records={data.waitingForApproval.records}
          vat={data.waitingForApproval.vat}
          note="VAT to claim, from the suppliers' documents"
        />
        <Row
          label="Approved"
          to={recordsOf([['approved', 'true']])}
          records={data.approved.records}
          vat={data.approved.vat}
          note="VAT that was saved"
        />
        <Row
          label="In mismatches"
          to={recordsOf(MISMATCHES.map((r): [string, string] => ['result', r]).concat([['approved', 'false']]))}
          records={data.mismatches.records}
          vat={data.mismatches.vat}
          note="Your own VAT"
        />
      </Table>

      <Table caption="Mismatches by result" vatHeading="Your own VAT">
        {MISMATCHES.map((result) => {
          const entry = byResult.get(result);
          if (!entry) return null;
          return (
            <Row
              key={result}
              label={<ResultLabel outcome={result} />}
              to={recordsOf([['result', result], ['approved', 'false']])}
              records={entry.records}
              vat={entry.vat}
              note={
                result === 'AMOUNT_DIFFERS' ? (
                  <span>
                    Kind of difference:{' '}
                    <Link className={link} to={recordsOf([['result', result], ['approved', 'false'], ['difference', 'NET']])}>net {diff.net}</Link>,{' '}
                    <Link className={link} to={recordsOf([['result', result], ['approved', 'false'], ['difference', 'VAT']])}>VAT {diff.vat}</Link>,{' '}
                    <Link className={link} to={recordsOf([['result', result], ['approved', 'false'], ['difference', 'BOTH']])}>both {diff.both}</Link>
                  </span>
                ) : undefined
              }
            />
          );
        })}
      </Table>

      <section aria-labelledby="elsewhere" className="space-y-1">
        <h2 id="elsewhere" className="text-base font-semibold">Other things to look at</h2>
        <ul className="space-y-1 text-sm">
          <li>
            <Link to="/unrecorded" className={link}>
              Not in your records: {count(data.unrecordedInvoices.invoices)} invoices, {formatMoney(data.unrecordedInvoices.vat)} VAT
            </Link>
          </li>
          <li>
            <Link to="/unrecorded#credit-notes" className={link}>Credit notes waiting: {count(data.waitingCreditNotes)}</Link>
          </li>
          <li>
            <Link to={`/months/${month}/changed-later`} className={link}>Approved, changed later: {count(data.changedLater)}</Link>
          </li>
        </ul>
      </section>

      <section aria-labelledby="uploads" className="space-y-1">
        <h2 id="uploads" className="text-base font-semibold">Latest uploads</h2>
        {data.latestUploads.length === 0 ? (
          <p className="text-sm">Nothing was uploaded for this month yet.</p>
        ) : (
          <ul className="space-y-1 text-sm">
            {data.latestUploads.map((upload) => (
              <li key={upload.id}>
                <Link to="/imports" className={link}>{uploadLine(upload)}</Link>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}

/** The Month screen (R10). Every number is a link to the records behind it. */
export function MonthScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <MonthLoaded month={month} /> : <NotAMonth />;
}

function MonthLoaded({ month }: { month: string }) {
  const preparer = useMe().data?.role === 'PREPARER';
  const overview = useQuery({ queryKey: ['overview', month], queryFn: () => getOverview(month), retry: false });
  return (
    <Screen title={`Month, ${formatMonth(month)}`}>
      {preparer && overview.data ? <UploadLinks month={month} /> : null}
      {overview.isPending ? <Loading what="the month" /> : null}
      {overview.isError ? <QueryError error={overview.error} what="This month" onRetry={() => void overview.refetch()} /> : null}
      {overview.data ? (
        overview.data.waitingForApproval.records + overview.data.approved.records + overview.data.mismatches.records === 0 ? (
          <div className="rounded border border-dashed border-slate-400 p-4">
            {preparer ? <>There are no records in this month yet. Upload purchase records on the <Link to="/imports" className={link}>Imports</Link> screen to start.</> : <>There are no records in this month yet. A preparer uploads them on the <Link to="/imports" className={link}>Imports</Link> screen.</>}
          </div>
        ) : (
          <MonthNumbers month={month} data={overview.data} />
        )
      ) : null}
    </Screen>
  );
}
