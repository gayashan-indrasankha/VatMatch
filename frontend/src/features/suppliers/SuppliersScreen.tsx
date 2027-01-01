import { useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router';
import { useMe } from '../../app/session';
import { getSupplierList, listSuppliers, supplierCsvAddress } from '../../api/client';
import type { SupplierToAsk } from '../../api/types';
import { Icon } from '../../ui/icons';
import { agree, formatDate, formatMoney, formatMonth, isMonth, plural, somethingLeft } from '../../ui/money';
import { ResultLabel } from '../../ui/ResultLabel';
import { OfMonth, Screen, partHeading } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

/**
 * A row has two lines: the two sides next to each other, and below them what to check. The rows are laid out as a grid,
 * so the roles of the table are written down for browsers that would forget them.
 */
const COLUMNS = 'grid grid-cols-[7.5rem_minmax(9.25rem,1.4fr)_6rem_minmax(6.5rem,1fr)_minmax(6rem,0.9fr)_minmax(10rem,1.4fr)_minmax(6.5rem,1fr)_minmax(5.5rem,0.9fr)]';
const amount = 'text-right whitespace-nowrap';

/** An amount of the supplier. It is marked where it differs from the amount of the record by more than the rules accept, or when nothing is left on the invoice. */
function Theirs({ amount: theirs, yours, left }: { amount: string | null; yours: string; left: boolean }) {
  if (theirs === null) return <span className="text-ink-3">None</span>;
  return <span className={left && agree(theirs, yours) ? '' : '-mx-1 rounded-sm bg-red-soft px-1 font-semibold text-red-ink'}>{formatMoney(theirs)}</span>;
}

const isLeft = (row: SupplierToAsk['records'][number]) => row.supplierNet !== null && row.supplierVat !== null && somethingLeft(row.supplierNet, row.supplierVat);

function SupplierBlock({ month, supplier }: { month: string; supplier: SupplierToAsk }) {
  const headingId = `supplier-${supplier.supplierTin}`;
  const heading = 'pb-2 text-left text-xs font-semibold text-ink-2 pr-3';
  return (
    <section aria-labelledby={headingId} className="card">
      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-2 rounded-t-lg border-b border-line bg-canvas px-3 py-2.5">
        <h2 id={headingId} className={partHeading}>
          {supplier.supplierName} <span className="font-sans text-xs font-normal text-ink-2">(TIN {supplier.supplierTin}, {plural(supplier.records.length, 'record', 'records')})</span>
        </h2>
        <a href={supplierCsvAddress(month, supplier.supplierTin)} download className="link-quiet inline-flex items-center gap-1.5 text-xs">
          <Icon name="download" className="size-3.5" />
          <span>Download{' '}<span className="sr-only">the list of {supplier.supplierName} as CSV</span></span>
        </a>
      </div>
      <div className="overflow-x-auto">
        <table role="table" className="block min-w-[59rem] text-sm tabular-nums">
          <caption className="sr-only">What {supplier.supplierName} has to check</caption>
          <thead role="rowgroup" className="block">
            <tr role="row" className={`${COLUMNS} relative items-end border-b border-control/50 px-3 pt-3`}>
              <th role="columnheader" scope="col" className={heading}>Record</th>
              <th role="columnheader" scope="col" className={heading}>Invoice number in your records</th>
              <th role="columnheader" scope="col" className={heading}>Date</th>
              <th role="columnheader" scope="col" className={`${heading} text-right`}>Net</th>
              <th role="columnheader" scope="col" className={`${heading} text-right`}>VAT</th>
              <th role="columnheader" scope="col" className={`${heading} pl-6`}>Supplier's invoice number</th>
              <th role="columnheader" scope="col" className={`${heading} text-right`}>Supplier's net</th>
              <th role="columnheader" scope="col" className={`${heading} pr-0! text-right`}>Supplier's VAT</th>
              <th role="columnheader" scope="col" className="sr-only">What to check</th>
            </tr>
          </thead>
          <tbody role="rowgroup" className="block">
            {supplier.records.map((row) => (
              <tr role="row" key={row.recordRef} className={`${COLUMNS} border-b border-line px-3 py-3 last:border-b-0`}>
                <th role="rowheader" scope="row" className="row-span-2 pr-3 text-left font-semibold whitespace-nowrap">{row.recordRef}</th>
                <td role="cell" className="number pr-3 wrap-anywhere">{row.invoiceNumber}</td>
                <td role="cell" className="whitespace-nowrap text-ink-2">{formatDate(row.invoiceDate)}</td>
                <td role="cell" className={`${amount} pr-3`}>{formatMoney(row.net)}</td>
                <td role="cell" className={`${amount} pr-3`}>{formatMoney(row.vat)}</td>
                <td role="cell" className={`pr-3 pl-6 ${row.supplierInvoiceNumber === null ? 'text-ink-3' : 'number wrap-anywhere'}`}>{row.supplierInvoiceNumber ?? 'Not reported'}</td>
                <td role="cell" className={`${amount} pr-3`}><Theirs amount={row.supplierNet} yours={row.net} left={isLeft(row)} /></td>
                <td role="cell" className={amount}><Theirs amount={row.supplierVat} yours={row.vat} left={isLeft(row)} /></td>
                <td role="cell" className="col-start-2 col-end-[-1] mt-2 grid grid-cols-[12rem_1fr] items-start">
                  <span><ResultLabel outcome={row.result} /></span> <span className="pt-px text-ink-2">{row.message}</span>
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
    <Screen title={`Suppliers, ${formatMonth(month)}`} heading={<OfMonth what="Suppliers" month={formatMonth(month)} />}>
      <p className="max-w-3xl text-ink-2">
        The records that each supplier has not reported or where the amounts differ. Records where only your own books miss a credit note are not here, because the supplier has nothing to check.
      </p>
      <form className="mt-6 mb-5 flex flex-wrap items-end gap-3" onSubmit={(event) => event.preventDefault()}>
        <label className="flex min-w-0 flex-col gap-1.5 max-sm:w-full">
          <span className="label">Supplier</span>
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
            className="field sm:w-72"
          >
            <option value="">All suppliers</option>
            {names.data?.map((entry) => <option key={entry.supplierTin} value={entry.supplierTin}>{entry.supplierName}</option>)}
            {supplier && names.data && !names.data.some((entry) => entry.supplierTin === supplier) ? <option value={supplier}>TIN {supplier}</option> : null}
          </select>
        </label>
        <a href={supplierCsvAddress(month, supplier)} download className="btn btn-secondary">
          <Icon name="download" />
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
            <p>No supplier has anything to check in {formatMonth(month)}. {approver ? 'A preparer uploads purchase records and supplier invoices' : 'Upload purchase records and supplier invoices'} on the <Link to="/imports" className="link">Imports</Link> screen, or look at the <Link to={`/months/${month}/records`} className="link">records</Link>.</p>
          )}
        </Empty>
      ) : null}
      {list.data && list.data.length > 0 ? (
        <>
          <p className="mb-3 text-ink-2 tabular-nums" aria-live="polite">{plural(list.data.length, 'supplier', 'suppliers')} with {plural(total, 'record', 'records')} to check. The download has these rows.</p>
          <div className="space-y-5">
            {list.data.map((entry) => <SupplierBlock key={entry.supplierTin} month={month} supplier={entry} />)}
          </div>
        </>
      ) : null}
    </Screen>
  );
}
