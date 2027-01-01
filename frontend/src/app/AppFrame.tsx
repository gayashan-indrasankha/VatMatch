import { useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { Link, NavLink, Navigate, Outlet, useLocation, useMatch, useNavigate } from 'react-router';
import { ApiError, logout } from '../api/client';
import { DemoReset } from '../features/demo/DemoReset';
import { Icon, Mark, type IconName } from '../ui/icons';
import { Screen } from '../ui/Screen';
import { Strip } from '../ui/Strip';
import { ErrorWithRetry, Loading } from '../ui/states';
import { formatMonth } from '../ui/money';
import { MonthChoiceProvider, useMonthChoice } from './monthChoice';
import { SESSION_ENDED, useInfo, useMe, useMonths } from './session';

const roleWord = { PREPARER: 'Preparer', APPROVER: 'Approver', ADMIN: 'Administrator' } as const;

/** The frame of every screen after signing in. Without a session it leads to the sign-in screen and back. */
export function AppFrame() {
  const me = useMe();
  const location = useLocation();
  // Without this, a session that ended looks like one that never was.
  const [wasSignedIn, setWasSignedIn] = useState(false);
  if (me.data && !wasSignedIn) setWasSignedIn(true);

  if (me.isPending) return <Bare title="Checking your session"><Loading what="your session" /></Bare>;
  if (me.isError) return <Bare title="Your session"><ErrorWithRetry what="Your session" onRetry={() => void me.refetch()} /></Bare>;
  if (me.data === null) {
    const next = location.pathname + location.search;
    return <Navigate to={`/sign-in?next=${encodeURIComponent(next)}`} replace state={wasSignedIn ? SESSION_ENDED : null} />;
  }
  return <MonthChoiceProvider><Frame name={me.data.displayName} role={roleWord[me.data.role]} /></MonthChoiceProvider>;
}

/** The frame before the session is known: a title, the one h1 and the honesty line, and no links. */
function Bare({ title, children }: { title: string; children: ReactNode }) {
  return (
    <>
      <Strip />
      <main className="mx-auto max-w-3xl px-5 py-10">
        <p className="mb-8 flex items-center gap-2.5 font-display text-lg font-semibold"><Mark />VatMatch</p>
        <Screen title={title}>{children}</Screen>
      </main>
    </>
  );
}

/** One link of the menu. On a phone the menu is a row, so the icons stay away. */
function MenuLink({ to, icon, end = false, children }: { to: string; icon: IconName; end?: boolean; children: string }) {
  return (
    <li>
      <NavLink
        to={to}
        end={end}
        className={({ isActive }) =>
          `flex h-8.5 items-center gap-2.5 rounded-md px-2.5 whitespace-nowrap ${isActive ? 'bg-navy-2 font-semibold text-white [&>svg]:text-teal' : 'font-medium hover:bg-navy-2/60 hover:text-white'}`}
      >
        <Icon name={icon} className="size-4 max-lg:hidden" />{children}
      </NavLink>
    </li>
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

  return (
    <>
      <Strip>{info.data?.demo ? <DemoReset /> : null}</Strip>
      <div className="lg:grid lg:grid-cols-[14rem_minmax(0,1fr)]">
        <header className="on-navy grid grid-cols-[auto_minmax(0,1fr)] items-center gap-x-3 gap-y-3 px-5 pt-4 lg:sticky lg:top-9 lg:flex lg:h-[calc(100dvh-2.25rem)] lg:flex-col lg:items-stretch lg:gap-0 lg:overflow-y-auto lg:px-3 lg:pb-3">
          <Link to="/" className="flex items-center gap-2.5 justify-self-start rounded-md font-display text-lg font-semibold tracking-[-0.01em] text-white lg:mb-5 lg:px-2"><Mark />VatMatch</Link>

          {month && options.length > 0 ? (
            <p className="max-lg:flex max-lg:items-center max-lg:justify-self-end max-lg:gap-2 lg:mb-2 lg:space-y-1 lg:px-2">
              <label htmlFor="month-list" className="label">Month</label>
              <select
                id="month-list"
                value={month}
                onChange={(event) => {
                  choose(event.target.value);
                  // Arrow keys on the closed list can fire a change for every month they pass. On a Month screen the next month replaces
                  // the entry, so Back is one step. From any other screen the first month is a new entry, so Back returns to that screen.
                  void navigate(`/months/${event.target.value}`, { replace: onMonthScreen });
                }}
                className="field w-full font-semibold"
              >
                {options.map((item) => <option key={item.month} value={item.month}>{formatMonth(item.month)}</option>)}
              </select>
            </p>
          ) : (
            <p className="text-xs max-lg:text-right lg:mb-3 lg:px-2" aria-live="polite">
              {months.isPending ? 'Month: loading' : months.isError ? 'Month: the months could not be loaded' : 'Month: none yet'}
            </p>
          )}

          {/* The first list is about the chosen month, the second one about all months. The menu says so, because the month list changes only the first. */}
          <nav aria-label="Screens" className="text-sm max-lg:col-span-2 max-lg:-mx-2.5 max-lg:flex max-lg:flex-wrap max-lg:gap-1">
            {month ? (
              <ul className="flex gap-1 lg:flex-col lg:gap-0.5">
                <MenuLink to={`/months/${month}`} end icon="month">Month</MenuLink>
                <MenuLink to={`/months/${month}/records`} icon="records">Records</MenuLink>
                <MenuLink to={`/months/${month}/suppliers`} icon="suppliers">Suppliers</MenuLink>
              </ul>
            ) : null}
            <p id="menu-all-months" className="label mt-5 mb-1 px-2 max-lg:sr-only">All months</p>
            <ul aria-labelledby="menu-all-months" className="flex gap-1 lg:flex-col lg:gap-0.5">
              <MenuLink to="/unrecorded" icon="unrecorded">Not in your records</MenuLink>
              <MenuLink to="/imports" icon="imports">Imports</MenuLink>
              <MenuLink to="/history" icon="history">History</MenuLink>
            </ul>
          </nav>

          <div className="max-lg:col-span-2 max-lg:flex max-lg:flex-wrap max-lg:items-center max-lg:justify-between max-lg:gap-x-3 max-lg:gap-y-2 max-lg:border-t max-lg:border-navy-line max-lg:py-2 lg:mt-auto lg:space-y-2.5 lg:border-t lg:border-navy-line lg:px-2 lg:pt-3">
            <p className="text-xs font-medium text-white">
              <span>{role}: {name}</span>
              {info.data?.demo && !name.endsWith('(demo)') ? <span> (demo)</span> : null}
            </p>
            {/* Next to the button, because the top of the page can be out of sight. */}
            {signOutFailed ? <p role="alert" className="notice notice-bad text-xs max-lg:w-full">Sign out did not work. You are still signed in. Reload the page and try again.</p> : null}
            <button type="button" onClick={() => void signOut()} className="btn btn-secondary btn-small lg:w-full">
              Sign out
            </button>
          </div>
        </header>
        <main className="min-w-0 px-5 pt-6 pb-16 lg:px-8 lg:pt-8 2xl:px-10">
          <div className="max-w-[90rem]">
            <Outlet />
          </div>
        </main>
      </div>
    </>
  );
}
