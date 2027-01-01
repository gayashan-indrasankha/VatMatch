import { useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { Link, NavLink, Navigate, Outlet, useLocation, useMatch, useNavigate } from 'react-router';
import { ApiError, logout } from '../api/client';
import { DemoReset } from '../features/demo/DemoReset';
import { HonestyLine } from '../ui/HonestyLine';
import { Screen } from '../ui/Screen';
import { ErrorWithRetry, Loading } from '../ui/states';
import { formatMonth } from '../ui/money';
import { MonthChoiceProvider, useMonthChoice } from './monthChoice';
import { useInfo, useMe, useMonths } from './session';

const roleWord = { PREPARER: 'Preparer', APPROVER: 'Approver' } as const;

/** The frame of every screen after signing in. Without a session it leads to the sign-in screen and back. */
export function AppFrame() {
  const me = useMe();
  const location = useLocation();

  if (me.isPending) return <Bare title="Checking your session"><Loading what="your session" /></Bare>;
  if (me.isError) return <Bare title="Your session"><ErrorWithRetry what="Your session" onRetry={() => void me.refetch()} /></Bare>;
  if (me.data === null) {
    const next = location.pathname + location.search;
    return <Navigate to={`/sign-in?next=${encodeURIComponent(next)}`} replace />;
  }
  return <MonthChoiceProvider><Frame name={me.data.displayName} role={roleWord[me.data.role]} /></MonthChoiceProvider>;
}

/** The frame before the session is known: a title, the one h1 and the honesty line, and no links. */
function Bare({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="mx-auto max-w-3xl space-y-3 p-4">
      <HonestyLine />
      <Screen title={title}>{children}</Screen>
    </main>
  );
}

function Frame({ name, role }: { name: string; role: string }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const info = useInfo();
  const months = useMonths();
  const { month, choose } = useMonthChoice();
  const onMonthScreen = useMatch('/months/:month') !== null;
  const list = months.data ?? [];
  const options = month && !list.some((item) => item.month === month) ? [...list, { month, records: 0 }].sort((a, b) => b.month.localeCompare(a.month)) : list;

  const [signOutFailed, setSignOutFailed] = useState(false);

  async function signOut() {
    setSignOutFailed(false);
    try {
      await logout();
    } catch (error) {
      // A 401 means the session is gone already, which is what the person wanted. Any other answer leaves them signed in.
      if (!(error instanceof ApiError && error.status === 401)) {
        setSignOutFailed(true);
        return;
      }
    }
    client.clear();
    navigate('/sign-in', { replace: true });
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
            {info.data?.demo && !name.endsWith('(demo)') ? <span> (demo)</span> : null}
          </p>
          <div className="flex gap-2">
            {info.data?.demo ? <DemoReset /> : null}
            <button type="button" onClick={() => void signOut()} className="rounded border border-slate-500 px-3 py-1 text-sm hover:bg-slate-100">
              Sign out
            </button>
          </div>
        </div>
        {signOutFailed ? <p role="alert" className="rounded border border-red-300 bg-red-50 p-2 text-sm text-red-900">Sign out did not work. You are still signed in. Reload the page and try again.</p> : null}
        <HonestyLine />
        {month && options.length > 0 ? (
          <p className="flex items-center gap-2 text-sm font-medium">
            <label htmlFor="month-list">Month</label>
            <select
              id="month-list"
              value={month}
              onChange={(event) => {
                choose(event.target.value);
                // Arrow keys on the closed list can fire a change for every month they pass. On a Month screen the next month replaces
                // the entry, so Back is one step. From any other screen the first month is a new entry, so Back returns to that screen.
                void navigate(`/months/${event.target.value}`, { replace: onMonthScreen });
              }}
              className="rounded border border-slate-500 bg-white px-2 py-1"
            >
              {options.map((item) => <option key={item.month} value={item.month}>{formatMonth(item.month)}</option>)}
            </select>
          </p>
        ) : (
          <p className="text-sm font-medium" aria-live="polite">
            {months.isPending ? 'Month: loading' : months.isError ? 'Month: the months could not be loaded' : 'Month: none yet'}
          </p>
        )}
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
    </div>
  );
}
