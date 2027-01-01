import { useRef, useState, useSyncExternalStore, type FormEvent } from 'react';
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router';
import { ApiError, resendCode, signInWithCode } from '../../api/client';
import { Screen } from '../../ui/Screen';
import { DemoEmail } from './DemoEmail';
import { codeRefusal, resendRefusal, startsOver, waitWords, type Why } from './sentences';
import { useEnter, useSignInSteps, waitingFor, withNext, type Waiting } from './steps';

/** The longest wait between two codes (api.yaml). A longer one means that this sign-in gets no new code at all. */
const LONGEST_WAIT = 30;

/** The second step of the sign-in: the code from the email (R23). */
export function CodeScreen() {
  const { pending } = useSignInSteps();
  const [params] = useSearchParams();
  // The page keeps the sign-in in memory only, so after a reload it cannot go on.
  if (!pending) return <Navigate to={withNext('/sign-in', params.get('next'))} replace state={{ why: 'reload' satisfies Why }} />;
  return <CodeStep waiting={pending} />;
}

const clock = (tick: () => void) => {
  const timer = setInterval(tick, 500);
  return () => clearInterval(timer);
};

/** The seconds until the moment, counted down on the page. */
const useSecondsUntil = (moment: number) => useSyncExternalStore(clock, () => Math.max(0, Math.ceil((moment - Date.now()) / 1000)));

/** A code can be copied with spaces or a dash in it, which the server does not take. */
const withoutSpacing = (typed: string) => typed.replace(/[\s\p{Dash}]/gu, '');

function CodeStep({ waiting: { sent, resendAt } }: { waiting: Waiting }) {
  const [params] = useSearchParams();
  const next = params.get('next');
  const navigate = useNavigate();
  const enter = useEnter();
  const { setPending } = useSignInSteps();
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState<'code' | 'resend'>();
  const [problem, setProblem] = useState<{ text: string; ofCode: boolean }>();
  const [done, setDone] = useState<string>();
  const [noMore, setNoMore] = useState(false);
  const field = useRef<HTMLInputElement>(null);
  const seconds = useSecondsUntil(resendAt);
  const demo = sent.demoCode !== null;

  const ready = () => {
    field.current?.focus();
    field.current?.select();
  };

  function refused(error: unknown, sentence: string, ofCode: boolean) {
    const why = startsOver(error);
    if (why) {
      void navigate(withNext('/sign-in', next), { replace: true, state: { why } });
      return;
    }
    setProblem({ text: sentence, ofCode });
    ready();
  }

  async function send(typed: string) {
    setDone(undefined);
    if (!/^[0-9]{6}$/.test(typed)) {
      setProblem({ text: 'Enter the six digits of the code.', ofCode: true });
      ready();
      return;
    }
    setProblem(undefined);
    setBusy('code');
    try {
      enter(await signInWithCode(typed));
      return;
    } catch (error) {
      refused(error, codeRefusal(error), true);
    }
    setBusy(undefined);
  }

  async function sendNew() {
    setProblem(undefined);
    setDone(undefined);
    setBusy('resend');
    try {
      const answer = await resendCode();
      setPending(waitingFor(answer));
      setCode('');
      setDone(
        answer.demoCode === null
          ? `A new code was sent to ${answer.sentTo}. The earlier one no longer works.`
          : 'The email below has a new code. The earlier one no longer works.',
      );
      ready();
    } catch (error) {
      const wait = error instanceof ApiError && error.status === 429 ? error.retryAfter : undefined;
      if (wait !== undefined && wait > LONGEST_WAIT) {
        setNoMore(true);
        ready();
      } else {
        if (wait !== undefined) setPending({ sent, resendAt: Date.now() + wait * 1000 });
        refused(error, resendRefusal(error), false);
      }
    }
    setBusy(undefined);
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void send(code);
  }

  return (
    <Screen title="Enter your code" back={{ to: withNext('/sign-in', next), words: 'Back to sign in' }}>
      {demo ? (
        <p className="text-ink-2">This is a demo account, so nothing is sent. The email below has the code.</p>
      ) : (
        <p className="text-ink-2">
          We sent a 6-digit code to <span className="font-semibold wrap-anywhere text-ink">{sent.sentTo}</span>. It works once, within 10 minutes.
        </p>
      )}

      <form noValidate onSubmit={submit} className="mt-5 space-y-4">
        <div className="space-y-1.5">
          <label htmlFor="code" className="label block">Code</label>
          <input
            ref={field}
            id="code"
            name="code"
            type="text"
            inputMode="numeric"
            autoComplete="one-time-code"
            autoFocus
            aria-invalid={problem?.ofCode || undefined}
            aria-describedby={problem ? 'code-problem' : undefined}
            value={code}
            onChange={(event) => setCode(withoutSpacing(event.target.value))}
            className="field h-11 w-full font-mono text-xl tracking-[0.3em]"
          />
        </div>
        {problem ? <p id="code-problem" role="alert" className="notice notice-bad">{problem.text}</p> : null}
        <button type="submit" disabled={busy !== undefined} className="btn btn-primary h-10 w-full">
          {busy === 'code' ? 'Signing in...' : 'Sign in'}
        </button>
      </form>

      {noMore ? (
        <p role="alert" className="notice notice-warn mt-6">
          No new code can be sent for this sign-in. The newest code may still work. Otherwise,{' '}
          <Link to={withNext('/sign-in', next)} className="link">sign in again from the start</Link>.
        </p>
      ) : (
        <div className="mt-6 flex flex-wrap items-center gap-x-3 gap-y-2 border-t border-line pt-4">
          <button type="button" onClick={() => void sendNew()} disabled={busy !== undefined || seconds > 0} aria-describedby="resend-wait" className="btn btn-secondary">
            Send a new code
          </button>
          <p id="resend-wait" className="text-xs text-ink-2 tabular-nums">
            {seconds > 0 ? `You can ask for a new code in ${waitWords(seconds)}.` : 'You can ask for a new code now.'}
          </p>
        </div>
      )}
      {done ? <p role="status" className="notice notice-good mt-3">{done}</p> : null}

      {sent.demoCode === null ? null : <DemoEmail to={sent.sentTo} code={sent.demoCode} primary={false} busy={busy !== undefined} onUse={() => void send(sent.demoCode ?? '')} />}
    </Screen>
  );
}
