import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { getOverview, listApprovableIds, listRecords, listSuppliers } from '../../api/client';
import type { ApprovalProblem, RecordRow, RefusedRecord, Result } from '../../api/types';
import { useMe } from '../../app/session';
import { formatCents, formatCount, formatDate, formatMonth, isMonth, plural, toCents } from '../../ui/money';
import { Pager } from '../../ui/Pager';
import { ApproveDialog, type Decision } from './ApproveDialog';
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

const MAX_SELECTED = 5000;

/** The approver's choice. It belongs to one run of the list, and its VAT is added in whole cents. */
type Selection = { run: number; ids: Set<number>; vatCents: number; key: string };

const selectable = (row: RecordRow) => row.result === 'MATCHED' && !row.approved && row.vatToClaim !== null;
const centsOf = (row: RecordRow) => (row.vatToClaim === null ? 0 : toCents(row.vatToClaim));
const newKey = () => crypto.randomUUID();

const REFUSAL_WORD = (problem: RefusedRecord['problem']) =>
  ({
    REMOVED: 'It was removed from your records.',
    ALREADY_APPROVED: 'It was already approved, perhaps by a colleague.',
    CHANGED: 'It changed after you opened the list.',
    NOT_MATCHED: 'It is not Matched any more.',
  })[problem];

function Row({ row, month, picker }: { row: RecordRow; month: string; picker: { checked: boolean; onChange: (on: boolean) => void } | null }) {
  const outcome = row.approved ? 'APPROVED' : row.result;
  return (
    <tr className="border-t border-slate-200 align-top">
      {picker ? (
        <td className="py-1.5 pr-2">
          {selectable(row) ? (
            <input type="checkbox" aria-label={`Select ${row.recordRef}`} checked={picker.checked} onChange={(event) => picker.onChange(event.target.checked)} className="size-4" />
          ) : null}
        </td>
      ) : null}
      <th scope="row" className="py-1.5 pr-2 text-left font-medium whitespace-nowrap">
        <Link to={`/months/${month}/records/${row.id}`} className={link}>{row.recordRef}</Link>
      </th>
      <td className="px-2">{row.supplierName}</td>
      <td className="px-2">{row.invoiceNumber}</td>
      <td className="px-2 whitespace-nowrap">{formatDate(row.invoiceDate)}</td>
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

const REFUSED_SHOWN = 50;

/** After a refusal, the records that could not be approved come first, each with its reason (R14). */
function Refusal({ month, refusal, onDismiss }: { month: string; refusal: ApprovalProblem; onDismiss: () => void }) {
  const [page, setPage] = useState(0);
  const shown = refusal.records.slice(page * REFUSED_SHOWN, (page + 1) * REFUSED_SHOWN);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    heading.current?.focus();
  }, []);
  return (
    <section aria-labelledby="refusal-title" className="space-y-2 rounded border border-red-300 bg-red-50 p-3 text-red-950">
      <h2 id="refusal-title" ref={heading} tabIndex={-1} className="font-semibold">
        Nothing was approved. {plural(refusal.records.length, 'record', 'records')} could not be approved.
      </h2>
      <p className="text-sm">Something changed after you opened the list. The list below was loaded again and shows run {refusal.currentRun}, and your selection was cleared. Read each reason, then select again.</p>
      <table className="w-full text-sm">
        <caption className="sr-only">Records that could not be approved</caption>
        <thead className="text-left"><tr><th scope="col" className="pr-2 font-medium">Record</th><th scope="col" className="px-2 font-medium">Why</th></tr></thead>
        <tbody>
          {shown.map((item) => (
            <tr key={item.id} className="border-t border-red-200 align-top">
              <th scope="row" className="py-1 pr-2 text-left font-medium whitespace-nowrap">
                {item.problem === 'REMOVED' ? (item.recordRef ?? `Record ${item.id}`) : <Link to={`/months/${month}/records/${item.id}`} className={link}>{item.recordRef ?? `Record ${item.id}`}</Link>}
              </th>
              <td className="px-2">{REFUSAL_WORD(item.problem)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {refusal.records.length > REFUSED_SHOWN ? <Pager page={page} size={REFUSED_SHOWN} total={refusal.records.length} what="refused records" onPage={setPage} /> : null}
      <button type="button" onClick={onDismiss} className="rounded border border-slate-500 bg-white px-3 py-1 hover:bg-slate-100">Dismiss this message</button>
    </section>
  );
}

/** The Records screen (R11): filter, search, sort and page, all in the address. */
export function RecordsScreen() {
  const { month = '' } = useParams();
  return isMonth(month) ? <RecordsLoaded key={month} month={month} /> : <NotAMonth />;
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
  const me = useMe();
  const approver = me.data?.role === 'APPROVER';
  const client = useQueryClient();

  const [selection, setSelection] = useState<Selection | null>(null);
  const [decision, setDecision] = useState<Decision | null>(null);
  const [refusal, setRefusal] = useState<ApprovalProblem | null>(null);
  const [notice, setNotice] = useState<{ text: string; alert: boolean; firstPage?: boolean; approved?: boolean } | null>(null);
  const [loadingIds, setLoadingIds] = useState(false);
  const [sending, setSending] = useState(false);
  const noticeBox = useRef<HTMLParagraphElement>(null);
  const focusNotice = useRef(false);
  useEffect(() => {
    if (decision === null && focusNotice.current) {
      focusNotice.current = false;
      noticeBox.current?.focus();
    }
  }, [decision]);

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
  const shownRun = records.isPlaceholderData ? undefined : data?.run;

  // One run at a time: a list from another run clears the selection and says so. State is adjusted while rendering, as React advises.
  if (shownRun !== undefined && selection && selection.run !== shownRun) {
    setNotice({ text: `The list changed, from run ${selection.run} to run ${shownRun}, so your selection was cleared. Nothing was approved. Select again from the new list.`, alert: false, firstPage: true });
    setSelection(null);
    // A dialog that is sending keeps its decision and its key: the answer of the server decides, and then the run change is applied.
    if (!sending) setDecision(null);
  }
  // Back to the first page once for each notice of a changed list, and never again, so that paging and bookmarks work afterwards.
  const bounced = useRef<object | null>(null);
  useEffect(() => {
    if (!notice?.firstPage || bounced.current === notice) return;
    bounced.current = notice;
    if (filters.page > 0) {
      const next = new URLSearchParams(params);
      next.delete('page');
      setParams(next);
    }
  }, [notice, filters.page, params, setParams]);

  /** Adds or removes records of the list on screen. A selection of another run is never extended. */
  function pick(rows: RecordRow[], on: boolean) {
    if (!data) return;
    const base = selection && selection.run === data.run ? selection : { run: data.run, ids: new Set<number>(), vatCents: 0, key: '' };
    const ids = new Set(base.ids);
    let vatCents = base.vatCents;
    for (const row of rows) {
      if (on && !ids.has(row.id)) {
        ids.add(row.id);
        vatCents += centsOf(row);
      } else if (!on && ids.has(row.id)) {
        ids.delete(row.id);
        vatCents -= centsOf(row);
      }
    }
    if (ids.size > MAX_SELECTED) {
      setNotice({ text: `At most ${formatCount(MAX_SELECTED)} records can be approved in one step. Approve these first, then select the rest.`, alert: true });
      return;
    }
    setNotice(null);
    setRefusal(null);
    setSelection(ids.size === 0 ? null : { run: data.run, ids, vatCents, key: newKey() });
  }

  async function selectEverything() {
    if (loadingIds) return;
    setLoadingIds(true);
    setNotice(null);
    try {
      const all = await listApprovableIds(month, filters.supplier, filters.search);
      if (data && all.run !== data.run) {
        setSelection(null);
        setNotice({ text: `The list changed, from run ${data.run} to run ${all.run}, so nothing was selected. The list is loading again. Select again from the new list.`, alert: false });
        await client.invalidateQueries({ queryKey: ['records', month] });
      } else if (all.recordIds.length === 0) {
        setSelection(null);
        setNotice({ text: 'No matched record waits for approval with this supplier and search.', alert: false });
      } else {
        setRefusal(null);
        setSelection({ run: all.run, ids: new Set(all.recordIds), vatCents: toCents(all.vatToClaim), key: newKey() });
        setNotice(all.total > all.recordIds.length
          ? { text: `${formatCount(all.recordIds.length)} of ${formatCount(all.total)} matched records are selected, the ones with the largest VAT to claim. At most ${formatCount(MAX_SELECTED)} can be approved in one step. Approve these, then select again.`, alert: false }
          : null);
      }
    } catch {
      setNotice({ text: 'The records to select could not be loaded. Nothing was selected. Try again.', alert: true });
    } finally {
      setLoadingIds(false);
    }
  }
  const pages = data ? Math.max(1, Math.ceil(data.total / data.size)) : 1;
  const refusedIds = new Set(refusal?.records.map((item) => item.id));
  const rows = data ? data.items.filter((row) => !refusedIds.has(row.id)) : [];
  const pickable = rows.filter(selectable);
  const picked = pickable.filter((row) => selection?.ids.has(row.id)).length;
  const chosen = selection?.ids.size ?? 0;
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
      {refusal ? <Refusal key={refusal.currentRun} month={month} refusal={refusal} onDismiss={() => setRefusal(null)} /> : null}
      {notice ? <p ref={noticeBox} tabIndex={-1} role={notice.alert ? 'alert' : 'status'} className={`rounded border p-2 ${notice.approved ? 'border-green-700 bg-green-50 text-green-900' : 'border-amber-600 bg-amber-50 text-amber-950'}`}>{notice.text}</p> : null}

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
        <button type="submit" className="rounded border border-slate-500 bg-white px-3 py-1 hover:bg-slate-100">Search</button>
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
            <p>{approver ? <>There are no records in this month yet. A preparer uploads them on the <Link to="/imports" className={link}>Imports</Link> screen.</> : <>There are no records in this month yet. Upload purchase records on the <Link to="/imports" className={link}>Imports</Link> screen to start.</>}</p>
          )}
        </div>
      ) : null}

      {data && data.total > 0 ? (
        <>
          {data.items.length > 0 ? <p className="text-sm" aria-live="polite">
            {plural(data.total, 'record', 'records')}. Your own VAT: {formatCents(toCents(data.vat))}. VAT to claim of the matched records: {formatCents(toCents(data.vatToClaim))}.
          </p> : null}
          {approver ? (
            <div role="group" aria-label="Selection" className="flex flex-wrap items-center gap-3 rounded border border-slate-300 bg-slate-50 p-2 text-sm">
              <button type="button" onClick={() => void selectEverything()} disabled={loadingIds} className="rounded border border-slate-500 bg-white px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500">
                {loadingIds ? 'Loading...' : `Select all matched records${filters.supplier || filters.search ? ' for this supplier and search' : ''}`}
              </button>
              <p aria-live="polite">
                {chosen === 0
                  ? 'Nothing is selected.'
                  : `${plural(chosen, 'record', 'records')} selected. VAT to claim: ${formatCents(selection?.vatCents ?? 0)}.`}
              </p>
              <button type="button" disabled={chosen === 0} onClick={() => setSelection(null)} className="rounded border border-slate-500 bg-white px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500">Clear selection</button>
              <button
                type="button"
                disabled={chosen === 0 || !selection}
                onClick={() => selection && setDecision({ month, run: selection.run, ids: [...selection.ids], vatCents: selection.vatCents, key: selection.key })}
                className="rounded bg-blue-800 px-3 py-1 font-medium text-white enabled:hover:bg-blue-900 disabled:bg-slate-500"
              >
                Approve{chosen > 0 ? ` ${plural(chosen, 'record', 'records')}` : ''}
              </button>
            </div>
          ) : null}
          {data.items.length > 0 ? <div className="overflow-x-auto">
            <table className="w-full min-w-[56rem] text-sm">
              <caption className="sr-only">Records of {formatMonth(month)}</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  {approver ? (
                    <th scope="col" className="py-1 pr-2 font-medium">
                      <input
                        type="checkbox"
                        aria-label={`Select the ${plural(pickable.length, 'matched record', 'matched records')} on this page`}
                        disabled={pickable.length === 0}
                        checked={pickable.length > 0 && picked === pickable.length}
                        ref={(box) => { if (box) box.indeterminate = picked > 0 && picked < pickable.length; }}
                        onChange={(event) => pick(pickable, event.target.checked)}
                        className="size-4"
                      />
                    </th>
                  ) : null}
                  <th scope="col" className="py-1 pr-2 font-medium">Record</th>
                  <th scope="col" className="px-2 font-medium">Supplier</th>
                  <th scope="col" className="px-2 font-medium">Invoice</th>
                  <th scope="col" className="px-2 font-medium">Date</th>
                  <th scope="col" className="px-2 text-right font-medium">Your VAT</th>
                  <th scope="col" className="px-2 text-right font-medium">VAT to claim</th>
                  <th scope="col" className="px-2 font-medium">Result</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <Row key={row.id} row={row} month={month} picker={approver ? { checked: selection?.ids.has(row.id) ?? false, onChange: (on) => pick([row], on) } : null} />
                ))}
              </tbody>
            </table>
          </div> : null}
          <Pager page={filters.page} size={data.size} total={data.total} what="records" onPage={(page) => change((next) => next.set('page', String(page)), true)} />
        </>
      ) : null}
      {decision ? (
        <ApproveDialog
          decision={decision}
          onSending={setSending}
          onClose={() => {
            setDecision(null);
            // The dialog gives the focus back to the Approve button. After an approval that button is disabled, so the focus
            // goes to the notice instead, once the dialog is gone and the page is no longer inert.
            if (notice?.approved) focusNotice.current = true;
          }}
          onApproved={(approval) => {
            setSelection(null);
            setRefusal(null);
            setNotice({ text: `The approval was saved: ${plural(approval.records, 'record', 'records')}, VAT to claim ${formatCents(toCents(approval.vat))}.`, alert: false, approved: true });
          }}
          onRefused={(problem) => {
            setDecision(null);
            setSelection(null);
            setNotice(null);
            setRefusal(problem);
            // The refusal wrote a history event, and the chips and supplier counts came from the same old list.
            void client.invalidateQueries({ queryKey: ['records', month] });
            void client.invalidateQueries({ queryKey: ['overview', month] });
            void client.invalidateQueries({ queryKey: ['suppliers', month] });
            void client.invalidateQueries({ queryKey: ['history'] });
          }}
        />
      ) : null}
    </Screen>
  );
}
