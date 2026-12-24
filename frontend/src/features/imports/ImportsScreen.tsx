import { useQuery } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import { listImportProblems, listImports } from '../../api/client';
import type { Import } from '../../api/types';
import { useInfo, useMe, useMonths } from '../../app/session';
import { formatCount, formatDate, formatMonth, isMonth, plural } from '../../ui/money';
import { Pager } from '../../ui/Pager';
import { Screen } from '../../ui/Screen';
import { Empty, Loading, QueryError } from '../../ui/states';
import { UploadDialog, type UploadKind } from './UploadDialog';

const SIZE = 25;
const PROBLEMS = 50;
const primary = 'rounded bg-blue-800 px-3 py-1 font-medium text-white hover:bg-blue-900';
const secondary = 'rounded border border-slate-500 bg-white px-3 py-1 hover:bg-slate-100';
const num = 'px-2 py-1 text-right tabular-nums';

const when = (iso: string) => `${formatDate(iso)}, ${iso.slice(11, 16)} UTC`;

function Problems({ item }: { item: Import }) {
  const [page, setPage] = useState(0);
  const problems = useQuery({ queryKey: ['import-problems', item.id, page, PROBLEMS], queryFn: () => listImportProblems(item.id, page, PROBLEMS), retry: false });
  return (
    <div className="sticky left-0 w-[calc(100vw-3rem)] max-w-3xl space-y-2">
      {problems.isPending ? <Loading what="the reasons" /> : null}
      {problems.isError ? <QueryError error={problems.error} what="The reasons" onRetry={() => void problems.refetch()} /> : null}
      {problems.data ? (
        <>
          <table className="text-sm">
            <caption className="pb-1 text-left font-semibold">Rejected {item.kind === 'PURCHASES' ? 'rows' : 'files'} of {item.fileName}</caption>
            <thead className="text-left text-slate-700">
              <tr>
                <th scope="col" className="py-1 pr-4 font-medium">{item.kind === 'PURCHASES' ? 'Line' : 'File'}</th>
                <th scope="col" className="py-1 font-medium">Reason</th>
              </tr>
            </thead>
            <tbody>
              {problems.data.items.map((row) => (
                <tr key={`${row.place}|${row.problem}`} className="border-t border-slate-200">
                  <th scope="row" className="py-1 pr-4 text-left font-normal">{row.place}</th>
                  <td className="py-1">{row.problem}</td>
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
      <tr className="border-t border-slate-200 align-top">
        <th scope="row" className="py-1 pr-2 text-left font-normal">
          <span className="block break-all">{item.fileName}</span>
          <span className="block text-slate-700">{when(item.importedAt)}, {item.importedBy}</span>
        </th>
        <td className="px-2 py-1">{purchases ? 'Purchase records' : 'Supplier invoices'}</td>
        <td className="px-2 py-1">{item.month ? formatMonth(item.month) : 'All months'}</td>
        <td className={num}>{formatCount(item.run)}</td>
        <td className={num}>{formatCount(item.added)}</td>
        <td className={num}>{formatCount(item.changed)}</td>
        <td className={num}>{formatCount(item.removed)}</td>
        <td className={num}>{formatCount(item.repeated)}</td>
        <td className={num}>{formatCount(item.outsideMonth)}</td>
        <td className={num}>
          {item.rejected > 0 ? (
            <button type="button" aria-expanded={open} onClick={() => setOpen(!open)} className="text-blue-900 underline hover:bg-blue-50">
              {open ? 'Hide' : 'Show'} {formatCount(item.rejected)} rejected
            </button>
          ) : (
            '0'
          )}
        </td>
      </tr>
      {open ? (
        <tr>
          <td colSpan={10} className="bg-slate-50 px-2 py-2"><Problems item={item} /></td>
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
  const months = useMonths();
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
    <Screen title="Imports">
      {isPreparer ? (
        <div className="flex flex-wrap gap-2">
          <button type="button" ref={purchasesButton} className={primary} onClick={() => setDialog('PURCHASES')}>Upload purchase records</button>
          <button type="button" ref={supplierButton} className={secondary} onClick={() => setDialog('SUPPLIER_DOCUMENTS')}>Upload supplier invoices</button>
        </div>
      ) : (
        <p className="text-sm text-slate-700">Only a preparer can upload files.</p>
      )}

      {list.isPending ? <Loading what="the uploads" /> : null}
      {list.isError ? <QueryError error={list.error} what="The uploads" onRetry={() => void list.refetch()} /> : null}
      {list.data && list.data.items.length === 0 && list.data.total > 0 ? (
        <Empty>
          <p>This page is past the last page. There are {plural(list.data.total, 'upload', 'uploads')}, on {plural(pages, 'page', 'pages')}.</p>
          <button type="button" onClick={() => goTo(pages - 1)} className={`mt-2 ${primary}`}>Go to the last page</button>
        </Empty>
      ) : null}
      {list.data && list.data.items.length === 0 && list.data.total === 0 ? <Empty>Nothing was uploaded yet. {isPreparer ? 'Upload the purchase records of a month first, then the supplier invoices.' : 'A preparer has to upload the files first.'}</Empty> : null}
      {list.data && list.data.items.length > 0 ? (
        <div className="space-y-2">
          <div className="overflow-x-auto">
            <table className="w-full min-w-[52rem] text-sm">
              <caption className="pb-1 text-left text-base font-semibold">Uploads, newest first</caption>
              <thead className="text-left text-slate-700">
                <tr>
                  <th scope="col" className="py-1 pr-2 font-medium">File</th>
                  <th scope="col" className="px-2 font-medium">What</th>
                  <th scope="col" className="px-2 font-medium">Month</th>
                  <th scope="col" className="px-2 text-right font-medium">Run</th>
                  <th scope="col" className="px-2 text-right font-medium">Added</th>
                  <th scope="col" className="px-2 text-right font-medium">Changed</th>
                  <th scope="col" className="px-2 text-right font-medium">Removed</th>
                  <th scope="col" className="px-2 text-right font-medium">Already known</th>
                  <th scope="col" className="px-2 text-right font-medium">In another month</th>
                  <th scope="col" className="px-2 text-right font-medium">Rejected</th>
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
          defaultMonth={isMonth(monthOfLink) ? monthOfLink : (months.data?.[0]?.month ?? '')}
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
