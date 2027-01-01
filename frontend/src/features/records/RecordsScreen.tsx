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
import { Icon } from '../../ui/icons';
import { ResultIcon, ResultLabel } from '../../ui/ResultLabel';
import { OfMonth, Screen } from '../../ui/Screen';
import { Empty, Loading, NotAMonth, QueryError } from '../../ui/states';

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
    <tr>
      {picker ? (
        <td className="w-9">
          {selectable(row) ? (
            <input type="checkbox" aria-label={`Select ${row.recordRef}`} checked={picker.checked} onChange={(event) => picker.onChange(event.target.checked)} className="mt-0.5 block" />
          ) : null}
        </td>
      ) : null}
      <th scope="row" className="whitespace-nowrap">
        <Link to={`/months/${month}/records/${row.id}`} className="link-quiet">{row.recordRef}</Link>
      </th>
      <td className="min-w-34 text-pretty 2xl:min-w-60">{row.supplierName}</td>
      <td className="number min-w-33.5 wrap-anywhere min-[85rem]:min-w-37.5">{row.invoiceNumber}</td>
      <td className="whitespace-nowrap text-ink-2">{formatDate(row.invoiceDate)}</td>
      <td><Money amount={row.vat} /></td>
      <td>{row.vatToClaim === null ? <span className="block text-right text-ink-3">none</span> : <Money amount={row.vatToClaim} />}</td>
      <td className="w-[30%] min-w-60">
        <ResultLabel outcome={outcome} />
        <p className="mt-1 text-xs text-pretty text-ink-2">{row.message}</p>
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
    <section aria-labelledby="refusal-title" className="mb-6 rounded-md border border-red/35 bg-red-soft/50 px-5 py-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <h2 id="refusal-title" ref={heading} tabIndex={-1} className="font-display text-base font-semibold text-red-ink focus-visible:outline-none">
          Nothing was approved. {plural(refusal.records.length, 'record', 'records')} could not be approved.
        </h2>
      </div>
      <p className="mt-1 max-w-3xl text-ink-2">Something changed after you opened the list. The list below was loaded again and shows run {refusal.currentRun}, and your selection was cleared. Read each reason, then select again.</p>
      <table className="mt-3 w-full max-w-3xl text-sm tabular-nums">
        <caption className="sr-only">Records that could not be approved</caption>
        <thead className="text-left text-xs text-ink-2"><tr><th scope="col" className="w-44 border-b border-red/30 py-1.5 pr-3 font-semibold">Record</th><th scope="col" className="border-b border-red/30 py-1.5 font-semibold">Why</th></tr></thead>
        <tbody>
          {shown.map((item) => (
            <tr key={item.id} className="align-top">
              <th scope="row" className="border-b border-red/15 py-1.5 pr-3 text-left font-normal whitespace-nowrap">
                {item.problem === 'REMOVED' ? (item.recordRef ?? `Record ${item.id}`) : <Link to={`/months/${month}/records/${item.id}`} className="link">{item.recordRef ?? `Record ${item.id}`}</Link>}
              </th>
              <td className="border-b border-red/15 py-1.5">{REFUSAL_WORD(item.problem)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {refusal.records.length > REFUSED_SHOWN ? <div className="max-w-3xl"><Pager page={page} size={REFUSED_SHOWN} total={refusal.records.length} what="refused records" onPage={setPage} /></div> : null}
      <button type="button" onClick={onDismiss} className="btn btn-secondary btn-small mt-4">Dismiss this message</button>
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
    ['Matched', ['MATCHED']],
    ['All mismatches', MISMATCHES],
    ...(['AMOUNT_DIFFERS', 'POSSIBLE_DUPLICATE', 'NOT_REPORTED', 'UNCLEAR'] as const).map((result): [string, Result[]] => [{ AMOUNT_DIFFERS: 'Amount differs', POSSIBLE_DUPLICATE: 'Possible duplicate', NOT_REPORTED: 'Not reported', UNCLEAR: 'Unclear' }[result], [result]]),
  ];

  return (
    <Screen
      title={`Records, ${formatMonth(month)}`}
      heading={<OfMonth what="Records" month={formatMonth(month)} />}
      meta={data ? <p className="text-xs text-ink-3">List from run {data.run}</p> : null}
    >
      {refusal ? <Refusal key={refusal.currentRun} month={month} refusal={refusal} onDismiss={() => setRefusal(null)} /> : null}
      {notice ? <p ref={noticeBox} tabIndex={-1} role={notice.alert ? 'alert' : 'status'} className={`notice mb-5 ${notice.approved ? 'notice-good' : 'notice-warn'}`}>{notice.text}</p> : null}

      <div role="group" aria-label="Show results" className="-mx-5 flex gap-x-1 overflow-x-auto border-b border-line px-5 sm:mx-0 sm:flex-wrap sm:px-0">
        {chips.map(([label, value]) => {
          const on = same(filters.results, value);
          const waiting = waitingFor(value);
          const shown = waiting === null ? null : waiting.toLocaleString('en-US');
          const only = value.length === 1 ? value[0] : undefined;
          return (
            <button
              key={label}
              type="button"
              aria-pressed={on}
              aria-label={shown === null ? undefined : `${label}, ${shown} waiting`}
              onClick={() => setResults(value)}
              className={`-mb-px flex h-10 shrink-0 cursor-pointer items-center gap-1.5 rounded-t-md border-b-2 px-2.5 text-sm whitespace-nowrap focus-visible:-outline-offset-2 ${on ? 'border-teal font-semibold text-ink' : 'border-transparent font-medium text-ink-2 hover:border-control hover:text-ink'}`}
            >
              {only ? <ResultIcon outcome={only} /> : null}
              {label}{shown === null ? null : ' '}
              {shown === null ? null : <span className="text-xs font-normal text-ink-3 tabular-nums">{shown}</span>}
            </button>
          );
        })}
      </div>

      <form
        role="search"
        className="grid grid-cols-2 items-end gap-3 py-4 sm:flex sm:flex-wrap"
        onSubmit={(event) => {
          event.preventDefault();
          const text = searchText.trim();
          change((next) => (text ? next.set('search', text) : next.delete('search')));
        }}
      >
        <div className="flex items-end gap-2 max-sm:col-span-2">
          <label className="label flex min-w-0 flex-col gap-1 max-sm:grow">
            Search
            <input type="search" value={searchText} maxLength={40} onChange={(event) => setSearchText(event.target.value)} placeholder="record or invoice number" className="field w-full font-normal sm:w-56" />
          </label>
          <button type="submit" className="btn btn-secondary"><Icon name="search" className="-ml-0.5 size-4" />Search</button>
        </div>
        <label className="label flex min-w-0 flex-col gap-1 max-sm:col-span-2">
          Supplier
          <select value={filters.supplier} onChange={(event) => change((next) => (event.target.value ? next.set('supplier', event.target.value) : next.delete('supplier')))} className="field w-full font-normal sm:w-60">
            <option value="">All suppliers</option>
            {suppliers.data?.map((s) => (
              <option key={s.supplierTin} value={s.supplierTin}>{s.supplierName} ({s.records})</option>
            ))}
          </select>
        </label>
        <label className="label flex min-w-0 flex-col gap-1">
          Approval
          <select value={filters.approved ?? ''} onChange={(event) => change((next) => (event.target.value ? next.set('approved', event.target.value) : next.delete('approved')))} className="field font-normal">
            <option value="">Approved or not</option>
            <option value="false">Not approved</option>
            <option value="true">Approved</option>
          </select>
        </label>
        <label className="label flex min-w-0 flex-col gap-1">
          Sort
          <select value={filters.sort} onChange={(event) => change((next) => next.set('sort', event.target.value))} className="field font-normal">
            {SORTS.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        {filtered ? (
          <button type="button" onClick={() => setParams(new URLSearchParams())} className="btn btn-secondary max-sm:col-span-2">Clear filters</button>
        ) : null}
      </form>
      {filters.difference ? (
        <p className="pb-3">
          Only records that differ in {DIFFERENCE_WORD[filters.difference]}.{' '}
          <button type="button" className="link cursor-pointer" onClick={() => change((next) => next.delete('difference'))}>Show all differences</button>
        </p>
      ) : null}

      {records.isError ? <QueryError error={records.error} what="The records" onRetry={() => void records.refetch()} /> : null}

      {data && data.items.length === 0 && data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {data.total.toLocaleString('en-US')} records, on {pages} pages.</p>
          <button type="button" onClick={() => change((next) => next.set('page', String(pages - 1)), true)} className="btn btn-primary mt-3">Go to the last page</button>
        </Empty>
      ) : null}

      {data && data.items.length === 0 && data.total === 0 ? (
        <Empty>
          {filtered ? (
            <p>No record fits these filters. Clear the filters to see all records of this month.</p>
          ) : (
            <p>{approver ? <>There are no records in this month yet. A preparer uploads them on the <Link to="/imports" className="link">Imports</Link> screen.</> : <>There are no records in this month yet. Upload purchase records on the <Link to="/imports" className="link">Imports</Link> screen to start.</>}</p>
          )}
        </Empty>
      ) : null}

      {/* One line says what the list adds up to, or that it is loading, so the table below it does not move. */}
      <div className="flex min-h-7 flex-wrap items-center gap-x-5 text-ink-2 tabular-nums">
        {data && data.items.length > 0 ? <p aria-live="polite">
          {plural(data.total, 'record', 'records')}. Your own VAT: {formatCents(toCents(data.vat))}. VAT to claim of the matched records: {formatCents(toCents(data.vatToClaim))}.
        </p> : null}
        {records.isPending || records.isPlaceholderData ? <Loading what="the records" /> : null}
      </div>

      {data && data.total > 0 ? (
        <div className={`mt-2 ${approver ? '[--list-top:5.875rem]' : ''}`}>
          <div className="card">
            {approver ? (
              <div role="group" aria-label="Selection" className={`selection-line z-20 flex min-h-14 flex-wrap items-center gap-x-3 gap-y-2 rounded-t-lg border-b px-3 py-2 lg:sticky lg:top-9 xl:h-14.5 xl:flex-nowrap ${chosen > 0 ? 'border-teal/40 bg-teal-soft' : 'border-line bg-canvas'}`}>
                <button type="button" onClick={() => void selectEverything()} disabled={loadingIds} className="btn btn-secondary btn-small shrink-0">
                  {loadingIds ? 'Loading...' : `Select all matched records${filters.supplier || filters.search ? ' for this supplier and search' : ''}`}
                </button>
                <p aria-live="polite" className={`mr-auto min-w-0 text-balance tabular-nums ${chosen > 0 ? 'font-semibold' : 'text-ink-2'}`}>
                  {chosen === 0
                    ? 'Nothing is selected.'
                    : `${plural(chosen, 'record', 'records')} selected. VAT to claim: ${formatCents(selection?.vatCents ?? 0)}.`}
                </p>
                <button type="button" disabled={chosen === 0} onClick={() => setSelection(null)} className="btn btn-secondary btn-small shrink-0">Clear selection</button>
                <button
                  type="button"
                  disabled={chosen === 0 || !selection}
                  onClick={() => selection && setDecision({ month, run: selection.run, ids: [...selection.ids], vatCents: selection.vatCents, key: selection.key })}
                  className="btn btn-primary shrink-0"
                >
                  Approve{chosen > 0 ? ` ${plural(chosen, 'record', 'records')}` : ''}
                </button>
              </div>
            ) : null}
            {data.items.length > 0 ? <div className={`list-box ${records.isPlaceholderData ? 'opacity-60' : ''}`}>
              <table className="data-table data-list data-tight">
                <caption className="sr-only">Records of {formatMonth(month)}</caption>
                <thead>
                  <tr>
                    {approver ? (
                      <th scope="col">
                        <input
                          type="checkbox"
                          aria-label={`Select the ${plural(pickable.length, 'matched record', 'matched records')} on this page`}
                          disabled={pickable.length === 0}
                          checked={pickable.length > 0 && picked === pickable.length}
                          ref={(box) => { if (box) box.indeterminate = picked > 0 && picked < pickable.length; }}
                          onChange={(event) => pick(pickable, event.target.checked)}
                          className="block"
                        />
                      </th>
                    ) : null}
                    <th scope="col">Record</th>
                    <th scope="col">Supplier</th>
                    <th scope="col">Invoice</th>
                    <th scope="col">Date</th>
                    <th scope="col" className="num">Your VAT</th>
                    <th scope="col" className="num">VAT to claim</th>
                    <th scope="col">Result</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((row) => (
                    <Row key={row.id} row={row} month={month} picker={approver ? { checked: selection?.ids.has(row.id) ?? false, onChange: (on) => pick([row], on) } : null} />
                  ))}
                </tbody>
              </table>
            </div> : null}
          </div>
          <Pager page={filters.page} size={data.size} total={data.total} what="records" onPage={(page) => change((next) => next.set('page', String(page)), true)} />
        </div>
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
            // Like a saved approval, a refusal marks all server data old: it wrote a history event, and the chips, the
            // supplier counts, an open record and the uploads came from the same old list.
            void client.invalidateQueries();
          }}
        />
      ) : null}
    </Screen>
  );
}
