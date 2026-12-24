import type { DemoAccount, Info, MonthSummary, Overview, Problem, RecordPage, SupplierSummary, User } from './types';

/** An answer of the server that was not 2xx. The problem is the body of RFC 9457 from the contract, when there was one. */
export class ApiError extends Error {
  readonly status: number;
  readonly problem: Problem | undefined;

  constructor(status: number, problem?: Problem) {
    super(problem?.title ?? `The server answered ${status}`);
    this.status = status;
    this.problem = problem;
  }
}

function xsrfToken(): string | undefined {
  const entry = document.cookie.split('; ').find((part) => part.startsWith('XSRF-TOKEN='));
  return entry ? decodeURIComponent(entry.slice('XSRF-TOKEN='.length)) : undefined;
}

async function send<T>(method: 'GET' | 'POST', path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    const token = xsrfToken();
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  const response = await fetch(path, {
    method,
    headers,
    credentials: 'same-origin',
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  });
  if (!response.ok) {
    const problem = (await response.json().catch(() => undefined)) as Problem | undefined;
    throw new ApiError(response.status, problem);
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

export const getInfo = () => send<Info>('GET', '/api/info');
export const getMe = () => send<User>('GET', '/api/me');
export const login = (username: string, password: string) => send<User>('POST', '/api/login', { username, password });
export const logout = () => send<void>('POST', '/api/logout');
export const listMonths = () => send<MonthSummary[]>('GET', '/api/months');

export const getOverview = (month: string) => send<Overview>('GET', `/api/months/${month}/overview`);
export const listSuppliers = (month: string) => send<SupplierSummary[]>('GET', `/api/months/${month}/suppliers`);
export const listRecords = (month: string, query: string) =>
  send<RecordPage>('GET', `/api/months/${month}/records${query ? `?${query}` : ''}`);

export type { DemoAccount };
