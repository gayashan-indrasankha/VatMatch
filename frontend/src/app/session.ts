import { useQuery } from '@tanstack/react-query';
import { ApiError, getInfo, getMe, listMonths } from '../api/client';

export const keys = {
  me: ['me'] as const,
  info: ['info'] as const,
  months: ['months'] as const,
};

/** The signed-in user. `null` means that nobody is signed in, which is an answer and not an error. */
export function useMe() {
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
  });
}

export const useInfo = () => useQuery({ queryKey: keys.info, queryFn: getInfo, retry: false });
export const useMonths = (enabled = true) => useQuery({ queryKey: keys.months, queryFn: listMonths, retry: false, enabled });
