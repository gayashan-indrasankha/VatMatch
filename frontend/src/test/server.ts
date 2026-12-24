import { HttpResponse, http } from 'msw';
import { setupServer } from 'msw/node';
import type { DemoAccount, Info, MonthSummary, Problem, User } from '../api/types';

export const server = setupServer();

export const demoAccounts: DemoAccount[] = [
  { username: 'nimal', password: 'demo-pass-1', displayName: 'Nimal', role: 'PREPARER' },
  { username: 'kamala', password: 'demo-pass-2', displayName: 'Kamala', role: 'APPROVER' },
];

export const info = (demo: boolean): Info => ({ version: '1.0.0', commit: 'abc1234', demo, demoAccounts: demo ? demoAccounts : [] });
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
];

export const unexpected = () =>
  HttpResponse.json({ title: 'Something went wrong', status: 500, code: 'UNEXPECTED_ERROR' } satisfies Problem, {
    status: 500,
    headers: { 'Content-Type': 'application/problem+json' },
  });
