import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { useMe } from '../../app/session';
import { ApiError, getRecordHistory, listHistory } from '../../api/client';
import type { HistoryEvent } from '../../api/types';
import { formatCount, formatDateTime, plural } from '../../ui/money';
import { Pager } from '../../ui/Pager';
import { Screen, partHeading } from '../../ui/Screen';
import { Icon } from '../../ui/icons';
import { Empty, Loading, QueryError } from '../../ui/states';
import { ChangesList, NotesList } from '../../ui/Versions';

const SIZE = 50;

const RESULT_WORD = { MATCHED: 'Matched', AMOUNT_DIFFERS: 'Amount differs', POSSIBLE_DUPLICATE: 'Possible duplicate', NOT_REPORTED: 'Not reported by supplier', UNCLEAR: 'Unclear' } as const;

/** The counts of an import (R18): what it did, how many credit notes it added, and how many records have each result. */
function ImportCounts({ event }: { event: HistoryEvent }) {
  if (event.action !== 'PURCHASES_IMPORTED' && event.action !== 'DOCUMENTS_IMPORTED') return null;
  const d = event.details;
  const counted: [string, number | undefined][] = [['added', d.added], ['changed', d.changed], ['removed', d.removed], ['already known', d.repeated], ['rejected', d.rejected]];
  const did = counted.flatMap(([word, n]) => (n === undefined ? [] : [`${formatCount(n)} ${word}`]));
  const results = d.results?.map((entry) => `${RESULT_WORD[entry.result]} ${formatCount(entry.records)}`) ?? [];
  return (
    <span className="mt-1 block space-y-0.5 text-xs text-ink-2">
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

/** What was refused and what was approved stand out in the list. */
const ACTION_LOOK: Partial<Record<HistoryEvent['action'], string>> = { APPROVED: 'text-green-ink', IMPORT_REFUSED: 'text-red-ink', APPROVAL_REFUSED: 'text-red-ink' };

/** What a person searched for: the earlier versions of one reference, also after the record was removed (R22). */
function RecordSearch({ recordRef }: { recordRef: string }) {
  const query = useQuery({ queryKey: ['record-history', recordRef], queryFn: () => getRecordHistory(recordRef), retry: false });
  const notFound = query.error instanceof ApiError && query.error.status === 404;
  const refused = query.error instanceof ApiError && query.error.status === 400;
  return (
    <section aria-labelledby="ref-heading" className="mb-10 max-w-3xl space-y-3">
      <h2 id="ref-heading" className={partHeading}>Record {recordRef}</h2>
      {query.isPending ? <Loading what="the record history" /> : null}
      {refused ? <Empty>The server refused this reference. A reference has at most 40 characters. Write the whole reference exactly as in the file.</Empty> : notFound ? <Empty>Nothing is known about a record with the reference {recordRef}. Write the whole reference exactly as in the file.</Empty> : query.isError ? <QueryError error={query.error} what="The record history" onRetry={() => void query.refetch()} /> : null}
      {query.data ? (
        <>
          <p className="text-ink-2">
            {query.data.recordId === null ? 'This record was removed by a later upload. Its earlier versions are kept below.' : 'This record is still in your records.'}
          </p>
          <h3 className="label pt-2">Notes</h3>
          {query.data.notes.length === 0 ? <Empty>No note was written about this record.</Empty> : <NotesList notes={query.data.notes} />}
          <h3 className="label pt-2">Earlier versions</h3>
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
    <section aria-labelledby="events-heading">
      <h2 id="events-heading" className={`${partHeading} mb-1.5`}>Who did what, newest first</h2>
      {list.isPending ? <Loading what="the history" /> : null}
      {list.isError ? <QueryError error={list.error} what="The history" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'event', 'events')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => goTo(pages - 1)} className="btn btn-secondary btn-small mt-3">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.total === 0 ? <Empty>Nothing has happened yet. {me.data?.role === 'PREPARER' ? 'Upload purchase records on the Imports screen to start.' : 'A preparer has to upload the files first.'}</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <>
          <div className="list-box card">
            <table className="data-table data-list max-xl:min-w-[40rem]">
              <caption className="sr-only">History, newest first</caption>
              <thead>
                <tr>
                  <th scope="col" className="w-52">When</th>
                  <th scope="col" className="w-40">Who</th>
                  <th scope="col">What</th>
                </tr>
              </thead>
              <tbody>
                {list.data.items.map((event) => (
                  <tr key={event.id}>
                    <th scope="row" className="whitespace-nowrap text-ink-2">{formatDateTime(event.happenedAt)}</th>
                    <td className="wrap-anywhere">{event.actor}</td>
                    <td>
                      <span className={`font-semibold ${ACTION_LOOK[event.action] ?? ''}`}>{ACTION_WORD[event.action]}.</span> {event.summary}
                      <ImportCounts event={event} />
                      {event.action === 'NOTE_WRITTEN' && event.details.recordRef ? (
                        <span className="mt-1 block text-xs">
                          <Link to={`/history?${new URLSearchParams({ ref: event.details.recordRef })}`} className="link">Search for record {event.details.recordRef}</Link>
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
        className="mb-8 flex flex-wrap items-end gap-2"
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
        <label className="flex flex-col gap-1.5 max-sm:w-full">
          <span className="label">Record reference</span>
          <input type="search" value={text} onChange={(event) => setText(event.target.value)} placeholder="for example PV-1006" className="field sm:w-64" />
        </label>
        <button type="submit" className="btn btn-secondary"><Icon name="search" />Search the record</button>
        {recordRef ? <button type="button" className="btn btn-secondary" onClick={() => setParams(new URLSearchParams())}>Clear the search</button> : null}
      </form>
      {recordRef ? <RecordSearch recordRef={recordRef} /> : null}
      <Events />
    </Screen>
  );
}
