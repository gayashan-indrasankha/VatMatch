import { useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, NavLink, Navigate, Outlet, useLocation, useMatch, useNavigate } from 'react-router';
import { ApiError, listMonths, logout, resetDemo } from '../api/client';
import { ConfirmDialog } from '../ui/ConfirmDialog';
import { HonestyLine } from '../ui/HonestyLine';
import { ErrorWithRetry, Loading } from '../ui/states';
import { formatMonth } from '../ui/money';
import { keys, useInfo, useMe, useMonths } from './session';

const roleWord = { PREPARER: 'Preparer', APPROVER: 'Approver' } as const;

/** The frame of every screen after signing in. Without a session it leads to the sign-in screen and back. */
export function AppFrame() {
  const me = useMe();
  const location = useLocation();

  if (me.isPending) return <Bare><Loading what="your session" /></Bare>;
  if (me.isError) return <Bare><ErrorWithRetry what="Your session" onRetry={() => void me.refetch()} /></Bare>;
  if (me.data === null) {
    const next = location.pathname + location.search;
    return <Navigate to={`/sign-in?next=${encodeURIComponent(next)}`} replace />;
  }
  return <Frame name={me.data.displayName} role={roleWord[me.data.role]} />;
}

function Bare({ children }: { children: React.ReactNode }) {
  return <main className="mx-auto max-w-3xl p-4">{children}</main>;
}

function Frame({ name, role }: { name: string; role: string }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const info = useInfo();
  const months = useMonths();
  const monthMatch = useMatch('/months/:month/*');
  const newest = months.data?.[0]?.month;
  const month = monthMatch?.params.month ?? newest;
  const [resetOpen, setResetOpen] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [resetError, setResetError] = useState<string>();

  async function signOut() {
    try {
      await logout();
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 401)) throw error;
    }
    client.clear();
    navigate('/sign-in', { replace: true });
  }

  async function reset() {
    setResetting(true);
    setResetError(undefined);
    try {
      await resetDemo();
      client.removeQueries({ predicate: (q) => q.queryKey[0] !== 'me' && q.queryKey[0] !== 'info' });
      const fresh = await client.fetchQuery({ queryKey: keys.months, queryFn: listMonths, staleTime: 0 });
      setResetOpen(false);
      navigate(fresh[0] ? `/months/${fresh[0].month}` : '/');
    } catch {
      setResetError('The demo was not reset. Nothing was changed. Try again in a moment.');
    } finally {
      setResetting(false);
    }
  }

  const link = ({ isActive }: { isActive: boolean }) =>
    `rounded px-2 py-1 ${isActive ? 'bg-blue-800 text-white' : 'text-blue-900 underline hover:bg-blue-50'}`;

  return (
    <div className="mx-auto max-w-6xl space-y-3 p-4">
      <header className="space-y-2 border-b border-slate-300 pb-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <Link to="/" className="text-lg font-bold text-blue-900">VatMatch</Link>
          <p className="text-sm">
            <span>{role}: {name}</span>
            {info.data?.demo ? <span> (demo)</span> : null}
          </p>
          <div className="flex gap-2">
            {info.data?.demo ? (
              <button type="button" onClick={() => setResetOpen(true)} className="rounded border border-slate-500 px-3 py-1 text-sm hover:bg-slate-100">
                Reset the demo
              </button>
            ) : null}
            <button type="button" onClick={() => void signOut()} className="rounded border border-slate-500 px-3 py-1 text-sm hover:bg-slate-100">
              Sign out
            </button>
          </div>
        </div>
        <HonestyLine />
        <p className="text-sm font-medium" aria-live="polite">
          {month ? <>Month: {formatMonth(month)}</> : months.isPending ? 'Month: loading' : 'Month: none yet'}
        </p>
        <nav aria-label="Screens">
          <ul className="flex flex-wrap gap-1 text-sm">
            {month ? (
              <>
                <li><NavLink to={`/months/${month}`} end className={link}>Month</NavLink></li>
                <li><NavLink to={`/months/${month}/records`} className={link}>Records</NavLink></li>
                <li><NavLink to={`/months/${month}/suppliers`} className={link}>Suppliers</NavLink></li>
              </>
            ) : null}
            <li><NavLink to="/unrecorded" className={link}>Not in your records</NavLink></li>
            <li><NavLink to="/imports" className={link}>Imports</NavLink></li>
            <li><NavLink to="/history" className={link}>History</NavLink></li>
          </ul>
        </nav>
      </header>
      <main>
        <Outlet />
      </main>
      <ConfirmDialog
        open={resetOpen}
        title="Reset the demo?"
        confirmLabel="Reset the demo"
        busy={resetting}
        error={resetError}
        onConfirm={() => void reset()}
        onCancel={() => setResetOpen(false)}
      >
        <p>Everybody's uploads go, and the sample data is loaded again. Then the Month screen of the newest month opens.</p>
      </ConfirmDialog>
    </div>
  );
}
