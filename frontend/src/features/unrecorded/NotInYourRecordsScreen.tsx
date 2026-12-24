import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router';
import { listUnrecordedInvoices, listWaitingCreditNotes } from '../../api/client';
import { formatDate, formatMoney, plural } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { Pager } from '../../ui/Pager';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, QueryError } from '../../ui/states';

const SIZE = 50;
const link = 'text-blue-900 underline hover:bg-blue-50';
const control = 'rounded border border-slate-500 bg-white px-2 py-1';

const pageOf = (value: string | null) => {
  const page = Number(value ?? '0');
  return Number.isInteger(page) && page > 0 ? page : 0;
};

function Invoices({ onSettled }: { onSettled: () => void }) {
  const [params, setParams] = useSearchParams();
  const page = pageOf(params.get('page'));
  const supplierText = params.get('supplier') ?? '';
  const supplier = /^\d{9}$/.test(supplierText) ? supplierText : '';
  const searchText = params.get('search') ?? '';
  const search = searchText.length <= 40 ? searchText : '';
  const list = useQuery({ queryKey: ['unrecorded', page, supplier, search], queryFn: () => listUnrecordedInvoices(page, SIZE, supplier, search), retry: false });
  const filtered = supplier !== '' || search !== '';
  const [tin, setTin] = useState(supplier);
  const partialTin = tin !== '' && !/^\d{9}$/.test(tin);
  const pages = list.data ? Math.max(1, Math.ceil(list.data.total / list.data.size)) : 1;
  const settled = list.isSuccess || list.isError;
  useEffect(() => {
    if (settled) onSettled();
  }, [settled, onSettled]);
  const set = (name: string, value: string) =>
    setParams((current) => {
      const next = new URLSearchParams(current);
      if (value) next.set(name, value);
      else next.delete(name);
      if (name !== 'page') next.delete('page');
      return next;
    }, { replace: name !== 'page' });

  return (
    <section aria-labelledby="invoices-heading" className="space-y-2">
      <h2 id="invoices-heading" className="text-base font-semibold">Supplier invoices that fit none of your records</h2>
      <p className="text-sm text-slate-700">The supplier reported these invoices and still has VAT left on them, but no record of yours names them. Check whether a record is missing.</p>
      <div className="flex flex-wrap items-end gap-3">
        <div>
          <label htmlFor="unrecorded-search" className="block text-sm font-medium">Invoice number</label>
          <input id="unrecorded-search" className={control} maxLength={40} defaultValue={search} onChange={(event) => set('search', event.target.value.trim())} />
        </div>
        <div>
          <label htmlFor="unrecorded-supplier" className="block text-sm font-medium">Supplier TIN (9 digits)</label>
          <input id="unrecorded-supplier" className={control} inputMode="numeric" maxLength={9} defaultValue={supplier} value={tin} aria-describedby={partialTin ? 'unrecorded-tin-hint' : undefined} onChange={(event) => { const value = event.target.value.trim(); setTin(value); set('supplier', /^\d{9}$/.test(value) ? value : ''); }} />
          {partialTin ? <p id="unrecorded-tin-hint" className="max-w-xs text-sm text-slate-700">Not used yet. A TIN has 9 digits, so the list is not filtered by this supplier.</p> : null}
        </div>
      </div>
      {list.isPending ? <Loading what="the invoices" /> : null}
      {list.isError ? <QueryError error={list.error} what="The invoices" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'invoice', 'invoices')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => set('page', String(pages - 1))} className="mt-2 rounded bg-blue-800 px-3 py-1 font-medium text-white hover:bg-blue-900">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? (
        <Empty>
          {filtered ? 'No invoice fits this search. Clear the search to see all of them.' : <>Every supplier invoice fits a record. To add more, upload supplier invoices on the <Link to="/imports" className={link}>Imports</Link> screen.</>}
        </Empty>
      ) : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[52rem] text-sm">
              <caption className="sr-only">Supplier invoices that fit none of your records</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">Supplier</th>
                  <th scope="col" className="px-2 font-medium">Invoice</th>
                  <th scope="col" className="px-2 font-medium">Date</th>
                  <th scope="col" className="px-2 text-right font-medium">Net</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT left</th>
                  <th scope="col" className="pl-2 font-medium">Credit notes</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((invoice) => (
                  <tr key={invoice.id} className="border-t border-slate-200 align-top">
                    <th scope="row" className="py-1 pr-2 text-left font-normal">
                      {invoice.supplierName}
                      <span className="block text-slate-700">TIN {invoice.supplierTin}</span>
                    </th>
                    <td className="px-2 py-1">{invoice.number}</td>
                    <td className="px-2 py-1 whitespace-nowrap">{formatDate(invoice.issueDate)}</td>
                    <td className="px-2 py-1"><Money amount={invoice.net} /></td>
                    <td className="px-2 py-1"><Money amount={invoice.vat} /></td>
                    <td className="px-2 py-1"><Money amount={invoice.vatLeft} /></td>
                    <td className="pl-2 py-1">
                      {invoice.creditNotes.length === 0 ? 'None' : invoice.creditNotes.map((note) => <span key={note.number} className="block">{note.number}, {formatMoney(note.vat)}</span>)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={list.data.page} size={list.data.size} total={list.data.total} what="invoices" onPage={(next) => set('page', String(next))} />
        </>
      ) : null}
    </section>
  );
}

function CreditNotes({ ready }: { ready: boolean }) {
  const [params, setParams] = useSearchParams();
  const page = pageOf(params.get('notePage'));
  const list = useQuery({ queryKey: ['waiting-credit-notes', page], queryFn: () => listWaitingCreditNotes(page, SIZE), retry: false });
  const { hash } = useLocation();
  const [heading, setHeading] = useState<HTMLHeadingElement | null>(null);
  const pages = list.data ? Math.max(1, Math.ceil(list.data.total / list.data.size)) : 1;
  // The address ends in #credit-notes: go to the heading once the list above has its final height, and put the focus there.
  useEffect(() => {
    if (hash === '#credit-notes' && ready && heading) {
      heading.scrollIntoView?.();
      heading.focus();
    }
  }, [hash, ready, heading]);
  return (
    <section aria-labelledby="credit-notes" className="space-y-2">
      <h2 id="credit-notes" ref={setHeading} tabIndex={-1} className="text-base font-semibold">Credit notes that wait for their invoice</h2>
      <p className="text-sm text-slate-700">A credit note takes effect when the invoice it names arrives. Until then it changes no record.</p>
      {list.isPending ? <Loading what="the credit notes" /> : null}
      {list.isError ? <QueryError error={list.error} what="The credit notes" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'credit note', 'credit notes')}, on {plural(pages, 'page', 'pages')}.</p>
          <button
            type="button"
            onClick={() => setParams((current) => { const copy = new URLSearchParams(current); copy.set('notePage', String(pages - 1)); return copy; })}
            className="mt-2 rounded bg-blue-800 px-3 py-1 font-medium text-white hover:bg-blue-900"
          >
            Go to the last page
          </button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? <Empty>No credit note is waiting. Every credit note found its invoice.</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[52rem] text-sm">
              <caption className="sr-only">Credit notes that wait for their invoice</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">Supplier</th>
                  <th scope="col" className="px-2 font-medium">Credit note</th>
                  <th scope="col" className="px-2 font-medium">For invoice</th>
                  <th scope="col" className="px-2 font-medium">Date</th>
                  <th scope="col" className="px-2 text-right font-medium">Net</th>
                  <th scope="col" className="pl-2 text-right font-medium">VAT</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((note) => (
                  <tr key={`${note.supplierTin}|${note.number}`} className="border-t border-slate-200 align-top">
                    <th scope="row" className="py-1 pr-2 text-left font-normal">
                      {note.supplierName}
                      <span className="block text-slate-700">TIN {note.supplierTin}</span>
                    </th>
                    <td className="px-2 py-1">{note.number}</td>
                    <td className="px-2 py-1">{note.invoiceNumber}</td>
                    <td className="px-2 py-1 whitespace-nowrap">{formatDate(note.issueDate)}</td>
                    <td className="px-2 py-1"><Money amount={note.net} /></td>
                    <td className="pl-2 py-1"><Money amount={note.vat} /></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager
            page={list.data.page}
            size={list.data.size}
            total={list.data.total}
            what="credit notes"
            onPage={(next) => setParams((current) => { const copy = new URLSearchParams(current); copy.set('notePage', String(next)); return copy; })}
          />
        </>
      ) : null}
    </section>
  );
}

/** Supplier invoices that fit none of the records (R7), and credit notes that wait for their invoice (R5). Both are for all months. */
export function NotInYourRecordsScreen() {
  const [invoicesSettled, setInvoicesSettled] = useState(false);
  return (
    <Screen title="Not in your records">
      <p className="text-sm text-slate-700">These lists are for all months.</p>
      <Invoices onSettled={() => setInvoicesSettled(true)} />
      <CreditNotes ready={invoicesSettled} />
    </Screen>
  );
}
