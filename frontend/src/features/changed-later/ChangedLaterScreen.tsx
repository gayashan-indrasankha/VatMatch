import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router';
import { listChangedLater } from '../../api/client';
import { formatDateTime, formatMonth, isMonth, plural } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { Pager } from '../../ui/Pager';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

const SIZE = 50;
const link = 'text-blue-900 underline hover:bg-blue-50';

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
    <Screen title={`Approved, changed later, ${formatMonth(month)}`}>
      <p className="text-sm">
        A credit note came after these records were approved. The approval is kept as it was. The saved amounts below are what you claimed, and the amounts left are what the supplier's invoice has now. Adjust the claim by hand if it needs it.
      </p>
      <p className="text-sm"><Link to={`/months/${month}`} className={link}>Back to the month, {formatMonth(month)}</Link></p>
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
          <button type="button" onClick={() => goTo(pages - 1)} className="mt-2 rounded border border-slate-500 bg-white px-3 py-1 hover:bg-slate-100">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[48rem] text-sm">
              <caption className="sr-only">Approved records that need an adjustment</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">Record</th>
                  <th scope="col" className="px-2 font-medium">Supplier</th>
                  <th scope="col" className="px-2 font-medium">Invoice number in your records</th>
                  <th scope="col" className="px-2 text-right font-medium">Net approved</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT approved</th>
                  <th scope="col" className="px-2 text-right font-medium">Net left now</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT left now</th>
                  <th scope="col" className="px-2 font-medium">Approved</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((item) => (
                  <tr key={item.recordId} className="border-t border-slate-200 align-top">
                    <th scope="row" className="py-1.5 pr-2 text-left font-medium whitespace-nowrap">
                      <Link to={`/months/${item.month}/records/${item.recordId}`} className={link}>{item.recordRef}</Link>
                    </th>
                    <td className="px-2">{item.supplierName}</td>
                    <td className="px-2 whitespace-nowrap">{item.invoiceNumber}</td>
                    <td className="px-2"><Money amount={item.approvedNet} /></td>
                    <td className="px-2"><Money amount={item.approvedVat} /></td>
                    <td className="px-2"><Money amount={item.netLeft} /></td>
                    <td className="px-2"><Money amount={item.vatLeft} /></td>
                    <td className="px-2 whitespace-nowrap">{formatDateTime(item.approvedAt)}</td>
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
