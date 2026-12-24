import { useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ApiError, login } from '../../api/client';
import type { DemoAccount, Role } from '../../api/types';
import { keys, useInfo } from '../../app/session';
import { HonestyLine } from '../../ui/HonestyLine';
import { Screen } from '../../ui/Screen';
import { ErrorWithRetry, Loading } from '../../ui/states';

const roleWord: Record<Role, string> = { PREPARER: 'Preparer', APPROVER: 'Approver' };

/** Only a path inside this application counts as a place to go back to. */
const safeNext = (next: string | null) => (next && next.startsWith('/') && !next.startsWith('//') ? next : '/');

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

  return (
    <main className="mx-auto max-w-md space-y-4 p-4">
      <p className="text-lg font-bold text-blue-900">VatMatch</p>
      <HonestyLine />
      <Screen title="Sign in">
        <form onSubmit={submit} className="space-y-3">
          <div className="flex flex-col gap-1">
            <label htmlFor="username" className="font-medium">Username</label>
            <input id="username" autoComplete="username" required maxLength={100} value={username} onChange={(e) => setUsername(e.target.value)} className="rounded border border-slate-500 px-2 py-1.5" />
          </div>
          <div className="flex flex-col gap-1">
            <label htmlFor="password" className="font-medium">Password</label>
            <input id="password" type="password" autoComplete="current-password" required maxLength={72} value={password} onChange={(e) => setPassword(e.target.value)} className="rounded border border-slate-500 px-2 py-1.5" />
          </div>
          {problem ? <p role="alert" className="text-red-800">{problem}</p> : null}
          <button type="submit" disabled={busy} className="rounded bg-blue-800 px-4 py-1.5 font-medium text-white hover:bg-blue-900 disabled:opacity-60">
            Sign in
          </button>
        </form>

        {info.isPending ? <Loading what="the demo accounts" /> : null}
        {info.isError ? <ErrorWithRetry what="The demo accounts" onRetry={() => void info.refetch()} /> : null}
        {info.data?.demo ? <DemoButtons accounts={info.data.demoAccounts} busy={busy} onPick={(a) => void signIn(a.username, a.password)} /> : null}
      </Screen>
    </main>
  );
}

function DemoButtons(props: { accounts: DemoAccount[]; busy: boolean; onPick: (account: DemoAccount) => void }) {
  return (
    <section aria-labelledby="demo-title" className="space-y-2 border-t border-slate-300 pt-3">
      <h2 id="demo-title" className="font-semibold">Try it without an account</h2>
      <p className="text-sm text-slate-700">This copy is a demo. Each button signs you in with one role.</p>
      <ul className="space-y-2">
        {props.accounts.map((account) => (
          <li key={account.username}>
            <button
              type="button"
              disabled={props.busy}
              onClick={() => props.onPick(account)}
              className="w-full rounded border border-blue-800 px-4 py-1.5 text-left text-blue-900 hover:bg-blue-50 disabled:opacity-60"
            >
              Sign in as {roleWord[account.role]} ({account.displayName})
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
