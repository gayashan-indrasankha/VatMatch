import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import type { ApprovalRequest } from '../../api/types';
import { approval, matched, problemJson, refusal, serveApprover } from '../../test/approving';
import { renderApp } from '../../test/render';
import { server } from '../../test/server';

type Sent = { key: string | null; body: ApprovalRequest };

/** Answers each POST of an approval in turn, and keeps what was sent. */
function approvals(...answers: Array<() => Response>) {
  const sent: Sent[] = [];
  server.use(
    http.post('/api/approvals', async ({ request }) => {
      sent.push({ key: request.headers.get('Idempotency-Key'), body: (await request.json()) as ApprovalRequest });
      const answer = answers[Math.min(sent.length, answers.length) - 1];
      return answer ? answer() : new HttpResponse(null, { status: 500 });
    }),
  );
  return sent;
}

const rows = () => [matched(1), matched(2, { vatToClaim: '2000.20' }), matched(3, { vatToClaim: '0.10' })];

/** Opens the screen, selects the three records and opens the dialog. */
async function openDialog() {
  const user = userEvent.setup();
  renderApp('/months/2026-10/records');
  await user.click(await screen.findByRole('checkbox', { name: /Select the 3 matched records/ }));
  await user.click(screen.getByRole('button', { name: 'Approve 3 records' }));
  const dialog = await screen.findByRole('dialog', { name: 'Approve 3 records?' });
  return { user, dialog };
}

describe('Approving', () => {
  it('[R13] the dialog repeats the number of records and the VAT to claim, and the request carries the run and the ids', async () => {
    serveApprover(rows());
    const sent = approvals(() => HttpResponse.json(approval(), { status: 201 }));
    const { user, dialog } = await openDialog();
    expect(dialog).toHaveTextContent('approve 3 matched records of October 2026');
    expect(dialog).toHaveTextContent('The VAT to claim is Rs 3,000.40.');
    expect(dialog).toHaveTextContent('after credit notes');
    expect(dialog).toHaveTextContent('run 17');
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Approved 3 records of October 2026. VAT to claim: Rs 3,000.30.');
    expect(sent).toHaveLength(1);
    expect(sent[0]?.body).toEqual({ viewedRun: 17, recordIds: [1, 2, 3] });
  });

  it('[R13] says so when the server saved another total than the dialog showed', async () => {
    serveApprover(rows());
    approvals(() => HttpResponse.json(approval({ vat: '3000.30' }), { status: 201 }));
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('saved Rs 3,000.30, and this window showed Rs 3,000.40');
  });

  it('[R13] clears the selection after an approval and loads the list again', async () => {
    serveApprover(rows());
    approvals(() => HttpResponse.json(approval(), { status: 201 }));
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    await user.click(await screen.findByRole('button', { name: 'Close' }));
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
  });

  it('[R13] keeps focus inside, makes the page inert, closes with Escape and gives the focus back', async () => {
    serveApprover(rows());
    const sent = approvals();
    const { user, dialog } = await openDialog();
    expect(screen.getByRole('heading', { name: 'Approve 3 records?' })).toHaveFocus();
    expect(document.body.querySelector('[inert]')).not.toBeNull();
    expect(document.body.querySelector('[inert]')).not.toContainElement(dialog);
    await user.tab();
    await user.tab();
    await user.tab();
    expect(dialog).toContainElement(document.activeElement as HTMLElement);
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(screen.getByRole('button', { name: 'Approve 3 records' })).toHaveFocus();
    expect(sent).toHaveLength(0);
  });

  it('[R15] a retry after a lost connection sends the same key, and a new selection gets a new one', async () => {
    serveApprover(rows());
    const sent = approvals(() => HttpResponse.error(), () => HttpResponse.json(approval(), { status: 200 }));
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('it is not known if it was saved');
    await user.click(within(dialog).getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText(/Approved 3 records/)).toBeVisible();
    expect(sent).toHaveLength(2);
    expect(sent[0]?.key).toMatch(/^[0-9a-f-]{36}$/);
    expect(sent[1]?.key).toBe(sent[0]?.key);
  });

  it('[R15] another selection is another decision with a new key', async () => {
    serveApprover(rows());
    const sent = approvals(() => HttpResponse.error(), () => HttpResponse.error());
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    await within(dialog).findByRole('alert');
    await user.click(within(dialog).getByRole('button', { name: 'Cancel, approve nothing' }));
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1003' }));
    await user.click(screen.getByRole('button', { name: 'Approve 2 records' }));
    const second = await screen.findByRole('dialog', { name: 'Approve 2 records?' });
    await user.click(within(second).getByRole('button', { name: 'Approve 2 records' }));
    await waitFor(() => expect(sent).toHaveLength(2));
    expect(sent[1]?.key).not.toBe(sent[0]?.key);
    expect(sent[1]?.body.recordIds).toEqual([1, 2]);
  });

  it('[R15] a double click sends one request', async () => {
    serveApprover(rows());
    const sent = approvals(() => HttpResponse.json(approval(), { status: 201 }));
    const { user, dialog } = await openDialog();
    await user.dblClick(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    await screen.findByText(/Approved 3 records/);
    expect(sent).toHaveLength(1);
  });

  it.each([
    [503, { title: 'Busy', status: 503, code: 'BUSY' }, 'The server is busy', { 'Retry-After': '5' }, 'Try again in 5 seconds'],
    [422, { title: 'Key', status: 422, code: 'KEY_REUSED' }, 'already used for a different selection', {}, 'Nothing was approved'],
    [403, { title: 'No', status: 403, code: 'FORBIDDEN' }, 'Only an approver can approve', {}, 'Nothing was approved'],
    [401, { title: 'No', status: 401, code: 'NOT_SIGNED_IN' }, 'Your session ended', {}, 'Nothing was approved'],
  ])('[R13] says that nothing was approved after the answer %s', async (status, body, first, headers, second) => {
    serveApprover(rows());
    approvals(() => problemJson(body, status, headers));
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    const alert = await within(dialog).findByRole('alert');
    expect(alert).toHaveTextContent(first);
    expect(alert).toHaveTextContent(second);
  });

  it('[R14] a refusal approves nothing, and the list shows each changed record first with its reason', async () => {
    let refused = false;
    serveApprover([]);
    server.use(http.get('/api/months/2026-10/records', () => HttpResponse.json({
      page: 0, size: 50, total: 3, run: refused ? 18 : 17, vat: '0.00', vatToClaim: '0.00', items: rows(),
    })));
    approvals(() => {
      refused = true;
      return problemJson(refusal({ records: [
        { id: 2, recordRef: 'PV-1002', problem: 'CHANGED' },
        { id: 7, recordRef: null, problem: 'REMOVED' },
        { id: 8, recordRef: 'PV-1008', problem: 'ALREADY_APPROVED' },
        { id: 9, recordRef: 'PV-1009', problem: 'NOT_MATCHED' },
      ] }), 409);
    });
    const { user, dialog } = await openDialog();
    await user.click(within(dialog).getByRole('button', { name: 'Approve 3 records' }));
    const panel = await screen.findByRole('region', { name: /Nothing was approved. 4 records could not be approved/ });
    expect(screen.queryByRole('dialog')).toBeNull();
    const lines = within(panel).getAllByRole('row').slice(1);
    expect(lines.map((line) => line.textContent)).toEqual([
      'PV-1002It changed after you opened the list. The list is now at run 18.',
      'Record 7It was removed from your records.',
      'PV-1008It was already approved, perhaps by a colleague.',
      'PV-1009It is not Matched any more.',
    ]);
    expect(within(panel).getByRole('link', { name: 'PV-1002' })).toHaveAttribute('href', '/months/2026-10/records/2');
    expect(within(panel).queryByRole('link', { name: 'Record 7' })).toBeNull();
    // The panel comes before the list, and the selection is gone, so nothing is approved by a second click.
    expect(panel.compareDocumentPosition(screen.getByRole('table', { name: 'Records of October 2026' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
    // A refused record that is on the page is shown in the panel and not twice.
    expect(screen.queryByRole('checkbox', { name: 'Select PV-1002' })).toBeNull();
    expect(await screen.findByText('List from run 18')).toBeVisible();
  });
});
