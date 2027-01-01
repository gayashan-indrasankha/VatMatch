import { useRef, useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router';
import { login, signIn } from '../../api/client';
import { useInfo } from '../../app/session';
import { Screen } from '../../ui/Screen';
import { ErrorWithRetry, Loading } from '../../ui/states';
import { passwordRefusal, WHY, type Why } from './sentences';
import { useArrived, useEnter, useSignInSteps, waitingFor, withNext } from './steps';

const isWhy = (value: unknown): value is Why => typeof value === 'string' && value in WHY;

/** The reason that another page gave for showing the first step again. */
function whyFrom(state: unknown): Why | undefined {
  const why = typeof state === 'object' && state !== null && 'why' in state ? state.why : undefined;
  return isWhy(why) ? why : undefined;
}

/** The first step of the sign-in: who, and the password (R23). */
export function SignInScreen() {
  const info = useInfo();
  const [params] = useSearchParams();
  const why = whyFrom(useLocation().state);
  const arrived = useArrived();
  const { pending } = useSignInSteps();
  // The back button leads from the code to the page as it was opened, where no field asks for the focus.
  const cameBack = !arrived && pending !== undefined;
  const demo = info.data?.demo === true;
  return (
    <Screen title="Sign in" focusHeading={cameBack}>
      {info.isError ? <div className="mb-4"><ErrorWithRetry what="Parts of this page" onRetry={() => void info.refetch()} /></div> : null}
      {/* The label of the first field depends on the copy, so the form waits for the first answer about it. */}
      {info.isPending && info.errorUpdateCount === 0 ? <Loading what="the sign-in form" /> : <PasswordForm demo={demo} why={why} />}
      {demo ? (
        <p className="mt-6 text-center">
          <Link to={withNext('/demo', params.get('next'))} className="link">Explore the demo</Link>
        </p>
      ) : null}
    </Screen>
  );
}

function PasswordForm({ demo, why }: { demo: boolean; why: Why | undefined }) {
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const arrived = useArrived();
  const enter = useEnter();
  const { setPending } = useSignInSteps();
  const [who, setWho] = useState('');
  const [password, setPassword] = useState('');
  const [shown, setShown] = useState(false);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string>();
  const passwordField = useRef<HTMLInputElement>(null);
  const note = problem ?? (why ? WHY[why] : undefined);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const name = who.trim();
    // The two accounts of the settings have a username and no address (until VM-83).
    const byUsername = !name.includes('@');
    setBusy(true);
    setProblem(undefined);
    setShown(false);
    try {
      if (byUsername) {
        enter(await login(name, password));
      } else {
        setPending(waitingFor(await signIn(name, password)));
        // The password is not kept past this step.
        setPassword('');
        await navigate(withNext('/sign-in/code', params.get('next')));
      }
      return;
    } catch (error) {
      setProblem(passwordRefusal(error, byUsername));
      passwordField.current?.focus();
    }
    setBusy(false);
  }

  return (
    <form onSubmit={(event) => void submit(event)} className="space-y-4">
      {note ? <p id="sign-in-note" role="alert" className={`notice ${problem ? 'notice-bad' : 'notice-warn'}`}>{note}</p> : null}
      <div className="space-y-1.5">
        <label htmlFor="who" className="label block">{demo ? 'Email address' : 'Email address or username'}</label>
        <input
          id="who"
          name="username"
          type={demo ? 'email' : 'text'}
          autoComplete="username"
          autoCapitalize="none"
          spellCheck={false}
          required
          maxLength={254}
          autoFocus={arrived}
          aria-describedby={note && !problem ? 'sign-in-note' : undefined}
          value={who}
          onChange={(event) => setWho(event.target.value)}
          className="field h-10 w-full"
        />
      </div>
      <div className="space-y-1.5">
        <label htmlFor="password" className="label block">Password</label>
        <input
          ref={passwordField}
          id="password"
          name="password"
          type={shown ? 'text' : 'password'}
          autoComplete="current-password"
          autoCapitalize="none"
          spellCheck={false}
          required
          maxLength={72}
          aria-describedby={problem ? 'sign-in-note' : undefined}
          value={password}
          onChange={(event) => setPassword(event.target.value)}
          className="field h-10 w-full"
        />
        <label className="flex w-fit cursor-pointer items-center gap-2 py-1 text-xs text-ink-2">
          <input type="checkbox" checked={shown} onChange={(event) => setShown(event.target.checked)} />
          Show password
        </label>
      </div>
      <button type="submit" disabled={busy} className="btn btn-primary h-10 w-full">
        {busy ? 'Signing in...' : 'Sign in'}
      </button>
    </form>
  );
}
