import { useQueryClient, type QueryClient } from '@tanstack/react-query';
import { useLocation, useNavigate, useOutletContext, useSearchParams } from 'react-router';
import type { CodeSent, User } from '../../api/types';
import { keys } from '../../app/session';
import { safeNext } from './safeNext';

/** A sign-in whose password was right and that now waits for its code. */
export type Waiting = {
  sent: CodeSent;
  /** The moment from which a new code can be asked for, in milliseconds since 1970. */
  resendAt: number;
};

/** What the pages of the sign-in share, through the frame around them. */
export type SignInSteps = {
  pending: Waiting | undefined;
  setPending: (waiting: Waiting) => void;
};

export const useSignInSteps = () => useOutletContext<SignInSteps>();

export const waitingFor = (sent: CodeSent): Waiting => ({ sent, resendAt: Date.now() + sent.resendAfterSeconds * 1000 });

/** The address of a page of the sign-in, which keeps the address that the person asked for. */
export const withNext = (path: string, next: string | null) => (next ? `${path}?next=${encodeURIComponent(next)}` : path);

/** Whether the person came here from another page of the application, and not by opening the address. */
export const useArrived = () => useLocation().key !== 'default';

/** Drops what an earlier session loaded, or failed to load, so that the next person is not shown it. */
export function forgetEarlierAnswers(client: QueryClient) {
  client.removeQueries({ predicate: (query) => query.queryKey[0] !== keys.me[0] && query.queryKey[0] !== keys.info[0] });
}

/** What happens after the server said who is signed in. */
export function useEnter() {
  const client = useQueryClient();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  return (user: User) => {
    forgetEarlierAnswers(client);
    client.setQueryData(keys.me, user);
    void navigate(safeNext(params.get('next')), { replace: true });
  };
}
