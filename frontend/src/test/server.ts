import { HttpResponse, http } from 'msw';
import { setupServer } from 'msw/node';
import type { CodeSent, DemoAccount, Import, Info, MonthSummary, Overview, Problem, User } from '../api/types';

export const server = setupServer();

export const demoAccounts: DemoAccount[] = [
  { username: 'nimal', email: 'nimal@vatmatch.example', password: 'demo-pass-1', displayName: 'Nimal', role: 'PREPARER' },
  { username: 'kamala', email: 'kamala@vatmatch.example', password: 'demo-pass-2', displayName: 'Kamala', role: 'APPROVER' },
];

export const info = (demo: boolean): Info => ({ version: '1.0.0', commit: 'abc1234', demo, mail: false, demoAccounts: demo ? demoAccounts : [] });
export const nimal: User = { username: 'nimal', displayName: 'Nimal', role: 'PREPARER' };
export const months: MonthSummary[] = [{ month: '2026-10', records: 4411 }, { month: '2026-09', records: 3900 }];

export const notSignedIn = () =>
  HttpResponse.json({ title: 'Not signed in', status: 401, code: 'NOT_SIGNED_IN' } satisfies Problem, {
    status: 401,
    headers: { 'Content-Type': 'application/problem+json' },
  });

/** The answers of a server in which somebody is signed in. */
export const signedInHandlers = (demo = true) => [
  http.get('/api/info', () => HttpResponse.json(info(demo))),
  http.get('/api/me', () => HttpResponse.json(nimal)),
  http.get('/api/months', () => HttpResponse.json(months)),
  http.get('/api/months/:month/overview', ({ params }) => HttpResponse.json(emptyOverview(String(params.month)))),
  http.get('/api/months/:month/suppliers', () => HttpResponse.json([])),
  http.get('/api/demo/samples', () => HttpResponse.json([])),
  http.get('/api/history', () => HttpResponse.json({ page: 0, size: 50, total: 0, items: [] })),
  http.get('/api/months/:month/supplier-list', () => HttpResponse.json([])),
  http.get('/api/imports', () => HttpResponse.json({ page: 0, size: 25, total: 0, items: [] })),
  http.get('/api/unrecorded-invoices', () => HttpResponse.json({ page: 0, size: 50, total: 0, items: [] })),
  http.get('/api/waiting-credit-notes', () => HttpResponse.json({ page: 0, size: 50, total: 0, items: [] })),
  http.get('/api/months/:month/records', () => HttpResponse.json({ page: 0, size: 50, total: 0, run: 1, vat: '0.00', vatToClaim: '0.00', items: [] })),
];

export const unexpected = () =>
  HttpResponse.json({ title: 'Something went wrong', status: 500, code: 'UNEXPECTED_ERROR' } satisfies Problem, {
    status: 500,
    headers: { 'Content-Type': 'application/problem+json' },
  });

/** An empty month, so that a frame test can open any screen without a handler of its own. */
export const emptyOverview = (month: string): Overview => ({
  month,
  run: 1,
  waitingForApproval: { records: 0, vat: '0.00' },
  approved: { records: 0, vat: '0.00' },
  mismatches: { records: 0, vat: '0.00' },
  results: (['MATCHED', 'AMOUNT_DIFFERS', 'POSSIBLE_DUPLICATE', 'NOT_REPORTED', 'UNCLEAR'] as const).map((result) => ({ result, records: 0, vat: '0.00' })),
  amountDiffers: { net: 0, vat: 0, both: 0 },
  changedLater: 0,
  unrecordedInvoices: { invoices: 0, vat: '0.00' },
  waitingCreditNotes: 0,
  latestUploads: [],
});

/** One upload as the contract describes it. */
export const imp = (change: Partial<Import> = {}): Import => ({
  id: 7, kind: 'PURCHASES', month: '2026-10', fileName: 'october.csv', run: 18, added: 4821, changed: 0, removed: 0, repeated: 0,
  rejected: 0, outsideMonth: 0, importedBy: 'nimal', importedAt: '2026-10-31T10:00:00Z', ...change,
});

/** A refusal of the server as api.yaml describes it: the problem with its code, and for a limit the header Retry-After. */
export const refused = (status: number, code: Problem['code'], retryAfter?: number) =>
  HttpResponse.json({ title: 'Refused', status, code } satisfies Problem, {
    status,
    headers: { 'Content-Type': 'application/problem+json', ...(retryAfter === undefined ? {} : { 'Retry-After': String(retryAfter) }) },
  });

/** The answer of the first step and of "send a new code" (CodeSent). A demo account gets the code itself. */
export const codeSent = (change: Partial<CodeSent> = {}): CodeSent => ({ sentTo: 'n***@vatmatch.example', resendAfterSeconds: 30, demoCode: null, ...change });
