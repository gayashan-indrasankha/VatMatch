import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { Note, RecordDetail, RecordRow } from '../../api/types';
import { FULL_HISTORY, FULL_NOTES } from '../../test/demoFull';
import { kamala, problemJson } from '../../test/approving';
import { queryClientOf, renderApp } from '../../test/render';
import { server, signedInHandlers } from '../../test/server';

const row: RecordRow = {
  id: 2, recordRef: 'PV-1006', supplierTin: '999100001', supplierName: 'Sample Paper', invoiceNumber: '26OCT_COL_00140', invoiceDate: '2026-10-12',
  net: '40000.00', vat: '7200.00', vatToClaim: null, result: 'AMOUNT_DIFFERS', reason: 'CREDIT_NOTE_NOT_DEDUCTED', difference: 'BOTH',
  message: 'A credit note took Rs 5,000.00 off this invoice.', matchedNumber: '26OCT_COL_00140', approved: false, changedInRun: 18, latestDecision: null,
};
const detail = (notes: Note[], record: RecordRow = row): RecordDetail => ({ run: 18, record, invoice: null, couldBe: [], couldBeCount: 0, usedBy: null, approval: null, notes, changes: [] });
const written: Note = { decision: 'FIXING_OUR_BOOKS', note: 'Voucher will be corrected', writtenBy: 'nimal', writtenAt: '2026-10-31T10:30:00Z', resultChangedSince: false };

/** A server that keeps the notes it is sent, as the real one does. */
function serve(record: RecordRow = row) {
  const notes: Note[] = [];
  const bodies: unknown[] = [];
  server.use(
    http.get('/api/records/2', () => HttpResponse.json(detail(notes, record))),
    http.post('/api/records/2/notes', async ({ request }) => {
      const body = (await request.json()) as { decision: Note['decision']; note?: string };
      bodies.push(body);
      const note: Note = { decision: body.decision, note: body.note ?? null, writtenBy: 'nimal', writtenAt: '2026-10-31T10:30:00Z', resultChangedSince: false };
      notes.unshift(note);
      return HttpResponse.json(note, { status: 201 });
    }),
    ...signedInHandlers(),
  );
  return bodies;
}

describe('Notes on the Record screen', () => {
  it('[R21] a preparer chooses a decision, saves it and sees the note with its writer', async () => {
    const bodies = serve();
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'Asked the supplier' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await screen.findByRole('status')).toHaveTextContent('The note was saved.');
    expect(bodies).toEqual([{ decision: 'ASKED_SUPPLIER' }]);
    expect(await screen.findByText(/Written by nimal, 31 Oct 2026, 10:30 UTC/)).toBeVisible();
    expect(within(screen.getByRole('form', { name: 'Write a note' })).getByRole('radio', { name: 'Asked the supplier' })).not.toBeChecked();
  });

  it('[R21] Other needs a comment, and nothing is sent without one', async () => {
    const bodies = serve();
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Choose what you decided before you save.');
    await user.click(within(form).getByRole('radio', { name: 'Other' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Write a comment, because you chose Other.');
    expect(bodies).toEqual([]);
    await user.type(within(form).getByLabelText(/Comment/), 'Waiting for the supplier to call back');
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await screen.findByText(/Other: Waiting for the supplier to call back/)).toBeVisible();
    expect(bodies).toEqual([{ decision: 'OTHER', note: 'Waiting for the supplier to call back' }]);
  });

  it('[R21] a comment of only spaces counts as empty, so Other is not sent, and another decision is sent without it', async () => {
    const bodies = serve();
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'Other' }));
    await user.type(within(form).getByLabelText(/Comment/), '    ');
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Write a comment, because you chose Other.');
    expect(bodies).toEqual([]);
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await screen.findByRole('status')).toHaveTextContent('The note was saved.');
    expect(bodies).toEqual([{ decision: 'NO_ACTION' }]);
  });

  it('[R21] an approver does not get the form, but reads the notes', async () => {
    server.use(http.get('/api/me', () => HttpResponse.json(kamala)), http.get('/api/records/2', () => HttpResponse.json(detail([written]))), ...signedInHandlers());
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByText(/Fixing our books: Voucher will be corrected/)).toBeVisible();
    expect(screen.queryByRole('form', { name: 'Write a note' })).toBeNull();
    expect(screen.queryByRole('radio')).toBeNull();
  });

  it('[R21] a Matched record has nothing to decide, so there is no form', async () => {
    serve({ ...row, result: 'MATCHED', reason: 'SAME_NUMBER', difference: null, vatToClaim: '7200.00', message: 'Matched: same number' });
    renderApp('/months/2026-10/records/2');
    expect(await screen.findByRole('heading', { name: 'Notes' })).toBeVisible();
    expect(screen.queryByRole('form', { name: 'Write a note' })).toBeNull();
  });

  it('[R21] says why a note was refused and keeps what the preparer wrote', async () => {
    server.use(
      http.get('/api/records/2', () => HttpResponse.json(detail([]))),
      http.post('/api/records/2/notes', () => problemJson({ title: 'Nothing to decide', status: 409, code: 'NOT_A_MISMATCH' }, 409)),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('This record is Matched now, so there is nothing to decide.');
    expect(within(form).getByRole('radio', { name: 'No action' })).toBeChecked();
    await waitFor(() => expect(within(form).getByRole('button', { name: 'Save the note' })).toBeEnabled());
  });

  it('[R21] a 403 is worded by its code', async () => {
    let code = 'CSRF_TOKEN_MISSING';
    server.use(
      http.get('/api/records/2', () => HttpResponse.json(detail([]))),
      http.post('/api/records/2/notes', () => problemJson({ title: 'Refused', status: 403, code }, 403)),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Reload the page and try again.');
    expect(within(form).getByRole('alert')).not.toHaveTextContent(/Only a preparer/);
    code = 'WRONG_ROLE';
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    await waitFor(() => expect(within(form).getByRole('alert')).toHaveTextContent('Only a preparer can write notes, and your role is another.'));
    code = 'SOMETHING_ELSE';
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    await waitFor(() => expect(within(form).getByRole('alert')).toHaveTextContent('The note was not saved. The server refused it.'));
    expect(within(form).getByRole('alert')).not.toHaveTextContent(/role|preparer|token/);
  });

  it('[R18] a saved note marks the History list as old, so it shows the new event', async () => {
    serve();
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    queryClientOf().setQueryData(['history', 0, 25], { page: 0, size: 25, total: 0, items: [] });
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await screen.findByRole('status')).toHaveTextContent('The note was saved.');
    expect(queryClientOf().getQueryState(['history', 0, 25])?.isInvalidated).toBe(true);
  });

  it('[R21] a busy server says that another change is running, and the note can be saved again', async () => {
    let busy = true;
    server.use(
      http.get('/api/records/2', () => HttpResponse.json(detail([]))),
      http.post('/api/records/2/notes', () => busy
        ? problemJson({ title: 'Busy', status: 503, code: 'BUSY' }, 503, { 'Retry-After': '5' })
        : HttpResponse.json(written, { status: 201 })),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Another change is running. The note was not saved. Try again in 5 seconds.');
    expect(within(form).getByRole('radio', { name: 'No action' })).toBeChecked();
    busy = false;
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await screen.findByRole('status')).toHaveTextContent('The note was saved.');
  });

  it('[R21] a busy server without a waiting time says to try again in a moment', async () => {
    server.use(
      http.get('/api/records/2', () => HttpResponse.json(detail([]))),
      http.post('/api/records/2/notes', () => problemJson({ title: 'Busy', status: 503, code: 'BUSY' }, 503)),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect(await within(form).findByRole('alert')).toHaveTextContent('Another change is running. The note was not saved. Try again in a moment.');
  });

  it.each([
    ['[R19] a full history gives the advice to reset once', FULL_HISTORY, `The note was not saved. ${FULL_HISTORY}`],
    ['[R19] a record with the most notes gives the advice to reset once', FULL_NOTES, `The note was not saved. ${FULL_NOTES}`],
    ['[R19] a full demo without a message of the server still gives the advice to reset', undefined, 'The note was not saved. The demo is full. Reset the demo to go on.'],
  ])('%s', async (_name, detail_, words) => {
    server.use(
      http.get('/api/records/2', () => HttpResponse.json(detail([]))),
      http.post('/api/records/2/notes', () => problemJson({ title: 'The demo is full', status: 507, code: 'DEMO_FULL', detail: detail_ }, 507)),
      ...signedInHandlers(),
    );
    const user = userEvent.setup();
    renderApp('/months/2026-10/records/2');
    const form = await screen.findByRole('form', { name: 'Write a note' });
    await user.click(within(form).getByRole('radio', { name: 'No action' }));
    await user.click(within(form).getByRole('button', { name: 'Save the note' }));
    expect((await within(form).findByRole('alert')).textContent.trim()).toBe(words);
  });
});
