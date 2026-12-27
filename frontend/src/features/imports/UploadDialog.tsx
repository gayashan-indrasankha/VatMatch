import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router';
import { useMonthChoice } from '../../app/monthChoice';
import { ApiError, fetchSample, importPurchases, importSupplierDocuments, listImportProblems, listSamples, removalsOf } from '../../api/client';
import type { Import, RemovalsProblem } from '../../api/types';
import { formatCount, formatMonth, isMonth, plural } from '../../ui/money';

export type UploadKind = 'PURCHASES' | 'SUPPLIER_DOCUMENTS';

const MAX_BYTES = 20 * 1024 * 1024;
const PROBLEMS_SHOWN = 20;
const link = 'text-blue-900 underline hover:bg-blue-50';
const field = 'block w-full rounded border border-slate-500 bg-white px-2 py-1';
const secondary = 'rounded border border-slate-500 bg-white px-3 py-1 enabled:hover:bg-slate-100 disabled:text-slate-500';
const primary = 'rounded bg-blue-800 px-3 py-1 font-medium text-white enabled:hover:bg-blue-900 disabled:bg-slate-500';

const TEXT = {
  PURCHASES: { title: 'Upload purchase records', fileLabel: 'File of purchase records (CSV, at most 20 MB)', accept: '.csv,text/csv', sample: /\.csv$/i },
  SUPPLIER_DOCUMENTS: { title: 'Upload supplier invoices', fileLabel: 'File of supplier invoices (one XML file or a zip, at most 20 MB)', accept: '.xml,.zip,application/xml,text/xml,application/zip', sample: /\.(xml|zip)$/i },
} as const;

/** The month of each sample file of purchase records. The demo data of the server is made for these months. */
const SAMPLE_MONTH: Record<string, string> = { 'purchases.csv': '2026-10' };

type Step = { step: 'form' } | { step: 'confirm'; problem: RemovalsProblem } | { step: 'done'; result: Import };

/** The sentence for an upload that failed. Nothing is saved in any of these cases, except where the text says otherwise. */
function failure(error: unknown): { text: string; signIn?: boolean } {
  if (error instanceof ApiError) {
    if (error.status === 401) return { text: 'Your session ended. Nothing was saved.', signIn: true };
    if (error.status === 413) return { text: 'The file is larger than 20 MB. Nothing was saved. Split it, or remove what you do not need.' };
    if (error.status === 503) {
      const wait = error.retryAfter ? ` Try again in ${error.retryAfter} seconds.` : ' Try again in a moment.';
      return { text: `The server is busy with another upload, approval or reset, so this upload did not start. Nothing was saved.${wait}` };
    }
    if (error.status === 400) return { text: `${error.problem?.detail ?? 'The file was refused.'} Nothing was saved.` };
    if (error.status === 507) return { text: `${error.problem?.detail ?? 'The demo is full.'} Nothing was saved. A reset of the demo empties it.` };
    if (error.status === 403) return { text: error.problem?.detail ?? 'Only a preparer can upload files.' };
    return { text: 'The server could not finish the upload. Look at the Imports screen before you try again, to see if it was saved.' };
  }
  return { text: 'The upload got no answer from the server. Look at the Imports screen before you try again, to see if it was saved.' };
}

function Samples({ kind, onPick }: { kind: UploadKind; onPick: (file: File, name: string) => void }) {
  const samples = useQuery({ queryKey: ['samples'], queryFn: listSamples, retry: false });
  const [error, setError] = useState(false);
  const fitting = (samples.data ?? []).filter((sample) => TEXT[kind].sample.test(sample.name));
  if (fitting.length === 0) return null;
  return (
    <section aria-labelledby="samples-heading" className="space-y-1 rounded border border-slate-300 bg-slate-50 p-2">
      <h3 id="samples-heading" className="text-sm font-semibold">Sample files of the demo</h3>
      <ul className="space-y-1 text-sm">
        {fitting.map((sample) => (
          <li key={sample.name} className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              className={secondary}
              onClick={() => {
                setError(false);
                fetchSample(sample.name).then((file) => onPick(file, sample.name), () => setError(true));
              }}
            >
              Use {sample.name}
            </button>
            <a className={link} href={`/api/demo/samples/${encodeURIComponent(sample.name)}`} download={sample.name}>Download {sample.name}</a>
            <span>{sample.description}</span>
          </li>
        ))}
      </ul>
      {error ? <p role="alert" className="text-sm text-red-900">The sample file could not be loaded. Choose a file from your computer instead.</p> : null}
    </section>
  );
}

function Rejected({ result }: { result: Import }) {
  const problems = useQuery({ queryKey: ['import-problems', result.id, 0, PROBLEMS_SHOWN], queryFn: () => listImportProblems(result.id, 0, PROBLEMS_SHOWN), retry: false });
  const what = result.kind === 'PURCHASES' ? plural(result.rejected, 'row', 'rows') : plural(result.rejected, 'file', 'files');
  return (
    <section aria-labelledby="rejected-heading" className="space-y-1">
      <h3 id="rejected-heading" className="text-sm font-semibold">{what} rejected</h3>
      {problems.isPending ? <p role="status" className="text-sm">Loading the reasons...</p> : null}
      {problems.isError ? (
        <p role="alert" className="text-sm">
          The reasons could not be loaded.{' '}
          <button type="button" onClick={() => void problems.refetch()} className={secondary}>Try again</button>
        </p>
      ) : null}
      {problems.data ? (
        <>
          <ul className="max-h-40 space-y-0.5 overflow-y-auto text-sm">
            {problems.data.items.map((item) => (
              <li key={`${item.place}|${item.problem}`}><span className="font-medium">{item.place}</span>: {item.problem}</li>
            ))}
          </ul>
          {problems.data.total > problems.data.items.length ? (
            <p className="text-sm">{formatCount(problems.data.total - problems.data.items.length)} more are not shown here. Close this window and use "Show rejected" in the table of uploads to read them.</p>
          ) : null}
        </>
      ) : null}
    </section>
  );
}

function Result({ result }: { result: Import }) {
  const purchases = result.kind === 'PURCHASES';
  const nothing = result.added + result.changed + result.removed === 0;
  return (
    <div className="space-y-3" role="status">
      <p>
        Saved {result.fileName}{purchases && result.month ? ` for ${formatMonth(result.month)}` : ''}.{' '}
        {nothing ? 'It changed no record, so no new run started. The list stays at run ' : 'The records were matched again in run '}
        {result.run}.
      </p>
      <ul className="text-sm">
        <li>{formatCount(result.added)} added</li>
        <li>{formatCount(result.changed)} changed</li>
        <li>{formatCount(result.removed)} removed</li>
        <li>{formatCount(result.repeated)} already known and ignored</li>
        <li>{formatCount(result.rejected)} rejected</li>
      </ul>
      {purchases && result.outsideMonth > 0 ? (
        <p role="alert" className="rounded border border-amber-600 bg-amber-50 p-2 text-amber-950">
          Warning: {formatCount(result.outsideMonth)} good {result.outsideMonth === 1 ? 'row is' : 'rows are'} dated in another month than {result.month ? formatMonth(result.month) : 'this one'}. Many of them can mean that you chose the wrong month.
        </p>
      ) : null}
      {result.rejected > 0 ? <Rejected result={result} /> : null}
    </div>
  );
}

/** Tab and Shift+Tab go round inside the dialog, so the focus cannot reach the page behind it. */
function keepFocusInside(event: React.KeyboardEvent, box: HTMLElement | null, heading: HTMLElement | null) {
  if (!box) return;
  const items = Array.from(box.querySelectorAll<HTMLElement>('input, button, a[href], select, textarea')).filter((item) => !(item as HTMLButtonElement).disabled);
  const first = items[0];
  const last = items[items.length - 1];
  if (!first || !last) {
    event.preventDefault();
    return;
  }
  const active = document.activeElement;
  if (event.shiftKey && (active === first || active === heading)) {
    event.preventDefault();
    last.focus();
  } else if (!event.shiftKey && active === last) {
    event.preventDefault();
    first.focus();
  }
}

/**
 * The dialog of one upload. A purchase file that would remove records is not saved until the preparer types the number
 * that the server found (R2). Only made-up data may be uploaded (R20).
 */
export function UploadDialog({ kind, defaultMonth, demo, onClose }: { kind: UploadKind; defaultMonth: string; demo: boolean; onClose: () => void }) {
  const text = TEXT[kind];
  const client = useQueryClient();
  const { choose } = useMonthChoice();
  const [month, setMonth] = useState(defaultMonth);
  const [file, setFile] = useState<File | null>(null);
  const [step, setStep] = useState<Step>({ step: 'form' });
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<{ text: string; signIn?: boolean } | null>(null);
  const [typed, setTyped] = useState('');
  const heading = useRef<HTMLHeadingElement>(null);
  const box = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    heading.current?.focus();
  }, [step.step]);

  const monthOk = kind === 'SUPPLIER_DOCUMENTS' || isMonth(month);
  const tooBig = file !== null && file.size > MAX_BYTES;

  async function send(confirmed?: number) {
    if (!file || busy) return;
    setBusy(true);
    setProblem(null);
    try {
      const result = kind === 'PURCHASES' ? await importPurchases(month, file, confirmed) : await importSupplierDocuments(file);
      await client.invalidateQueries();
      if (kind === 'PURCHASES') choose(result.month ?? month);
      setStep({ step: 'done', result });
    } catch (error) {
      const removals = removalsOf(error);
      if (removals && kind === 'PURCHASES') {
        setTyped('');
        setStep({ step: 'confirm', problem: removals });
      } else {
        setProblem(failure(error));
      }
    } finally {
      setBusy(false);
    }
  }

  // The page behind the dialog cannot be reached with the keyboard or a click while the dialog is open.
  useEffect(() => {
    const made: HTMLElement[] = [];
    for (const child of Array.from(document.body.children)) {
      if (child instanceof HTMLElement && !child.contains(box.current) && !child.hasAttribute('inert')) {
        child.setAttribute('inert', '');
        made.push(child);
      }
    }
    return () => made.forEach((child) => { child.removeAttribute('inert'); });
  }, []);

  const titleId = 'upload-title';
  return createPortal(
    <div className="fixed inset-0 z-10 flex items-start justify-center overflow-y-auto bg-slate-900/40 p-4">
      <dialog
        ref={box}
        open
        aria-modal="true"
        aria-labelledby={titleId}
        className="static w-full max-w-xl space-y-3 rounded border border-slate-500 bg-white p-4 text-slate-900 shadow-lg"
        onKeyDown={(event) => {
          if (event.key === 'Escape' && !busy) onClose();
          if (event.key === 'Tab') keepFocusInside(event, box.current, heading.current);
        }}
      >
        <h2 id={titleId} ref={heading} tabIndex={-1} className="text-lg font-semibold">
          {step.step === 'confirm' ? `This file removes ${step.problem.removals.toLocaleString('en-US')} records` : step.step === 'done' ? 'Upload finished' : text.title}
        </h2>

        {step.step === 'form' ? (
          <form
            className="space-y-3"
            onSubmit={(event) => {
              event.preventDefault();
              void send();
            }}
          >
            <p className="text-sm">Upload made-up data only. Other visitors can see what you upload.</p>
            {kind === 'PURCHASES' ? (
              <div className="space-y-1">
                <label htmlFor="upload-month" className="block text-sm font-medium">Month of these records, as year and month, for example 2026-10</label>
                <input id="upload-month" className={field} value={month} onChange={(event) => setMonth(event.target.value.trim())} inputMode="numeric" placeholder="2026-10" aria-invalid={!monthOk} aria-describedby="upload-month-hint" />
                <p id="upload-month-hint" className="text-sm text-slate-700">
                  {monthOk ? `The file replaces the records of ${formatMonth(month)}.` : 'Write the month as four digits, a dash and two digits.'}
                </p>
              </div>
            ) : null}
            <div className="space-y-1">
              <label htmlFor="upload-file" className="block text-sm font-medium">{text.fileLabel}</label>
              <input
                id="upload-file"
                type="file"
                accept={text.accept}
                className={field}
                key={file ? `${file.name}:${file.size}` : 'none'}
                onChange={(event) => setFile(event.target.files?.[0] ?? null)}
              />
              {file ? <p className="text-sm">Chosen: {file.name}, {Math.ceil(file.size / 1024).toLocaleString('en-US')} KB</p> : null}
              {tooBig ? <p role="alert" className="text-sm text-red-900">This file is larger than 20 MB. The server refuses it.</p> : null}
            </div>
            {demo ? <Samples
              kind={kind}
              onPick={(picked, name) => {
                setFile(picked);
                const sampleMonth = kind === 'PURCHASES' ? SAMPLE_MONTH[name] : undefined;
                if (sampleMonth) setMonth(sampleMonth);
              }}
            /> : null}
            {problem ? (
              <p role="alert" className="rounded border border-red-300 bg-red-50 p-2 text-red-900">
                {problem.text} {problem.signIn ? <Link to="/sign-in" className={link}>Sign in again</Link> : null}
              </p>
            ) : null}
            <div className="flex flex-wrap gap-2">
              <button type="submit" className={primary} disabled={!file || !monthOk || tooBig || busy}>{busy ? 'Uploading...' : 'Upload'}</button>
              <button type="button" className={secondary} onClick={onClose} disabled={busy}>Cancel</button>
            </div>
          </form>
        ) : null}

        {step.step === 'confirm' ? (
          <form
            className="space-y-3"
            onSubmit={(event) => {
              event.preventDefault();
              if (typed === String(step.problem.removals)) void send(step.problem.removals);
            }}
          >
            <p>
              {file?.name} does not have {step.problem.removals.toLocaleString('en-US')} records that {formatMonth(month)} has now. If you go on, they are removed from the month. Nothing is saved yet.
              Their earlier versions stay in the history.
            </p>
            {step.problem.examples.length > 0 ? (
              <div className="text-sm">
                <p className="font-medium">
                  {step.problem.examples.length < step.problem.removals ? `The first ${step.problem.examples.length} references` : 'The references'}
                </p>
                <ul className="max-h-32 overflow-y-auto">
                  {step.problem.examples.map((reference) => <li key={reference}>{reference}</li>)}
                </ul>
              </div>
            ) : null}
            <div className="space-y-1">
              <label htmlFor="upload-confirm" className="block text-sm font-medium">To confirm, type the number of records that will be removed: {step.problem.removals}</label>
              <input id="upload-confirm" className={field} value={typed} onChange={(event) => setTyped(event.target.value.trim())} inputMode="numeric" autoComplete="off" />
            </div>
            {problem ? <p role="alert" className="rounded border border-red-300 bg-red-50 p-2 text-red-900">{problem.text}</p> : null}
            <div className="flex flex-wrap gap-2">
              <button type="submit" className={primary} disabled={typed !== String(step.problem.removals) || busy}>
                {busy ? 'Uploading...' : `Remove ${step.problem.removals.toLocaleString('en-US')} records and upload`}
              </button>
              <button type="button" className={secondary} onClick={onClose} disabled={busy}>Cancel, change nothing</button>
            </div>
          </form>
        ) : null}

        {step.step === 'done' ? (
          <>
            <Result result={step.result} />
            <div className="flex flex-wrap gap-2">
              <button type="button" className={primary} onClick={onClose}>Close</button>
            </div>
          </>
        ) : null}
      </dialog>
    </div>,
    document.body,
  );
}
