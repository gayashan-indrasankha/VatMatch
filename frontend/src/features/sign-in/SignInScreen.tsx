import { useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ApiError, login } from '../../api/client';
import type { DemoAccount, Role } from '../../api/types';
import { keys, useInfo } from '../../app/session';
import { safeNext } from './safeNext';
import { Screen, partHeading } from '../../ui/Screen';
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

