import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Outlet, useNavigate, useSearchParams } from 'react-router';
import { useMe } from '../../app/session';
import { Mark } from '../../ui/icons';
import { Strip } from '../../ui/Strip';
import { safeNext } from './safeNext';
import { forgetEarlierAnswers, type SignInSteps, type Waiting } from './steps';
import { TwoSides } from './TwoSides';

/** Leads a person who is signed in already to the application. It may be another person than the last one here. */
function SendOn({ to }: { to: string }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  useEffect(() => {
    forgetEarlierAnswers(client);
    void navigate(to, { replace: true });
  }, [client, navigate, to]);
  return null;
}

/**
 * The frame of the pages before a person is signed in. It stays while they move from step to step,
 * so it is where the sign-in that waits for its code is kept: in memory, and nowhere else.
 */
export function SignInFrame() {
  const [params] = useSearchParams();
  const me = useMe({ ask: true });
  const [pending, setPending] = useState<Waiting>();
  // Decided once, when the person arrives, and only with an answer that was asked for now. The page does not wait for
  // it, because almost everybody who opens it is signed out. Signing in on one of these pages leads on by itself.
  const [signedIn, setSignedIn] = useState<boolean>();
  if (signedIn === undefined && me.isFetchedAfterMount) setSignedIn(Boolean(me.data) && !me.isError);

  if (signedIn) return <SendOn to={safeNext(params.get('next'))} />;
  const steps: SignInSteps = { pending, setPending };
  return (
    <div className="flex min-h-dvh flex-col">
      <Strip />
      <div className="grid flex-1 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,1fr)]">
        <TwoSides />
        <main className="flex min-w-0 flex-col bg-white px-5 py-8 sm:px-10 lg:justify-center lg:py-12">
          <div className="mx-auto w-full max-w-sm">
            <p className="mb-8 flex items-center gap-2.5 font-display text-lg font-semibold tracking-[-0.01em]"><Mark />VatMatch</p>
            <Outlet context={steps} />
          </div>
        </main>
      </div>
    </div>
  );
}
