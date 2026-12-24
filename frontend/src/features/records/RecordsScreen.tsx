import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { getOverview, listRecords, listSuppliers } from '../../api/client';
import type { RecordRow, Result } from '../../api/types';
import { formatCents, formatMonth, isMonth, toCents } from '../../ui/money';
import { Money } from '../../ui/MoneyCell';
import { ResultLabel } from '../../ui/ResultLabel';
import { Screen } from '../../ui/Screen';
import { Loading, NotAMonth, QueryError } from '../../ui/states';

const RESULTS: Result[] = ['MATCHED', 'AMOUNT_DIFFERS', 'POSSIBLE_DUPLICATE', 'NOT_REPORTED', 'UNCLEAR'];
const MISMATCHES: Result[] = RESULTS.slice(1);
const SORTS = [
  ['-vat', 'VAT, largest first'],
  ['vat', 'VAT, smallest first'],
  ['recordRef', 'Record, A to Z'],
  ['-recordRef', 'Record, Z to A'],
  ['-invoiceDate', 'Invoice date, latest first'],
  ['invoiceDate', 'Invoice date, earliest first'],
] as const;
const SIZE = 50;
const DIFFERENCE_WORD = { NET: 'net', VAT: 'VAT', BOTH: 'net and VAT' } as const;

const same = (a: string[], b: string[]) => a.length === b.length && a.every((value) => b.includes(value));
const link = 'text-blue-900 underline hover:bg-blue-50';
const control = 'rounded border border-slate-500 bg-white px-2 py-1';

/** The filters, the sorting and the page, read from the address. Only the names of the contract are kept. */
function readFilters(params: URLSearchParams) {
  const results = params.getAll('result').filter((value): value is Result => (RESULTS as string[]).includes(value));
  const difference = results.length === 1 && results[0] === 'AMOUNT_DIFFERS' ? params.get('difference') : null;
  const supplier = params.get('supplier') ?? '';
  const search = params.get('search') ?? '';
  const approved = params.get('approved');
  const page = Number(params.get('page') ?? '0');
  return {
    results,
    difference: difference === 'NET' || difference === 'VAT' || difference === 'BOTH' ? difference : null,
    approved: approved === 'true' || approved === 'false' ? approved : null,
    supplier: /^\d{9}$/.test(supplier) ? supplier : '',
    search: search.length <= 40 ? search : '',
    sort: SORTS.some(([value]) => value === params.get('sort')) ? (params.get('sort') ?? '-vat') : '-vat',
    page: Number.isInteger(page) && page > 0 ? page : 0,
  };
}

function serverQuery(filters: ReturnType<typeof readFilters>) {
  const query = new URLSearchParams();
  filters.results.forEach((result) => query.append('result', result));
  if (filters.difference) query.set('difference', filters.difference);
  if (filters.approved) query.set('approved', filters.approved);
  if (filters.supplier) query.set('supplier', filters.supplier);
  if (filters.search) query.set('search', filters.search);
  query.set('sort', filters.sort);
  query.set('page', String(filters.page));
  query.set('size', String(SIZE));
  return query.toString();
}

function Row({ row, month }: { row: RecordRow; month: string }) {
  const outcome = row.approved ? 'APPROVED' : row.result;
  return (
    <tr className="border-t border-slate-200 align-top">
      <th scope="row" className="py-1.5 pr-2 text-left font-medium whitespace-nowrap">
        <Link to={`/months/${month}/records/${row.id}`} className={link}>{row.recordRef}</Link>
      </th>
      <td className="px-2">{row.supplierName}</td>
      <td className="px-2">{row.invoiceNumber}</td>
      <td className="px-2 whitespace-nowrap">{row.invoiceDate}</td>
      <td className="px-2"><Money amount={row.vat} /></td>
      <td className="px-2">{row.vatToClaim === null ? <span className="block text-right text-slate-700">none</span> : <Money amount={row.vatToClaim} />}</td>
      <td className="px-2">
        <div className="flex flex-wrap items-center gap-1">
          <ResultLabel outcome={outcome} />
        </div>
        <p className="mt-0.5">{row.message}</p>
      </td>
    </tr>
  );
}

/** The Records screen (R11): filter, search, sort and page, all in the address. */
export function RecordsScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <RecordsLoaded month={month} /> : <NotAMonth />;
}

function RecordsLoaded({ month }: { month: string }) {
  const [params, setParams] = useSearchParams();
  const filters = readFilters(params);
  const query = serverQuery(filters);
  const [searchText, setSearchText] = useState(filters.search);
  const [seenSearch, setSeenSearch] = useState(filters.search);
  if (seenSearch !== filters.search) {
    // Back or a link changed the address: the field follows it.
    setSeenSearch(filters.search);
    setSearchText(filters.search);
  }

  const records = useQuery({
    queryKey: ['records', month, query],
    queryFn: () => listRecords(month, query),
    // The old rows stay only while the month is the same, so that rows of October never stand under November.
    placeholderData: (previous, previousQuery) => (previousQuery?.queryKey[1] === month ? previous : undefined),
    retry: false,
  });
  const overview = useQuery({ queryKey: ['overview', month], queryFn: () => getOverview(month), retry: false });
  const suppliers = useQuery({ queryKey: ['suppliers', month], queryFn: () => listSuppliers(month), retry: false });

  /** Changing a filter starts again from the first page. Each change is a step of Back. */
  function change(update: (next: URLSearchParams) => void, keepPage = false) {
    const next = new URLSearchParams(params);
    update(next);
    if (!keepPage) next.delete('page');
    setParams(next);
  }
  const setResults = (results: Result[]) =>
    change((next) => {
      next.delete('result');
      next.delete('difference');
      results.forEach((result) => next.append('result', result));
    });

  const data = records.data;
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  const filtered = filters.results.length > 0 || filters.approved !== null || filters.supplier !== '' || filters.search !== '' || filters.difference !== null;
  /** The counts of the Month screen: records that wait, so approved ones are not in them. */
  const waitingFor = (value: Result[]) => {
    const counts = overview.data?.results;
    if (!counts || value.length === 0) return null;
    return counts.filter((entry) => value.includes(entry.result)).reduce((sum, entry) => sum + entry.records, 0);
  };
  const chips: [string, Result[]][] = [
    ['All results', []],
    ...RESULTS.map((result): [string, Result[]] => [result === 'MATCHED' ? 'Matched' : { AMOUNT_DIFFERS: 'Amount differs', POSSIBLE_DUPLICATE: 'Possible duplicate', NOT_REPORTED: 'Not reported', UNCLEAR: 'Unclear' }[result], [result]]),
    ['All mismatches', MISMATCHES],
  ];

  return (
    <Screen title={`Records, ${formatMonth(month)}`}>
      {data ? <p className="text-sm text-slate-700">List from run {data.run}</p> : null}

      <div role="group" aria-label="Show results" className="flex flex-wrap gap-1">
        {chips.map(([label, value]) => {
          const on = same(filters.results, value);
          const waiting = waitingFor(value);
          const shown = waiting === null ? null : waiting.toLocaleString('en-US');
          return (
            <button
              key={label}
              type="button"
              aria-pressed={on}
              aria-label={shown === null ? undefined : `${label}, ${shown} waiting`}
              onClick={() => setResults(value)}
              className={`rounded border px-3 py-1 text-sm ${on ? 'border-blue-900 bg-blue-900 font-semibold text-white' : 'border-slate-500 bg-white hover:bg-slate-100'}`}
            >
              {label}{shown === null ? null : ' '}
              {shown === null ? null : <span className={`ml-1 tabular-nums ${on ? '' : 'text-slate-700'}`}>{shown}</span>}
            </button>
          );
        })}
      </div>

      <form
        role="search"
        className="flex flex-wrap items-end gap-3 text-sm"
        onSubmit={(event) => {
          event.preventDefault();
          const text = searchText.trim();
          change((next) => (text ? next.set('search', text) : next.delete('search')));
        }}
      >
        <label className="flex flex-col gap-0.5">
          Search
          <input type="search" value={searchText} maxLength={40} onChange={(event) => setSearchText(event.target.value)} placeholder="record or invoice number" className={`${control} w-56`} />
        </label>
        <button type="submit" className="rounded bg-blue-900 px-3 py-1 font-medium text-white hover:bg-blue-800">Search</button>
        <label className="flex flex-col gap-0.5">
          Supplier
          <select value={filters.supplier} onChange={(event) => change((next) => (event.target.value ? next.set('supplier', event.target.value) : next.delete('supplier')))} className={control}>
            <option value="">All suppliers</option>
            {suppliers.data?.map((s) => (
              <option key={s.supplierTin} value={s.supplierTin}>{s.supplierName} ({s.records})</option>
            ))}
          </select>
        </label>
        <label className="flex flex-col gap-0.5">
          Approval
          <select value={filters.approved ?? ''} onChange={(event) => change((next) => (event.target.value ? next.set('approved', event.target.value) : next.delete('approved')))} className={control}>
            <option value="">Approved or not</option>
            <option value="false">Not approved</option>
            <option value="true">Approved</option>
          </select>
        </label>
        <label className="flex flex-col gap-0.5">
          Sort
          <select value={filters.sort} onChange={(event) => change((next) => next.set('sort', event.target.value))} className={control}>
            {SORTS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        {filtered ? (
          <button type="button" onClick={() => setParams(new URLSearchParams())} className="rounded border border-slate-500 px-3 py-1 hover:bg-slate-100">Clear filters</button>
        ) : null}
      </form>
      {filters.difference ? (
        <p className="text-sm">
          Only records that differ in {DIFFERENCE_WORD[filters.difference]}.{' '}
          <button type="button" className={link} onClick={() => change((next) => next.delete('difference'))}>Show all differences</button>
        </p>
      ) : null}

      {records.isPending || records.isPlaceholderData ? <Loading what="the records" /> : null}
      {records.isError ? <QueryError error={records.error} what="The records" onRetry={() => void records.refetch()} /> : null}

      {data && data.items.length === 0 && data.total > 0 ? (
        <div className="space-y-2 rounded border border-dashed border-slate-400 p-4">
          <p>This page is past the last page. There are {data.total.toLocaleString('en-US')} records, on {pages} pages.</p>
          <button type="button" onClick={() => change((next) => next.set('page', String(pages - 1)), true)} className="rounded bg-blue-900 px-3 py-1 font-medium text-white hover:bg-blue-800">Go to the last page</button>
        </div>
      ) : null}

      {data && data.items.length === 0 && data.total === 0 ? (
        <div className="rounded border border-dashed border-slate-400 p-4">
          {filtered ? (
            <p>No record fits these filters. Clear the filters to see all records of this month.</p>
          ) : (
            <p>There are no records in this month yet. Upload purchase records on the <Link to="/imports" className={link}>Imports</Link> screen to start.</p>
          )}
        </div>
      ) : null}

      {data && data.total > 0 ? (
        <>
          {data.items.length > 0 ? <p className="text-sm" aria-live="polite">
            {data.total.toLocaleString('en-US')} records. Your own VAT: {formatCents(toCents(data.vat))}. VAT to claim of the matched records: {formatCents(toCents(data.vatToClaim))}.
          </p> : null}
          {data.items.length > 0 ? <div className="overflow-x-auto">
            <table className="w-full min-w-[56rem] text-sm">
              <caption className="sr-only">Records of {formatMonth(month)}</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">Record</th>
                  <th scope="col" className="px-2 font-medium">Supplier</th>
                  <th scope="col" className="px-2 font-medium">Invoice</th>
                  <th scope="col" className="px-2 font-medium">Date</th>
                  <th scope="col" className="px-2 text-right font-medium">Your VAT</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT to claim</th>
                  <th scope="col" className="px-2 font-medium">Result</th>
                </tr>
              </thead>
              <tbody>{data.items.map((row) => <Row key={row.id} row={row} month={month} />)}</tbody>
            </table>
          </div> : null}
          <nav aria-label="Pages" className="flex items-center gap-3 text-sm">
            <button type="button" disabled={filters.page === 0} onClick={() => change((next) => next.set('page', String(filters.page - 1)), true)} className="rounded border border-slate-500 px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500">Previous page</button>
            <span>Page {filters.page + 1} of {pages}</span>
            <button type="button" disabled={filters.page + 1 >= pages} onClick={() => change((next) => next.set('page', String(filters.page + 1)), true)} className="rounded border border-slate-500 px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500">Next page</button>
          </nav>
        </>
      ) : null}
    </Screen>
  );
}
