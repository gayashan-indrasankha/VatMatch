import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router';
import { useMonthChoice } from '../../app/monthChoice';
import { ApiError, fetchSample, importPurchases, importSupplierDocuments, listImportProblems, listSamples, removalsOf } from '../../api/client';
import { SESSION_ENDED } from '../../app/session';
import type { Import, RemovalsProblem } from '../../api/types';
import { Icon } from '../../ui/icons';
import { formatCount, formatMonth, isMonth, plural } from '../../ui/money';

export type UploadKind = 'PURCHASES' | 'SUPPLIER_DOCUMENTS';

const MAX_BYTES = 20 * 1024 * 1024;
const PROBLEMS_SHOWN = 20;

const TEXT = {
  PURCHASES: { title: 'Upload purchase records', fileLabel: 'File of purchase records', fileKind: '(CSV, at most 20 MB)', accept: '.csv,text/csv', sample: /\.csv$/i },
  SUPPLIER_DOCUMENTS: { title: 'Upload supplier invoices', fileLabel: 'File of supplier invoices', fileKind: '(one XML file or a zip, at most 20 MB)', accept: '.xml,.zip,application/xml,text/xml,application/zip', sample: /\.(xml|zip)$/i },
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
    if (error.status === 507) return { text: `Nothing was saved. ${error.problem?.detail ?? 'The demo is full. Reset the demo to go on.'}` };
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
    <section aria-labelledby="samples-heading">
      <h3 id="samples-heading" className="label">Sample files of the demo</h3>
      <ul className="mt-1.5 divide-y divide-line border-y border-line">
        {fitting.map((sample) => (
          <li key={sample.name} className="py-3">
            <p className="mb-2 text-ink-2">{sample.description}</p>
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <button
              type="button"
              className="btn btn-secondary btn-small"
              onClick={() => {
                setError(false);
                fetchSample(sample.name).then((file) => onPick(file, sample.name), () => setError(true));
              }}
            >
              Use {sample.name}
            </button>
            <a className="link text-xs" href={`/api/demo/samples/${encodeURIComponent(sample.name)}`} download={sample.name}>Download {sample.name}</a>
            </div>
          </li>
        ))}
      </ul>
      {error ? <p role="alert" className="mt-2 text-red-ink">The sample file could not be loaded. Choose a file from your computer instead.</p> : null}
    </section>
  );
}

function Rejected({ result }: { result: Import }) {
  const problems = useQuery({ queryKey: ['import-problems', result.id, 0, PROBLEMS_SHOWN], queryFn: () => listImportProblems(result.id, 0, PROBLEMS_SHOWN), retry: false });
  const what = result.kind === 'PURCHASES' ? plural(result.rejected, 'row', 'rows') : plural(result.rejected, 'file', 'files');
  return (
    <section aria-labelledby="rejected-heading">
      <h3 id="rejected-heading" className="mb-1.5 font-semibold">{what} rejected</h3>
      {problems.isPending ? <p role="status" className="text-ink-2">Loading the reasons...</p> : null}
      {problems.isError ? (
        <p role="alert" className="notice notice-bad">
          The reasons could not be loaded.{' '}
          <button type="button" onClick={() => void problems.refetch()} className="btn btn-secondary btn-small ml-2">Try again</button>
        </p>
      ) : null}
      {problems.data ? (
        <>
          <ul className="max-h-44 divide-y divide-line overflow-y-auto rounded-md border border-line">
            {problems.data.items.map((item) => (
              <li key={`${item.place}|${item.problem}`} className="px-3 py-2 wrap-anywhere"><span className="font-semibold">{item.place}</span>: {item.problem}</li>
            ))}
          </ul>
          {problems.data.total > problems.data.items.length ? (
            <p className="mt-2 text-xs text-ink-2">{formatCount(problems.data.total - problems.data.items.length)} more are not shown here. Close this window and use "Show rejected" in the table of uploads to read them.</p>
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
    <div className="space-y-4" role="status">
      <p>
        Saved {result.fileName}{purchases && result.month ? ` for ${formatMonth(result.month)}` : ''}.{' '}
        {nothing ? 'It changed no record, so no new run started. The list stays at run ' : 'The records were matched again in run '}
        {result.run}.
      </p>
      <ul className="divide-y divide-line border-y border-line tabular-nums">
        {([[result.added, 'added'], [result.changed, 'changed'], [result.removed, 'removed'], [result.repeated, 'already known and ignored'], [result.rejected, 'rejected']] as const).map(([count, what]) => (
          <li key={what} className={`py-2 ${count === 0 ? 'text-ink-3' : 'font-semibold'}`}>{`${formatCount(count)} ${what}`}</li>
        ))}
      </ul>
      {purchases && result.outsideMonth > 0 ? (
        <p role="alert" className="notice notice-warn">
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
    <div className="dialog-back">
      <dialog
        ref={box}
        open
        aria-modal="true"
        aria-labelledby={titleId}
        className="dialog"
        onKeyDown={(event) => {
          if (event.key === 'Escape' && !busy) onClose();
          if (event.key === 'Tab') keepFocusInside(event, box.current, heading.current);
        }}
      >
        <h2 id={titleId} ref={heading} tabIndex={-1} className="dialog-title">
          {step.step === 'confirm' ? `This file removes ${step.problem.removals.toLocaleString('en-US')} records` : step.step === 'done' ? 'Upload finished' : text.title}
        </h2>

        {step.step === 'form' ? (
          <form
            className="space-y-5"
            onSubmit={(event) => {
              event.preventDefault();
              void send();
            }}
          >
            <p className="text-ink-2">Upload made-up data only. Other visitors can see what you upload.</p>
            {kind === 'PURCHASES' ? (
              <div className="space-y-1.5">
                <label htmlFor="upload-month" className="label block">Month of these records<span className="font-normal text-ink-3">, as year and month, for example 2026-10</span></label>
                <input id="upload-month" className="field block w-40 tabular-nums" value={month} onChange={(event) => setMonth(event.target.value.trim())} inputMode="numeric" placeholder="2026-10" aria-invalid={!monthOk} aria-describedby="upload-month-hint" />
                <p id="upload-month-hint" className={`text-xs ${monthOk ? 'text-ink-2' : 'text-red-ink'}`}>
                  {monthOk ? `The file replaces the records of ${formatMonth(month)}.` : 'Write the month as four digits, a dash and two digits.'}
                </p>
              </div>
            ) : null}
            <div className="space-y-1.5">
              <label htmlFor="upload-file" className="label block">{text.fileLabel} <span className="font-normal text-ink-3">{text.fileKind}</span></label>
              {/* The file input of the browser covers the whole box and is see-through. So a click, a dropped file and the keyboard all work as they do without the box. */}
              <div className={`relative flex min-h-18 items-center gap-3.5 rounded-md border px-4 py-3 outline-offset-2 outline-blue has-focus-visible:outline-2 ${file ? 'border-blue bg-blue-soft' : 'border-dashed border-control bg-canvas hover:border-blue hover:bg-blue-soft'}`}>
                <Icon name={file ? 'file' : 'imports'} className="size-5 text-blue-ink" />
                <div id="upload-file-chosen" className="min-w-0">
                  {file ? <p className="font-semibold wrap-anywhere">Chosen: {file.name}, {Math.ceil(file.size / 1024).toLocaleString('en-US')} KB</p> : null}
                  <p className={file ? 'text-xs text-ink-2' : ''}><span className="font-semibold text-blue-ink">{file ? 'Choose another file' : 'Choose a file'}</span> or drop it here</p>
                </div>
                <input
                  id="upload-file"
                  type="file"
                  accept={text.accept}
                  aria-describedby="upload-file-chosen"
                  className="absolute inset-0 size-full cursor-pointer opacity-0"
                  key={file ? `${file.name}:${file.size}` : 'none'}
                  onChange={(event) => setFile(event.target.files?.[0] ?? null)}
                />
              </div>
              {tooBig ? <p role="alert" className="text-red-ink">This file is larger than 20 MB. The server refuses it.</p> : null}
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
              <p role="alert" className="notice notice-bad">
                {problem.text} {problem.signIn ? <Link to="/sign-in" state={SESSION_ENDED} className="link">Sign in again</Link> : null}
              </p>
            ) : null}
            <div className="dialog-actions">
              <button type="submit" className="btn btn-primary" disabled={!file || !monthOk || tooBig || busy}>{busy ? 'Uploading...' : 'Upload'}</button>
              <button type="button" className="btn btn-secondary" onClick={onClose} disabled={busy}>Cancel</button>
            </div>
          </form>
        ) : null}

        {step.step === 'confirm' ? (
          <form
            className="space-y-5"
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
              <div>
                <p className="label mb-1.5">
                  {step.problem.examples.length < step.problem.removals ? `The first ${step.problem.examples.length} references` : 'The references'}
                </p>
                <ul className="number max-h-36 columns-2 overflow-y-auto rounded-md bg-canvas px-3 py-2 sm:columns-3">
                  {step.problem.examples.map((reference) => <li key={reference}>{reference}</li>)}
                </ul>
              </div>
            ) : null}
            <div className="space-y-1.5">
              <label htmlFor="upload-confirm" className="label block">To confirm, type the number of records that will be removed: {step.problem.removals}</label>
              <input id="upload-confirm" className="field block w-40 tabular-nums" value={typed} onChange={(event) => setTyped(event.target.value.trim())} inputMode="numeric" autoComplete="off" />
            </div>
            {problem ? <p role="alert" className="notice notice-bad">{problem.text}</p> : null}
            <div className="dialog-actions">
              <button type="submit" className="btn btn-danger" disabled={typed !== String(step.problem.removals) || busy}>
                {busy ? 'Uploading...' : `Remove ${step.problem.removals.toLocaleString('en-US')} records and upload`}
              </button>
              <button type="button" className="btn btn-secondary" onClick={onClose} disabled={busy}>Cancel, change nothing</button>
            </div>
          </form>
        ) : null}

        {step.step === 'done' ? (
          <>
            <Result result={step.result} />
            <div className="dialog-actions">
              <button type="button" className="btn btn-primary" onClick={onClose}>Close</button>
            </div>
          </>
        ) : null}
      </dialog>
    </div>,
    document.body,
  );
}
