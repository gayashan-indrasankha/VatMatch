import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useMe } from '../../app/session';
import { ApiError, getRecordHistory, listHistory } from '../../api/client';
import type { HistoryEvent } from '../../api/types';
import { formatCount, formatDateTime, plural } from '../../ui/money';
import { Pager } from '../../ui/Pager';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, QueryError } from '../../ui/states';
import { ChangesList, NotesList } from '../../ui/Versions';

const SIZE = 50;
const control = 'rounded border border-slate-500 bg-white px-2 py-1';
const secondary = 'rounded border border-slate-500 bg-white px-3 py-1 hover:bg-slate-100';

const RESULT_WORD = { MATCHED: 'Matched', AMOUNT_DIFFERS: 'Amount differs', POSSIBLE_DUPLICATE: 'Possible duplicate', NOT_REPORTED: 'Not reported by supplier', UNCLEAR: 'Unclear' } as const;

/** The counts of an import (R18): what it did, how many credit notes it added, and how many records have each result. */
function ImportCounts({ event }: { event: HistoryEvent }) {
  if (event.action !== 'PURCHASES_IMPORTED' && event.action !== 'DOCUMENTS_IMPORTED') return null;
  const d = event.details;
  const counted: [string, number | undefined][] = [['added', d.added], ['changed', d.changed], ['removed', d.removed], ['already known', d.repeated], ['rejected', d.rejected]];
  const did = counted.flatMap(([word, n]) => (n === undefined ? [] : [`${formatCount(n)} ${word}`]));
  const results = d.results?.map((entry) => `${RESULT_WORD[entry.result]} ${formatCount(entry.records)}`) ?? [];
  return (
    <span className="mt-0.5 block text-slate-700">
      {did.length > 0 ? <span className="block">{did.join(', ')}.</span> : null}
      {d.creditNotes !== undefined ? <span className="block">Credit notes added: {formatCount(d.creditNotes)}.</span> : null}
      {results.length > 0 ? <span className="block">Records waiting for each result, all months: {results.join(', ')}.</span> : null}
    </span>
  );
}

const ACTION_WORD: Record<HistoryEvent['action'], string> = {
  PURCHASES_IMPORTED: 'Purchase records uploaded',
  DOCUMENTS_IMPORTED: 'Supplier invoices uploaded',
  IMPORT_REFUSED: 'Upload refused',
  NOTE_WRITTEN: 'Note written',
  APPROVED: 'Approved',
  APPROVAL_REFUSED: 'Approval refused',
  DEMO_RESET: 'Demo reset',
};

/** What a person searched for: the earlier versions of one reference, also after the record was removed (R22). */
function RecordSearch({ recordRef }: { recordRef: string }) {
  const query = useQuery({ queryKey: ['record-history', recordRef], queryFn: () => getRecordHistory(recordRef), retry: false });
  const notFound = query.error instanceof ApiError && query.error.status === 404;
  const refused = query.error instanceof ApiError && query.error.status === 400;
  return (
    <section aria-labelledby="ref-heading" className="space-y-2">
      <h2 id="ref-heading" className="text-base font-semibold">Record {recordRef}</h2>
      {query.isPending ? <Loading what="the record history" /> : null}
      {refused ? <Empty>The server refused this reference. A reference has at most 40 characters. Write the whole reference exactly as in the file.</Empty> : notFound ? <Empty>Nothing is known about a record with the reference {recordRef}. Write the whole reference exactly as in the file.</Empty> : query.isError ? <QueryError error={query.error} what="The record history" onRetry={() => void query.refetch()} /> : null}
      {query.data ? (
        <>
          <p className="text-sm">
            {query.data.recordId === null ? 'This record was removed by a later upload. Its earlier versions are kept below.' : 'This record is still in your records.'}
          </p>
          <h3 className="font-semibold">Notes</h3>
          {query.data.notes.length === 0 ? <Empty>No note was written about this record.</Empty> : <NotesList notes={query.data.notes} />}
          <h3 className="font-semibold">Earlier versions</h3>
          {query.data.changes.length === 0 ? <Empty>No upload has changed this record.</Empty> : <ChangesList changes={query.data.changes} />}
        </>
      ) : null}
    </section>
  );
}

function Events() {
  const me = useMe();
  const [params, setParams] = useSearchParams();
  const asked = Number(params.get('page') ?? '0');
  const page = Number.isInteger(asked) && asked > 0 ? asked : 0;
  const list = useQuery({ queryKey: ['history', page, SIZE], queryFn: () => listHistory(page, SIZE), retry: false });
  const pages = list.data ? Math.max(1, Math.ceil(list.data.total / list.data.size)) : 1;
  const goTo = (next: number) => setParams((current) => { const copy = new URLSearchParams(current); copy.set('page', String(next)); return copy; });
  return (
    <section aria-labelledby="events-heading" className="space-y-2">
      <h2 id="events-heading" className="text-base font-semibold">Who did what, newest first</h2>
      {list.isPending ? <Loading what="the history" /> : null}
      {list.isError ? <QueryError error={list.error} what="The history" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'event', 'events')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => goTo(pages - 1)} className={`mt-2 ${secondary}`}>Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.total === 0 ? <Empty>Nothing has happened yet. {me.data?.role === 'PREPARER' ? 'Upload purchase records on the Imports screen to start.' : 'A preparer has to upload the files first.'}</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[40rem] text-sm">
              <caption className="sr-only">History, newest first</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">When</th>
                  <th scope="col" className="px-2 font-medium">Who</th>
                  <th scope="col" className="px-2 font-medium">What</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((event) => (
                  <tr key={event.id} className="border-t border-slate-200 align-top">
                    <th scope="row" className="py-1.5 pr-2 text-left font-normal whitespace-nowrap">{formatDateTime(event.happenedAt)}</th>
                    <td className="px-2">{event.actor}</td>
                    <td className="px-2">
                      <span className="font-medium">{ACTION_WORD[event.action]}.</span> {event.summary}
                      <ImportCounts event={event} />
                      {event.action === 'NOTE_WRITTEN' && event.details.recordRef ? (
                        <span className="mt-0.5 block">
                          <Link to={`/history?${new URLSearchParams({ ref: event.details.recordRef })}`} className="text-blue-900 underline hover:bg-blue-50">Search for record {event.details.recordRef}</Link>
                        </span>
                      ) : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pager page={list.data.page} size={list.data.size} total={list.data.total} what="events" onPage={goTo} />
        </>
      ) : null}
    </section>
  );
}

/** The History screen (R18, R22): who did what and when, and a search for the earlier versions of a record. */
export function HistoryScreen() {
  const [params, setParams] = useSearchParams();
  const recordRef = params.get('ref') ?? '';
  const [text, setText] = useState(recordRef);
  const [seen, setSeen] = useState(recordRef);
  if (seen !== recordRef) {
    setSeen(recordRef);
    setText(recordRef);
  }
  return (
    <Screen title="History">
      <form
        role="search"
        className="flex flex-wrap items-end gap-3 text-sm"
        onSubmit={(event) => {
          event.preventDefault();
          const value = text.trim();
          setParams((current) => {
            const next = new URLSearchParams(current);
            if (value) next.set('ref', value);
            else next.delete('ref');
            return next;
          });
        }}
      >
        <label className="flex flex-col gap-0.5">
          Record reference
          <input type="search" value={text} onChange={(event) => setText(event.target.value)} placeholder="for example PV-1006" className={`${control} w-56`} />
        </label>
        <button type="submit" className="rounded bg-blue-800 px-3 py-1 font-medium text-white hover:bg-blue-900">Search the record</button>
        {recordRef ? <button type="button" className={secondary} onClick={() => setParams(new URLSearchParams())}>Clear the search</button> : null}
      </form>
      {recordRef ? <RecordSearch recordRef={recordRef} /> : null}
      <Events />
    </Screen>
  );
}
