import { useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ApiError, login } from '../../api/client';
import type { DemoAccount, Role } from '../../api/types';
import { keys, useInfo } from '../../app/session';
import { safeNext } from './safeNext';
import { Mark, Sign, type Comparison } from '../../ui/icons';
import { Screen, partHeading } from '../../ui/Screen';
import { Strip } from '../../ui/Strip';
import { ErrorWithRetry, Loading } from '../../ui/states';

const roleWord: Record<Role, string> = { PREPARER: 'Preparer', APPROVER: 'Approver', ADMIN: 'Administrator' };

export function SignInScreen() {
  const client = useQueryClient();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const info = useInfo();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string>();

  async function signIn(name: string, secret: string) {
    setBusy(true);
    setProblem(undefined);
    try {
      const user = await login(name, secret);
      client.setQueryData(keys.me, user);
      navigate(safeNext(params.get('next')), { replace: true });
    } catch (error) {
      setProblem(
        error instanceof ApiError && error.status === 401
          ? 'The username or the password is wrong.'
          : 'You could not be signed in. Nothing was changed. Try again in a moment.',
      );
    } finally {
      setBusy(false);
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void signIn(username, password);
  }

  const demo = info.data?.demo === true;
  return (
    <div className="flex min-h-dvh flex-col">
      <Strip />
      <div className="grid flex-1 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,1fr)]">
        <TwoSides />
        <main className="flex flex-col bg-white px-5 py-8 sm:px-10 lg:justify-center lg:py-12">
          <div className="mx-auto w-full max-w-sm">
            <p className="mb-8 flex items-center gap-2.5 font-display text-lg font-semibold tracking-[-0.01em]"><Mark />VatMatch</p>
            <Screen title="Sign in">
              {info.isPending ? <Loading what="the demo accounts" /> : null}
              {info.isError ? <ErrorWithRetry what="The demo accounts" onRetry={() => void info.refetch()} /> : null}
              {info.data?.demo ? <DemoButtons accounts={info.data.demoAccounts} busy={busy} onPick={(a) => void signIn(a.username, a.password)} /> : null}

              <form onSubmit={submit} aria-labelledby={demo ? 'account-title' : undefined} className="space-y-4">
                {demo ? <h2 id="account-title" className={partHeading}>Or use an account</h2> : null}
                <div className="space-y-1.5">
                  <label htmlFor="username" className="label block">Username</label>
                  <input id="username" autoComplete="username" required maxLength={100} value={username} onChange={(e) => setUsername(e.target.value)} className="field w-full" />
                </div>
                <div className="space-y-1.5">
                  <label htmlFor="password" className="label block">Password</label>
                  <input id="password" type="password" autoComplete="current-password" required maxLength={72} value={password} onChange={(e) => setPassword(e.target.value)} className="field w-full" />
                </div>
                {problem ? <p role="alert" className="notice notice-bad">{problem}</p> : null}
                <button type="submit" disabled={busy} className={`btn w-full ${demo ? 'btn-secondary' : 'btn-primary'}`}>
                  Sign in
                </button>
              </form>
            </Screen>
          </div>
        </main>
      </div>
    </div>
  );
}

const WHAT_A_ROLE_DOES: Record<Role, string> = {
  PREPARER: 'Uploads the files and works through the mismatches.',
  APPROVER: 'Checks the matched records and approves them.',
  ADMIN: 'Reads every screen. Neither uploads nor approves.',
};

function DemoButtons(props: { accounts: DemoAccount[]; busy: boolean; onPick: (account: DemoAccount) => void }) {
  return (
    <section aria-labelledby="demo-title" className="mb-8 border-b border-line pb-8">
      <h2 id="demo-title" className={partHeading}>Try it without an account</h2>
      <p className="mt-1 text-ink-2">This copy is a demo. Each button signs you in with one role.</p>
      <ul className="mt-4 space-y-4">
        {props.accounts.map((account) => (
          <li key={account.username}>
            <button
              type="button"
              disabled={props.busy}
              onClick={() => props.onPick(account)}
              aria-describedby={`role-${account.username}`}
              className="btn btn-primary h-10 w-full"
            >
              Sign in as {roleWord[account.role]} ({account.displayName.replace(/ \(demo\)$/, '')})
            </button>
            <p id={`role-${account.username}`} className="mt-1.5 text-xs text-ink-2">{WHAT_A_ROLE_DOES[account.role]}</p>
          </li>
        ))}
      </ul>
    </section>
  );
}

/** Records of the sample files (docs/design.md, worked examples): what the books say, how it compares, and what the supplier reported. */
const PAIRS: [string, string, Comparison, string, string][] = [
  ['26OCT_COL_00125', '1,800.00', 'same', '1,800.00', '26OCT_COL_00125'],
  ['126', '1,440.00', 'accepted', '1,440.00', '26OCT_KAN_00126'],
  ['26OCT_COL_00113', '10,800.00', 'accepted', '10,800.00', '26OCT_COL_00131'],
  ['26OCT_COL_00150', '2,970.00', 'different', '2,700.00', '26OCT_COL_00150'],
  ['26OCT_COL_00200', '2,250.00', 'nothing', '', ''],
];

/** The picture next to the form: the work of VatMatch in five lines. It repeats what the screens say, so a screen reader skips it. */
function TwoSides() {
  return (
    <div aria-hidden="true" className="hidden flex-col justify-center px-12 py-12 on-navy lg:flex xl:px-20">
      <div className="mx-auto w-full max-w-2xl">
        <p className="max-w-xl font-display text-white text-[2rem] leading-10 font-semibold tracking-[-0.015em] text-balance">Check your purchase records against the VAT invoices your suppliers reported.</p>
        <div className="mt-12 grid grid-cols-[minmax(0,1fr)_2.75rem_minmax(0,1fr)] text-sm tabular-nums">
          <p className="border-b border-navy-control pb-2 font-semibold text-white">Your books</p>
          <p className="border-b border-navy-control" />
          <p className="border-b border-navy-control pb-2 text-right font-semibold text-white">Suppliers</p>
          {PAIRS.map(([number, vat, sign, theirVat, theirNumber]) => {
            const off = sign === 'different';
            const line = `flex h-11 items-center justify-between gap-3 border-b border-navy-line ${off ? 'bg-red-soft text-ink' : 'text-white'}`;
            return (
              <div key={number} className="contents">
                <p className={`${line} ${off ? 'rounded-l pl-3 -ml-3' : ''}`}><span className="font-mono text-[0.8125rem]">{number}</span><span>{vat}</span></p>
                <p className={`flex h-11 items-center justify-center border-b border-navy-line ${off ? 'bg-red-soft text-red' : sign === 'nothing' ? 'text-navy-ink' : 'text-teal'}`}><Sign of={sign} className="size-5" /></p>
                <p className={`${line} ${off ? 'rounded-r pr-3 -mr-3' : ''}`}><span>{theirVat}</span><span className="font-mono text-[0.8125rem]">{theirNumber}</span>{sign === 'nothing' ? <span className="text-navy-ink">Not reported</span> : null}</p>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
