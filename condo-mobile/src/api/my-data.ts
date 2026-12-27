/** A copy of one's own data, and deleting the account (API specification §2.1). */
import { useQuery } from '@tanstack/react-query';

import { useSession } from '@/session/session';

import { api, unwrap } from './client';
import { queryClient } from './queries';
import type { components } from './schema';

/** `open`: what has to be finished first; empty when the account can be deleted now. */
export type AccountDeletion = components['schemas']['AccountDeletion'];
export type OpenBusiness = components['schemas']['OpenBusiness'];

export const myDataApi = {
  /** The page itself, in the language of the account. */
  copy: () => unwrap(api.POST('/v1/me/data-export', { parseAs: 'text' })),
  consequences: () => unwrap(api.GET('/v1/me/deletion-request')),
  deleteAccount: () => unwrap(api.POST('/v1/me/deletion-request')),
};

const KEY = ['my-data', 'deletion'] as const;

/** Always read again: whether something is still open changes on other screens. */
export function useAccountDeletion() {
  const signedIn = useSession().session.status === 'signedIn';
  return useQuery({ queryKey: KEY, queryFn: myDataApi.consequences, enabled: signedIn, staleTime: 0 });
}

export const readDeletionAgain = () => queryClient.invalidateQueries({ queryKey: KEY });
