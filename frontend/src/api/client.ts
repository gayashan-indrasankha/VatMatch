import type {
  ApprovableIds,
  Approval,
  ApprovalProblem,
  ApprovalRequest,
  ChangedLaterPage,
  CodeSent,
  CreditNotePage,
  DemoAccount,
  HistoryPage,
  Import,
  ImportPage,
  ImportProblemPage,
  Info,
  InvoicePage,
  MonthSummary,
  NewNote,
  Note,
  Overview,
  Problem,
  RecordDetail,
  RecordHistory,
  RecordPage,
  RemovalsProblem,
  Sample,
  SupplierSummary,
  SupplierToAsk,
  User,
} from './types';

/** An answer of the server that was not 2xx. The problem is the body of RFC 9457 from the contract, when there was one. */
export class ApiError extends Error {
  readonly status: number;
  readonly problem: Problem | undefined;
  /** Seconds from the Retry-After header of a 429 or a 503, when the server sent one. */
  readonly retryAfter: number | undefined;

  constructor(status: number, problem?: Problem, retryAfter?: number) {
    super(problem?.title ?? `The server answered ${status}`);
    this.status = status;
    this.problem = problem;
    this.retryAfter = retryAfter;
  }
}

function xsrfToken(): string | undefined {
  const entry = document.cookie.split('; ').find((part) => part.startsWith('XSRF-TOKEN='));
  return entry ? decodeURIComponent(entry.slice('XSRF-TOKEN='.length)) : undefined;
}

async function send<T>(method: 'GET' | 'POST', path: string, body?: unknown, extra: Record<string, string> = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json', ...extra };
  if (body !== undefined && !(body instanceof FormData)) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    const token = xsrfToken();
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  const response = await fetch(path, {
    method,
    headers,
    credentials: 'same-origin',
    ...(body === undefined ? {} : { body: body instanceof FormData ? body : JSON.stringify(body) }),
  });
  if (!response.ok) {
    const problem = (await response.json().catch(() => undefined)) as Problem | undefined;
    const wait = Number(response.headers.get('Retry-After'));
    throw new ApiError(response.status, problem, Number.isFinite(wait) && wait > 0 ? wait : undefined);
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export const getInfo = () => send<Info>('GET', '/api/info');
export const getMe = () => send<User>('GET', '/api/me');
export const login = (username: string, password: string) => send<User>('POST', '/api/login', { username, password });
/** The two steps of the sign-in (R23). The first one sends a code, and the second one takes it. */
export const signIn = (email: string, password: string) => send<CodeSent>('POST', '/api/sign-in', { email, password });
export const signInWithCode = (code: string) => send<User>('POST', '/api/sign-in/code', { code });
export const resendCode = () => send<CodeSent>('POST', '/api/sign-in/resend');
export const logout = () => send<void>('POST', '/api/logout');
export const listMonths = () => send<MonthSummary[]>('GET', '/api/months');

export const getOverview = (month: string) => send<Overview>('GET', `/api/months/${month}/overview`);
export const listSuppliers = (month: string) => send<SupplierSummary[]>('GET', `/api/months/${month}/suppliers`);
export const listRecords = (month: string, query: string) =>
  send<RecordPage>('GET', `/api/months/${month}/records${query ? `?${query}` : ''}`);

/** The ids of the matched records that fit the supplier and the search, for Select all. At most 5,000. */
export const listApprovableIds = (month: string, supplier: string, search: string) => {
  const query = new URLSearchParams();
  if (supplier) query.set('supplier', supplier);
  if (search) query.set('search', search);
  const text = query.toString();
  return send<ApprovableIds>('GET', `/api/months/${month}/record-ids${text ? `?${text}` : ''}`);
};

/** Approves the records. A retry of the same decision sends the same key, so it cannot approve twice (R15). */
export const approve = (request: ApprovalRequest, key: string) => send<Approval>('POST', '/api/approvals', request, { 'Idempotency-Key': key });

/** The answer 409 lists every selected record that could not be approved, each with its reason (R14). */
export const refusalOf = (error: unknown): ApprovalProblem | undefined =>
  error instanceof ApiError && error.status === 409 && error.problem?.code === 'RECORDS_CHANGED' ? (error.problem as ApprovalProblem) : undefined;

export const getRecord = (id: number) => send<RecordDetail>('GET', `/api/records/${id}`);
export const getRecordHistory = (recordRef: string) => send<RecordHistory>('GET', `/api/record-history?recordRef=${encodeURIComponent(recordRef)}`);
export const listHistory = (page: number, size: number) => send<HistoryPage>('GET', `/api/history?page=${page}&size=${size}`);

const fileBody = (file: File) => {
  const form = new FormData();
  form.append('file', file);
  return form;
};

/** The answer 409 carries the number of records that would go, so a screen can ask the preparer to confirm it. */
export const removalsOf = (error: unknown): RemovalsProblem | undefined =>
  error instanceof ApiError && error.status === 409 && error.problem?.code === 'REMOVALS_NOT_CONFIRMED'
    ? (error.problem as RemovalsProblem)
    : undefined;

export const importPurchases = (month: string, file: File, confirmedRemovals?: number) =>
  send<Import>('POST', `/api/months/${month}/purchases${confirmedRemovals === undefined ? '' : `?confirmedRemovals=${confirmedRemovals}`}`, fileBody(file));
export const importSupplierDocuments = (file: File) => send<Import>('POST', '/api/supplier-documents', fileBody(file));

const pageQuery = (page: number, size: number) => `page=${page}&size=${size}`;
export const listImports = (page: number, size: number) => send<ImportPage>('GET', `/api/imports?${pageQuery(page, size)}`);
export const listImportProblems = (id: number, page: number, size: number) =>
  send<ImportProblemPage>('GET', `/api/imports/${id}/problems?${pageQuery(page, size)}`);
export const listUnrecordedInvoices = (page: number, size: number, supplier: string, search: string) => {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  if (supplier) query.set('supplier', supplier);
  if (search) query.set('search', search);
  return send<InvoicePage>('GET', `/api/unrecorded-invoices?${query}`);
};
export const listWaitingCreditNotes = (page: number, size: number) =>
  send<CreditNotePage>('GET', `/api/waiting-credit-notes?${pageQuery(page, size)}`);

export const listSamples = () => send<Sample[]>('GET', '/api/demo/samples');
/** One sample file, ready to be chosen like a file from the disk. */
export async function fetchSample(name: string): Promise<File> {
  const response = await fetch(`/api/demo/samples/${encodeURIComponent(name)}`, { credentials: 'same-origin' });
  if (!response.ok) throw new ApiError(response.status);
  return new File([await response.blob()], name);
}

export type { DemoAccount };

export const addNote = (recordId: number, note: NewNote) => send<Note>('POST', `/api/records/${recordId}/notes`, note);

const supplierQuery = (supplier: string) => (supplier ? `?supplier=${encodeURIComponent(supplier)}` : '');
export const getSupplierList = (month: string, supplier: string) => send<SupplierToAsk[]>('GET', `/api/months/${month}/supplier-list${supplierQuery(supplier)}`);
/** The address of the CSV download. It has the same filter as the list on the screen, so both have the same rows (R12). */
export const supplierCsvAddress = (month: string, supplier: string) => `/api/months/${month}/supplier-list.csv${supplierQuery(supplier)}`;

export const listChangedLater = (month: string, page: number, size: number) =>
  send<ChangedLaterPage>('GET', `/api/approvals/changed-later?month=${month}&${pageQuery(page, size)}`);

/** Empties the data and loads the samples again. The server answers 404 when demo mode is off. */
export const resetDemo = () => send<void>('POST', '/api/demo/reset');
