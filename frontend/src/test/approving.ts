import { HttpResponse, http } from 'msw';
import type { Approval, ApprovalProblem, RecordPage, RecordRow, User } from '../api/types';
import { server, signedInHandlers } from './server';

export const kamala: User = { username: 'kamala', displayName: 'Kamala', role: 'APPROVER' };

/** A matched record. The company's VAT and the VAT to claim differ on purpose, as they do after a credit note. */
export const matched = (id: number, patch: Partial<RecordRow> = {}): RecordRow => ({
  id,
  recordRef: `PV-${1000 + id}`,
  supplierTin: '999100001',
  supplierName: 'Sample Paper',
  invoiceNumber: `26OCT_COL_${id}`,
  invoiceDate: '2026-10-07',
  net: '10000.00',
  vat: '1800.00',
  vatToClaim: '1000.10',
  result: 'MATCHED',
  reason: 'SAME_NUMBER',
  difference: null,
  message: 'Matched: same number',
  matchedNumber: `26OCT_COL_${id}`,
  approved: false,
  changedInRun: 17,
  latestDecision: null,
  ...patch,
});

export const differs = (id: number): RecordRow =>
  matched(id, { result: 'AMOUNT_DIFFERS', reason: 'CREDIT_NOTE_NOT_DEDUCTED', difference: 'BOTH', vatToClaim: null, message: 'A credit note took Rs 5,000.00 off this invoice.' });

export const recordPage = (items: RecordRow[], patch: Partial<RecordPage> = {}): RecordPage => ({
  page: 0, size: 50, total: items.length, run: 17, vat: '0.00', vatToClaim: '0.00', items, ...patch,
});

export const approval = (patch: Partial<Approval> = {}): Approval => ({
  id: 3, records: 3, net: '30000.00', vat: '3000.30', viewedRun: 17, approvedBy: 'kamala', approvedAt: '2026-10-31T10:06:00Z', ...patch,
});

export const refusal = (patch: Partial<ApprovalProblem> = {}): ApprovalProblem => ({
  title: 'Nothing was approved', status: 409, code: 'RECORDS_CHANGED', currentRun: 18, records: [{ id: 2, recordRef: 'PV-1002', problem: 'CHANGED' }], ...patch,
});

export const problemJson = (body: object, status: number, headers: Record<string, string> = {}) =>
  HttpResponse.json(body, { status, headers: { 'Content-Type': 'application/problem+json', ...headers } });

/** A server with an approver signed in, which answers the list of October 2026 with the given page. */
export function serveApprover(items: RecordRow[], patch: Partial<RecordPage> = {}, user: User = kamala) {
  server.use(
    http.get('/api/me', () => HttpResponse.json(user)),
    http.get('/api/months/2026-10/records', () => HttpResponse.json(recordPage(items, patch))),
    ...signedInHandlers(),
  );
}
