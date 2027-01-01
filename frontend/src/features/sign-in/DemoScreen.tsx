import { useEffect, useRef, useState } from 'react';
import { Navigate, useSearchParams } from 'react-router';
import { signIn, signInWithCode } from '../../api/client';
import type { DemoAccount, Role } from '../../api/types';
import { useInfo } from '../../app/session';
import { partHeading, Screen } from '../../ui/Screen';
import { ErrorWithRetry, Loading } from '../../ui/states';
import { DemoEmail } from './DemoEmail';
import { demoCodeRefusal, demoRefusal } from './sentences';
import { useArrived, useEnter, withNext } from './steps';

const ROLE: Record<Role, { word: string; does: string }> = {
  PREPARER: { word: 'Preparer', does: 'Uploads the files and works through the mismatches.' },
  APPROVER: { word: 'Approver', does: 'Checks the matched records and approves them.' },
  ADMIN: { word: 'Administrator', does: 'Reads every screen. Neither uploads nor approves.' },
};

/** The way in for a visitor (R19): choose a role, then use the code, by the same two steps as everybody. */
export function DemoScreen() {
  const info = useInfo();
  const [params] = useSearchParams();
  const next = params.get('next');
  const arrived = useArrived();
  const enter = useEnter();
  const [mail, setMail] = useState<{ role: Role; to: string; code: string }>();
  const [busy, setBusy] = useState<'code' | 'sign-in'>();
  const [problem, setProblem] = useState<string>();
  const alert = useRef<HTMLParagraphElement>(null);
  useEffect(() => {
    if (problem) alert.current?.focus();
  }, [problem]);

  if (info.data && !info.data.demo) return <Navigate to={withNext('/sign-in', next)} replace />;

  async function choose(account: DemoAccount) {
    setBusy('code');
    setProblem(undefined);
    setMail(undefined);
    try {
      const sent = await signIn(account.email, account.password);
      // The contract gives every demo account its code.
      if (sent.demoCode === null) throw new Error('No code for a demo account');
      setMail({ role: account.role, to: account.email, code: sent.demoCode });
    } catch (error) {
      setProblem(demoRefusal(error));
    }
    setBusy(undefined);
  }

  async function useCode(code: string) {
    setBusy('sign-in');
    setProblem(undefined);
    try {
      enter(await signInWithCode(code));
      return;
    } catch (error) {
      setMail(undefined);
      setProblem(demoCodeRefusal(error));
    }
    setBusy(undefined);
  }

  return (
    <Screen title="Explore the demo" back={{ to: withNext('/sign-in', next), words: 'Back to sign in' }} focusHeading={arrived}>
      <p className="text-ink-2">This copy is a demo with made-up records. Choose a role. It signs in with a code, which you see on this page in place of an email.</p>
      {problem ? <p ref={alert} role="alert" tabIndex={-1} className="notice notice-bad mt-4">{problem}</p> : null}
      {info.isPending && info.errorUpdateCount === 0 ? <Loading what="the demo" /> : null}
      {info.isError ? <div className="mt-4"><ErrorWithRetry what="The demo" onRetry={() => void info.refetch()} /></div> : null}
      <ul className="mt-5 divide-y divide-line border-y border-line empty:hidden">
        {info.data?.demoAccounts.map((account) => (
          <li key={account.username} className="py-4">
            <h2 className={partHeading}>{ROLE[account.role].word}</h2>
            <p id={`role-${account.username}`} className="text-ink-2">{ROLE[account.role].does}</p>
            <button type="button" disabled={busy !== undefined} onClick={() => void choose(account)} aria-describedby={`role-${account.username}`} className="btn btn-secondary mt-2.5 h-10 w-full">
              Continue as {ROLE[account.role].word}
            </button>
          </li>
        ))}
      </ul>
      {busy === 'code' ? <div className="mt-4"><Loading what="the code" /></div> : null}
      {mail ? (
        <DemoEmail
          to={mail.to}
          code={mail.code}
          explanation={`Signs you in as the ${ROLE[mail.role].word}.`}
          primary
          takeFocus
          busy={busy !== undefined}
          onUse={() => void useCode(mail.code)}
        />
      ) : null}
    </Screen>
  );
}
