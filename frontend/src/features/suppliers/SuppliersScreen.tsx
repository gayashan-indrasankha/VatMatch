import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router';
import { useMe } from '../../app/session';
import { getSupplierList, listSuppliers, supplierCsvAddress } from '../../api/client';
import type { SupplierToAsk } from '../../api/types';
import { formatDate, formatMonth, isMonth, plural } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

const link = 'text-blue-900 underline hover:bg-blue-50';
const control = 'rounded border border-slate-500 bg-white px-2 py-1';
const download = 'inline-block rounded border border-blue-800 px-3 py-1 font-medium text-blue-900 hover:bg-blue-50';

function SupplierBlock({ month, supplier }: { month: string; supplier: SupplierToAsk }) {
  const headingId = `supplier-${supplier.supplierTin}`;
  return (
    <section aria-labelledby={headingId} className="space-y-1">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 id={headingId} className="text-base font-semibold">
          {supplier.supplierName} <span className="font-normal text-slate-700">(TIN {supplier.supplierTin}, {plural(supplier.records.length, 'record', 'records')})</span>
        </h2>
        <a href={supplierCsvAddress(month, supplier.supplierTin)} download className={link}>Download the list of {supplier.supplierName} as CSV</a>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[56rem] text-sm">
          <caption className="sr-only">What {supplier.supplierName} has to check</caption>
          <thead className="text-left text-slate-700">
            <tr>
              <th scope="col" className="py-1 pr-2 font-medium">Record</th>
              <th scope="col" className="px-2 font-medium">Invoice number in your records</th>
              <th scope="col" className="px-2 font-medium">Date</th>
              <th scope="col" className="px-2 text-right font-medium">Net</th>
              <th scope="col" className="px-2 text-right font-medium">VAT</th>
              <th scope="col" className="px-2 font-medium">Supplier's invoice number</th>
              <th scope="col" className="px-2 text-right font-medium">Supplier's net</th>
              <th scope="col" className="px-2 text-right font-medium">Supplier's VAT</th>
              <th scope="col" className="px-2 font-medium">What to check</th>
            </tr>
          </thead>
          <tbody>
            {supplier.records.map((row) => (
              <tr key={row.recordRef} className="border-t border-slate-200 align-top">
                <th scope="row" className="py-1.5 pr-2 text-left font-medium whitespace-nowrap">{row.recordRef}</th>
                <td className="px-2 whitespace-nowrap">{row.invoiceNumber}</td>
                <td className="px-2 whitespace-nowrap">{formatDate(row.invoiceDate)}</td>
                <td className="px-2"><Money amount={row.net} /></td>
                <td className="px-2"><Money amount={row.vat} /></td>
                <td className="px-2 whitespace-nowrap">{row.supplierInvoiceNumber ?? 'Not reported'}</td>
                <td className="px-2">{row.supplierNet === null ? <span className="block text-right">None</span> : <Money amount={row.supplierNet} />}</td>
                <td className="px-2">{row.supplierVat === null ? <span className="block text-right">None</span> : <Money amount={row.supplierVat} />}</td>
                <td className="px-2">
                  <ResultLabel outcome={row.result} /> <span className="block">{row.message}</span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

/** The Suppliers screen (R12): what each supplier has to check, and the same list as a download. */
export function SuppliersScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <SuppliersLoaded month={month} /> : <NotAMonth />;
}

function SuppliersLoaded({ month }: { month: string }) {
  const approver = useMe().data?.role === 'APPROVER';
  const [params, setParams] = useSearchParams();
  const asked = params.get('supplier') ?? '';
  const supplier = /^\d{9}$/.test(asked) ? asked : '';
  const list = useQuery({ queryKey: ['supplier-list', month, supplier], queryFn: () => getSupplierList(month, supplier), retry: false });
  const names = useQuery({ queryKey: ['suppliers', month], queryFn: () => listSuppliers(month), retry: false });
  const total = list.data?.reduce((sum, entry) => sum + entry.records.length, 0) ?? 0;
  return (
    <Screen title={`Suppliers, ${formatMonth(month)}`}>
      <p className="text-sm">
        The records that each supplier has not reported or where the amounts differ. Records where only your own books miss a credit note are not here, because the supplier has nothing to check.
      </p>
      <form className="flex flex-wrap items-end gap-3 text-sm" onSubmit={(event) => event.preventDefault()}>
        <label className="flex flex-col gap-0.5">
          Supplier
          <select
            value={supplier}
            onChange={(event) =>
              setParams((current) => {
                const next = new URLSearchParams(current);
                if (event.target.value) next.set('supplier', event.target.value);
                else next.delete('supplier');
                return next;
              })
            }
            className={control}
          >
            <option value="">All suppliers</option>
            {names.data?.map((entry) => <option key={entry.supplierTin} value={entry.supplierTin}>{entry.supplierName}</option>)}
            {supplier && names.data && !names.data.some((entry) => entry.supplierTin === supplier) ? <option value={supplier}>TIN {supplier}</option> : null}
          </select>
        </label>
        <a href={supplierCsvAddress(month, supplier)} download className={download}>
          {supplier ? 'Download this supplier as CSV' : 'Download all suppliers as CSV'}
        </a>
      </form>
      {list.isPending ? <Loading what="the suppliers" /> : null}
      {list.isError ? <QueryError error={list.error} what="The suppliers" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.length === 0 ? (
        <Empty>
          {supplier ? (
            <p>This supplier has nothing to check in {formatMonth(month)}. Choose all suppliers to see the others.</p>
          ) : (
            <p>No supplier has anything to check in {formatMonth(month)}. {approver ? 'A preparer uploads purchase records and supplier invoices' : 'Upload purchase records and supplier invoices'} on the <Link to="/imports" className={link}>Imports</Link> screen, or look at the <Link to={`/months/${month}/records`} className={link}>records</Link>.</p>
          )}
        </Empty>
      ) : null}
      {list.data && list.data.length > 0 ? (
        <>
          <p className="text-sm" aria-live="polite">{plural(list.data.length, 'supplier', 'suppliers')} with {plural(total, 'record', 'records')} to check. The download has these rows.</p>
          <div className="space-y-5">
            {list.data.map((entry) => <SupplierBlock key={entry.supplierTin} month={month} supplier={entry} />)}
          </div>
        </>
      ) : null}
    </Screen>
  );
}
