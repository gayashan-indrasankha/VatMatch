import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { HttpResponse, http } from 'msw';
import { describe, expect, it } from 'vitest';
import { differs, matched, recordPage, serveApprover } from '../../test/approving';
import { renderApp } from '../../test/render';
import { nimal, server } from '../../test/server';

const open = async () => {
  renderApp('/months/2026-10/records');
  await screen.findByRole('link', { name: 'PV-1001' });
};

describe('Selecting records', () => {
  it('[R13] shows the checkboxes to an approver and not to a preparer', async () => {
    serveApprover([matched(1)], {}, nimal);
    await open();
    expect(screen.queryByRole('checkbox')).toBeNull();
    expect(screen.queryByRole('button', { name: /Approve/ })).toBeNull();
  });

  it('[R11] says 1 record in the singular in the summary and the pager', async () => {
    serveApprover([matched(1)]);
    await open();
    expect(screen.getByText(/^1 record\. Your own VAT/)).toBeVisible();
    expect(screen.getByText('Page 1 of 1, 1 record')).toBeVisible();
  });

  it('[R13] adds the VAT to claim in whole cents, and not the VAT of the company', async () => {
    // 1000.10 + 2000.20 is 3000.3000000000004 in floating point, and the company's own VAT is 1,800.00 each.
    serveApprover([matched(1), matched(2, { vatToClaim: '2000.20' }), matched(3, { vatToClaim: '0.10' })]);
    const user = userEvent.setup();
    await open();
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Approve' })).toBeDisabled();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1001' }));
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1002' }));
    expect(screen.getByText('2 records selected. VAT to claim: Rs 3,000.30.')).toBeVisible();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1003' }));
    expect(screen.getByText('3 records selected. VAT to claim: Rs 3,000.40.')).toBeVisible();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1002' }));
    expect(screen.getByText('2 records selected. VAT to claim: Rs 1,000.20.')).toBeVisible();
    expect(screen.getByRole('button', { name: 'Approve 2 records' })).toBeEnabled();
  });

  it('[R13] the box in the header selects the matched records of the page and skips the others', async () => {
    serveApprover([matched(1), differs(2), matched(3, { approved: true })]);
    const user = userEvent.setup();
    await open();
    expect(screen.queryByRole('checkbox', { name: 'Select PV-1002' })).toBeNull();
    expect(screen.queryByRole('checkbox', { name: 'Select PV-1003' })).toBeNull();
    const header = screen.getByRole('checkbox', { name: 'Select the 1 matched record on this page' });
    await user.click(header);
    expect(screen.getByText('1 record selected. VAT to claim: Rs 1,000.10.')).toBeVisible();
    expect(header).toBeChecked();
    await user.click(header);
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
  });

  it('[R13] keeps the selection on the next page of the same run', async () => {
    serveApprover([]);
    server.use(http.get('/api/months/2026-10/records', ({ request }) => {
      const second = new URL(request.url).searchParams.get('page') === '1';
      return HttpResponse.json(recordPage([matched(second ? 51 : 1)], { page: second ? 1 : 0, total: 100 }));
    }));
    const user = userEvent.setup();
    await open();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1001' }));
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    await user.click(await screen.findByRole('checkbox', { name: 'Select PV-1051' }));
    expect(screen.getByText('2 records selected. VAT to claim: Rs 2,000.20.')).toBeVisible();
  });

  it('[R13] Select all takes the ids and the VAT to claim from the server, for the supplier and search shown', async () => {
    const asked: URL[] = [];
    serveApprover([matched(1), matched(2)], { total: 4412 });
    server.use(http.get('/api/months/2026-10/record-ids', ({ request }) => {
      asked.push(new URL(request.url));
      return HttpResponse.json({ run: 17, total: 4412, recordIds: [1, 2, 3, 4], vatToClaim: '31204118.20' });
    }));
    const user = userEvent.setup();
    renderApp('/months/2026-10/records?supplier=999100001&search=26OCT');
    await screen.findByRole('link', { name: 'PV-1001' });
    await user.click(screen.getByRole('button', { name: 'Select all matched records for this supplier and search' }));
    expect(await screen.findByText('4 records selected. VAT to claim: Rs 31,204,118.20.')).toBeVisible();
    expect(asked[0]?.searchParams.get('supplier')).toBe('999100001');
    expect(asked[0]?.searchParams.get('search')).toBe('26OCT');
    expect(screen.getByRole('checkbox', { name: 'Select PV-1001' })).toBeChecked();
  });

  it('[R13] says when Select all could take only the first 5,000', async () => {
    serveApprover([matched(1)]);
    server.use(http.get('/api/months/2026-10/record-ids', () => HttpResponse.json({ run: 17, total: 6200, recordIds: Array.from({ length: 5000 }, (_, i) => i + 1), vatToClaim: '9000.00' })));
    const user = userEvent.setup();
    await open();
    await user.click(screen.getByRole('button', { name: 'Select all matched records' }));
    expect(await screen.findByText(/5,000 of 6,200 matched records are selected/)).toBeVisible();
    expect(screen.getByText('5,000 records selected. VAT to claim: Rs 9,000.00.')).toBeVisible();
  });

  it('[R13] says so and selects nothing when Select all cannot load', async () => {
    serveApprover([matched(1)]);
    server.use(http.get('/api/months/2026-10/record-ids', () => new HttpResponse(null, { status: 500 })));
    const user = userEvent.setup();
    await open();
    await user.click(screen.getByRole('button', { name: 'Select all matched records' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Nothing was selected');
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
  });

  it('[R14] a list from another run clears the selection, says so, and goes back to the first page', async () => {
    let run = 17;
    serveApprover([]);
    server.use(http.get('/api/months/2026-10/records', ({ request }) => {
      const page = Number(new URL(request.url).searchParams.get('page') ?? '0');
      return HttpResponse.json(recordPage([matched(page === 0 ? 1 : 51)], { page, total: 100, run }));
    }));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records');
    await user.click(await screen.findByRole('checkbox', { name: 'Select PV-1001' }));
    run = 18; // A colleague imported a file, and the next page comes from run 18.
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    expect(await screen.findByText(/from run 17 to run 18, so your selection was cleared/)).toBeVisible();
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
    await waitFor(() => expect(router.state.location.search).not.toContain('page=1'));
    expect(await screen.findByText('List from run 18')).toBeVisible();
  });

  it('[R14] when Select all answers from another run, nothing is selected and the list loads again', async () => {
    serveApprover([matched(1)]);
    server.use(http.get('/api/months/2026-10/record-ids', () => HttpResponse.json({ run: 18, total: 1, recordIds: [1], vatToClaim: '1000.10' })));
    const user = userEvent.setup();
    await open();
    await user.click(screen.getByRole('button', { name: 'Select all matched records' }));
    expect(await screen.findByText(/from run 17 to run 18, so nothing was selected/)).toBeVisible();
    expect(screen.getByText('Nothing is selected.')).toBeVisible();
  });

  it('is operated with the keyboard alone', async () => {
    serveApprover([matched(1)]);
    const user = userEvent.setup();
    await open();
    const box = screen.getByRole('checkbox', { name: 'Select PV-1001' });
    box.focus();
    await user.keyboard(' ');
    expect(box).toBeChecked();
    expect(within(screen.getByRole('group', { name: 'Selection' })).getByRole('button', { name: 'Clear selection' })).toBeEnabled();
  });

  it('[R13] adds cents that floating point gets wrong', async () => {
    // 1.10 * 100 is 110.00000000000001 and 0.1 + 0.2 is 0.30000000000000004 in floating point.
    serveApprover([matched(1, { vatToClaim: '1.10' }), matched(2, { vatToClaim: '0.10' }), matched(3, { vatToClaim: '0.20' })]);
    const user = userEvent.setup();
    await open();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1001' }));
    expect(screen.getByText('1 record selected. VAT to claim: Rs 1.10.')).toBeVisible();
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1001' }));
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1002' }));
    await user.click(screen.getByRole('checkbox', { name: 'Select PV-1003' }));
    expect(screen.getByText('2 records selected. VAT to claim: Rs 0.30.')).toBeVisible();
  });

  it('[R14] after the run changed, paging works again and a bookmarked page is kept', async () => {
    let run = 17;
    serveApprover([]);
    server.use(http.get('/api/months/2026-10/records', ({ request }) => {
      const page = Number(new URL(request.url).searchParams.get('page') ?? '0');
      return HttpResponse.json(recordPage([matched(page * 50 + 1)], { page, total: 200, run }));
    }));
    const user = userEvent.setup();
    const router = renderApp('/months/2026-10/records?page=1');
    await user.click(await screen.findByRole('checkbox', { name: 'Select PV-1051' }));
    run = 18;
    await user.click(screen.getByRole('button', { name: 'Next page' }));
    await screen.findByText(/from run 17 to run 18/);
    await waitFor(() => expect(router.state.location.search).not.toContain('page='));
    await user.click(await screen.findByRole('button', { name: 'Next page' }));
    await screen.findByRole('link', { name: 'PV-1051' });
    expect(router.state.location.search).toContain('page=1');
    // A link with a page in it, opened after the notice, is not sent back to the first page.
    await act(() => router.navigate('/months/2026-10/records?page=3'));
    await screen.findByRole('link', { name: 'PV-1151' });
    expect(router.state.location.search).toContain('page=3');
  });

  it('[R13] has Approve for the approver and a Search button that is not the way to approve', async () => {
    serveApprover([matched(1)]);
    await open();
    expect(within(screen.getByRole('search')).getByRole('button', { name: 'Search' })).toBeVisible();
    expect(within(screen.getByRole('group', { name: 'Selection' })).getByRole('button', { name: 'Approve' })).toBeDisabled();
  });
});
