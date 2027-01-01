import { useQuery } from '@tanstack/react-query';
import { ApiError, getInfo, getMe, listMonths } from '../api/client';

export const keys = {
  me: ['me'] as const,
  info: ['info'] as const,
  months: ['months'] as const,
};

/**
 * The signed-in user. `null` means that nobody is signed in, which is an answer and not an error.
 * With `ask`, the server is asked again even when an answer is at hand, because a session can have ended since.
 */
export function useMe({ ask = false }: { ask?: boolean } = {}) {
  return useQuery({
    queryKey: keys.me,
    queryFn: async () => {
      try {
        return await getMe();
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) return null;
        throw error;
      }
    },
    retry: false,
    ...(ask ? { refetchOnMount: 'always' as const } : {}),
  });
}

/** What the sign-in page is told when a session that was open has ended, so that it can say so. */
export const SESSION_ENDED = { why: 'ended' } as const;

export const useInfo = () => useQuery({ queryKey: keys.info, queryFn: getInfo, retry: false });
export const useMonths = (enabled = true) => useQuery({ queryKey: keys.months, queryFn: listMonths, retry: false, enabled });
