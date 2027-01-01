import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router';
import { listChangedLater } from '../../api/client';
import { formatDateTime, formatMonth, isMonth, plural } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { Pager } from '../../ui/Pager';
import { OfMonth, Screen } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

const SIZE = 50;

/** Approved records whose supplier invoice changed after the approval (R16). The approval itself stays as it was. */
export function ChangedLaterScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <Loaded month={month} /> : <NotAMonth />;
}

function Loaded({ month }: { month: string }) {
  const [params, setParams] = useSearchParams();
  const asked = Number(params.get('page') ?? '0');
  const page = Number.isInteger(asked) && asked > 0 ? asked : 0;
  const list = useQuery({ queryKey: ['changed-later', month, page, SIZE], queryFn: () => listChangedLater(month, page, SIZE), retry: false });
  const goTo = (next: number) => setParams((current) => { const copy = new URLSearchParams(current); copy.set('page', String(next)); return copy; });
  const pages = list.data ? Math.max(1, Math.ceil(list.data.total / list.data.size)) : 1;
  return (
    <Screen
      title={`Approved, changed later, ${formatMonth(month)}`}
      heading={<OfMonth what="Approved, changed later" month={formatMonth(month)} />}
      back={{ to: `/months/${month}`, words: `Back to the month, ${formatMonth(month)}` }}
    >
      <p className="mb-5 max-w-3xl text-ink-2">
        A credit note came after these records were approved. The approval is kept as it was. The saved amounts below are what you claimed, and the amounts left are what the supplier's invoice has now. Adjust the claim by hand if it needs it.
      </p>
      {list.isPending ? <Loading what="the approved records that changed" /> : null}
      {list.isError ? <QueryError error={list.error} what="The approved records that changed" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.total === 0 ? (
        <Empty>
          <p>No approved record of {formatMonth(month)} has changed since it was approved. Nothing needs an adjustment.</p>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'record', 'records')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => goTo(pages - 1)} className="btn btn-secondary btn-small mt-3">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="list-box card">
            <table className="data-table data-list">
              <caption className="sr-only">Approved records that need an adjustment</caption>
              <thead>
                <tr>
                  <th scope="col">Record</th>
                  <th scope="col">Supplier</th>
                  <th scope="col">Invoice number in your records</th>
                  <th scope="col" className="num">Net approved</th>
                  <th scope="col" className="num">VAT approved</th>
                  <th scope="col" className="num">Net left now</th>
                  <th scope="col" className="num">VAT left now</th>
                  <th scope="col">Approved</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((item) => (
                  <tr key={item.recordId}>
                    <th scope="row" className="whitespace-nowrap">
                      <Link to={`/months/${item.month}/records/${item.recordId}`} className="link-quiet">{item.recordRef}</Link>
                    </th>
                    <td>{item.supplierName}</td>
                    <td className="number min-w-37 wrap-anywhere">{item.invoiceNumber}</td>
                    <td><Money amount={item.approvedNet} /></td>
                    <td><Money amount={item.approvedVat} /></td>
                    <td className="bg-amber-soft font-semibold"><Money amount={item.netLeft} /></td>
                    <td className="bg-amber-soft font-semibold"><Money amount={item.vatLeft} /></td>
                    <td className="whitespace-nowrap text-ink-2">{formatDateTime(item.approvedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={list.data.page} size={list.data.size} total={list.data.total} what="records" onPage={goTo} />
        </>
      ) : null}
    </Screen>
  );
}
