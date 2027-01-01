import { useQuery } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { listImportProblems, listImports } from '../../api/client';
import type { Import } from '../../api/types';
import { useInfo, useMe } from '../../app/session';
import { formatCount, formatDateTime, formatMonth, isMonth, plural } from '../../ui/money';
import { Pager } from '../../ui/Pager';
import { Screen, partHeading } from '../../ui/Screen';
import { Icon } from '../../ui/icons';
import { Empty, Loading, QueryError } from '../../ui/states';
import { useMonthChoice } from '../../app/monthChoice';
import { UploadDialog, type UploadKind } from './UploadDialog';

const SIZE = 25;
const PROBLEMS = 50;

/** A count of an upload. A zero steps back, so that the eye finds what the upload did. */
function Count({ of }: { of: number }) {
  return <td className={`num ${of === 0 ? 'text-ink-3' : 'font-semibold'}`}>{formatCount(of)}</td>;
}

function Problems({ item }: { item: Import }) {
  const [page, setPage] = useState(0);
  const problems = useQuery({ queryKey: ['import-problems', item.id, page, PROBLEMS], queryFn: () => listImportProblems(item.id, page, PROBLEMS), retry: false });
  return (
    <div className="sticky left-0 w-[calc(100vw-3rem)] max-w-3xl space-y-2 lg:w-3xl">
      {problems.isPending ? <Loading what="the reasons" /> : null}
      {problems.isError ? <QueryError error={problems.error} what="The reasons" onRetry={() => void problems.refetch()} /> : null}
      {problems.data ? (
        <>
          <table className="data-table">
            <caption className="pb-1 text-left font-semibold">Rejected {item.kind === 'PURCHASES' ? 'rows' : 'files'} of {item.fileName}</caption>
            <thead>
              <tr>
                <th scope="col" className="w-36">{item.kind === 'PURCHASES' ? 'Line' : 'File'}</th>
                <th scope="col">Reason</th>
              </tr>
            </thead>
            <tbody>
              {problems.data.items.map((row) => (
                <tr key={`${row.place}|${row.problem}`}>
                  <th scope="row" className="wrap-anywhere">{row.place}</th>
                  <td>{row.problem}</td>
                </tr>
              ))}
            </tbody>
          </table>
          {problems.data.total > PROBLEMS ? <Pager page={page} size={PROBLEMS} total={problems.data.total} what="reasons" onPage={setPage} /> : null}
        </>
      ) : null}
    </div>
  );
}

function ImportRow({ item }: { item: Import }) {
  const [open, setOpen] = useState(false);
  const purchases = item.kind === 'PURCHASES';
  return (
    <>
      <tr>
        <th scope="row">
          <span className="block font-semibold wrap-anywhere">{item.fileName}</span>
          <span className="block text-xs text-ink-3">{formatDateTime(item.importedAt)}, {item.importedBy}</span>
        </th>
        <td>{purchases ? 'Purchase records' : 'Supplier invoices'}</td>
        <td className="whitespace-nowrap text-ink-2">{item.month ? formatMonth(item.month) : 'All months'}</td>
        <td className="num text-ink-2">{formatCount(item.run)}</td>
        <Count of={item.added} />
        <Count of={item.changed} />
        <Count of={item.removed} />
        <Count of={item.repeated} />
        <Count of={item.outsideMonth} />
        {item.rejected > 0 ? (
          <td className="num">
            <button type="button" aria-expanded={open} onClick={() => setOpen(!open)} className="link cursor-pointer">
              {open ? 'Hide' : 'Show'} {formatCount(item.rejected)} rejected
            </button>
          </td>
        ) : (
          <Count of={0} />
        )}
      </tr>
      {open ? (
        <tr>
          <td colSpan={10} className="bg-canvas"><Problems item={item} /></td>
        </tr>
      ) : null}
    </>
  );
}

/** What each upload added, changed, removed and rejected (R2, R4), and the two upload dialogs. */
export function ImportsScreen() {
  const [params, setParams] = useSearchParams();
  const me = useMe();
  const info = useInfo();
  const { month: chosenMonth } = useMonthChoice();
  const [dialog, setDialog] = useState<UploadKind | null>(() =>
    params.get('upload') === 'purchases' ? 'PURCHASES' : params.get('upload') === 'supplier' ? 'SUPPLIER_DOCUMENTS' : null,
  );
  const monthOfLink = params.get('month') ?? '';
  const purchasesButton = useRef<HTMLButtonElement | null>(null);
  const supplierButton = useRef<HTMLButtonElement | null>(null);
  const page = Math.max(0, Number.isInteger(Number(params.get('page'))) ? Number(params.get('page')) : 0);
  const list = useQuery({ queryKey: ['imports', page, SIZE], queryFn: () => listImports(page, SIZE), retry: false });
  const isPreparer = me.data?.role === 'PREPARER';
  const dialogOpen = dialog !== null && isPreparer;

  const pages = list.data ? Math.max(1, Math.ceil(list.data.total / list.data.size)) : 1;
  const goTo = (next: number) => setParams((current) => { const copy = new URLSearchParams(current); copy.set('page', String(next)); return copy; });

  return (
    <Screen
      title="Imports"
      meta={isPreparer ? null : <p className="text-xs text-ink-3">Only a preparer can upload files.</p>}
      actions={
        isPreparer ? (
          <>
            <button type="button" ref={purchasesButton} className="btn btn-primary" onClick={() => setDialog('PURCHASES')}><Icon name="imports" />Upload purchase records</button>
            <button type="button" ref={supplierButton} className="btn btn-secondary" onClick={() => setDialog('SUPPLIER_DOCUMENTS')}><Icon name="imports" />Upload supplier invoices</button>
          </>
        ) : null
      }
    >

      {list.isPending ? <Loading what="the uploads" /> : null}
      {list.isError ? <QueryError error={list.error} what="The uploads" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'upload', 'uploads')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => goTo(pages - 1)} className="btn btn-secondary btn-small mt-3">Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? <Empty>Nothing was uploaded yet. {isPreparer ? 'Upload the purchase records of a month first, then the supplier invoices.' : 'A preparer has to upload the files first.'}</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <div>
          <div className="list-box card">
            <table className="data-table data-list data-tight">
              <caption className={`${partHeading} px-3 pt-3.5 pb-1 text-left`}>Uploads, newest first</caption>
              <thead>
                <tr>
                  <th scope="col" className="min-w-62">File</th>
                  <th scope="col">What</th>
                  <th scope="col">Month</th>
                  <th scope="col" className="num">Run</th>
                  <th scope="col" className="num">Added</th>
                  <th scope="col" className="num">Changed</th>
                  <th scope="col" className="num">Removed</th>
                  <th scope="col" className="num w-20 whitespace-normal">Already known</th>
                  <th scope="col" className="num w-24 whitespace-normal">In another month</th>
                  <th scope="col" className="num">Rejected</th>
                </tr>
              </thead>
              <tbody>{list.data.items.map((item) => <ImportRow key={item.id} item={item} />)}</tbody>
            </table>
          </div>
          <Pager
            page={list.data.page}
            size={list.data.size}
            total={list.data.total}
            what="uploads"
            onPage={goTo}
          />
        </div>
      ) : null}

      {dialogOpen ? (
        <UploadDialog
          kind={dialog}
          defaultMonth={isMonth(monthOfLink) ? monthOfLink : (chosenMonth ?? '')}
          demo={info.data?.demo === true}
          onClose={() => {
            const kind = dialog;
            setDialog(null);
            if (params.has('upload') || params.has('month')) {
              setParams((current) => { const copy = new URLSearchParams(current); copy.delete('upload'); copy.delete('month'); return copy; }, { replace: true });
            }
            window.setTimeout(() => (kind === 'PURCHASES' ? purchasesButton : supplierButton).current?.focus(), 0);
          }}
        />
      ) : null}
    </Screen>
  );
}
