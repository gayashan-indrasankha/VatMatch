import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router';
import { listUnrecordedInvoices, listWaitingCreditNotes } from '../../api/client';
import { formatDate, formatMoney, plural } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { Pager } from '../../ui/Pager';
import { Screen, partHeading } from '../../ui/Screen';
import { Empty, Loading, QueryError } from '../../ui/states';

const SIZE = 50;
const about = 'mt-1 max-w-3xl text-ink-2';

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
    <section aria-labelledby="invoices-heading">
      <h2 id="invoices-heading" className={partHeading}>Supplier invoices that fit none of your records</h2>
      <p className={about}>The supplier reported these invoices and still has VAT left on them, but no record of yours names them. Check whether a record is missing.</p>
      <div className="my-4 flex flex-wrap items-start gap-3">
        <div className="flex flex-col gap-1.5 max-sm:w-full">
          <label htmlFor="unrecorded-search" className="label">Invoice number</label>
          <input id="unrecorded-search" className="field sm:w-60" maxLength={40} defaultValue={search} onChange={(event) => set('search', event.target.value.trim())} />
        </div>
        <div className="flex flex-col gap-1.5 max-sm:w-full">
          <label htmlFor="unrecorded-supplier" className="label">Supplier TIN (9 digits)</label>
          <input id="unrecorded-supplier" className="field sm:w-60" inputMode="numeric" maxLength={9} value={tin} aria-describedby={partialTin ? 'unrecorded-tin-hint' : undefined} onChange={(event) => { const value = event.target.value.trim(); setTin(value); set('supplier', /^\d{9}$/.test(value) ? value : ''); }} />
          {partialTin ? <p id="unrecorded-tin-hint" className="max-w-60 text-xs text-ink-2">Not used yet. A TIN has 9 digits, so the list is not filtered by this supplier.</p> : null}
        </div>
      </div>
      {list.isPending ? <Loading what="the invoices" /> : null}
      {list.isError ? <QueryError error={list.error} what="The invoices" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'invoice', 'invoices')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => set('page', String(pages - 1))} className="btn btn-secondary btn-small mt-3">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? (
        <Empty>
          {filtered ? 'No invoice fits this search. Clear the search to see all of them.' : <>Every supplier invoice fits a record. To add more, upload supplier invoices on the <Link to="/imports" className="link">Imports</Link> screen.</>}
        </Empty>
      ) : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="list-box card">
            <table className="data-table data-list">
              <caption className="sr-only">Supplier invoices that fit none of your records</caption>
              <thead>
                <tr>
                  <th scope="col">Supplier</th>
                  <th scope="col">Invoice</th>
                  <th scope="col">Date</th>
                  <th scope="col" className="num">Net</th>
                  <th scope="col" className="num">VAT</th>
                  <th scope="col" className="num">VAT left</th>
                  <th scope="col">Credit notes</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((invoice) => (
                  <tr key={invoice.id}>
                    <th scope="row">
                      {invoice.supplierName}
                      <span className="block text-xs text-ink-3">TIN {invoice.supplierTin}</span>
                    </th>
                    <td className="number min-w-37 wrap-anywhere">{invoice.number}</td>
                    <td className="whitespace-nowrap text-ink-2">{formatDate(invoice.issueDate)}</td>
                    <td><Money amount={invoice.net} /></td>
                    <td><Money amount={invoice.vat} /></td>
                    <td className="font-semibold"><Money amount={invoice.vatLeft} /></td>
                    <td>
                      {invoice.creditNotes.length === 0 ? <span className="text-ink-3">None</span> : invoice.creditNotes.map((note) => <span key={note.number} className="block">{note.number}, {formatMoney(note.vat)}</span>)}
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
    <section aria-labelledby="credit-notes" className="mt-12">
      <h2 id="credit-notes" ref={setHeading} tabIndex={-1} className={`${partHeading} focus-visible:outline-none`}>Credit notes that wait for their invoice</h2>
      <p className={`${about} mb-4`}>A credit note takes effect when the invoice it names arrives. Until then it changes no record.</p>
      {list.isPending ? <Loading what="the credit notes" /> : null}
      {list.isError ? <QueryError error={list.error} what="The credit notes" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'credit note', 'credit notes')}, on {plural(pages, 'page', 'pages')}.</p>
          <button
            type="button"
            onClick={() => setParams((current) => { const copy = new URLSearchParams(current); copy.set('notePage', String(pages - 1)); return copy; })}
            className="btn btn-secondary btn-small mt-3"
          >
            Go to the last page
          </button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? <Empty>No credit note is waiting. Every credit note found its invoice.</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="list-box card">
            <table className="data-table data-list">
              <caption className="sr-only">Credit notes that wait for their invoice</caption>
              <thead>
                <tr>
                  <th scope="col">Supplier</th>
                  <th scope="col">Credit note</th>
                  <th scope="col">For invoice</th>
                  <th scope="col">Date</th>
                  <th scope="col" className="num">Net</th>
                  <th scope="col" className="num">VAT</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((note) => (
                  <tr key={`${note.supplierTin}|${note.number}`}>
                    <th scope="row">
                      {note.supplierName}
                      <span className="block text-xs text-ink-3">TIN {note.supplierTin}</span>
                    </th>
                    <td className="number min-w-37 wrap-anywhere">{note.number}</td>
                    <td className="number min-w-37 wrap-anywhere">{note.invoiceNumber}</td>
                    <td className="whitespace-nowrap text-ink-2">{formatDate(note.issueDate)}</td>
                    <td><Money amount={note.net} /></td>
                    <td><Money amount={note.vat} /></td>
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
    <Screen title="Not in your records" meta={<p className="text-xs text-ink-3">These lists are for all months.</p>}>
      <Invoices onSettled={() => setInvoicesSettled(true)} />
      <CreditNotes ready={invoicesSettled} />
    </Screen>
  );
}
