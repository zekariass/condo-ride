/** Asking Condo Ride for help and reporting something (API specification §2.6). For riding and driving alike. */
import { useQuery } from '@tanstack/react-query';

import { useSession } from '@/session/session';
import { pause } from '@/storage/low-data';

import { api, unwrap } from './client';
import { queryClient } from './queries';
import type { components } from './schema';

type Schemas = components['schemas'];

/** `canReply`: also for a while after it was closed; writing then opens it again. `trip.code` is absent for a driver's trip. */
export type SupportCase = Schemas['SupportCase'];
export type SupportTopic = SupportCase['topic'];
export type NewSupportCase = Schemas['NewSupportCase'];
/** `messages`: oldest first. */
export type SupportConversation = Schemas['SupportConversation'];

export const MAX_TEXT = 2000;
const STALE = 15_000;
/** While a conversation is looked at. */
const EVERY_MS = 15_000;

const once = (key: string) => ({ 'Idempotency-Key': key });

export const supportApi = {
  cases: () => unwrap(api.GET('/v1/support-cases')),
  conversation: (id: string) => unwrap(api.GET('/v1/support-cases/{id}', { params: { path: { id } } })),
  open: (body: NewSupportCase, key: string) => unwrap(api.POST('/v1/support-cases', { params: { header: once(key) }, body })),
  write: (id: string, text: string, key: string) => unwrap(api.POST('/v1/support-cases/{id}/messages', { params: { path: { id }, header: once(key) }, body: { text } })),
};

export const supportKeys = {
  all: ['support'] as const,
  cases: ['support', 'cases'] as const,
  conversation: (id: string) => ['support', 'case', id] as const,
};

export function useSupportCases() {
  const signedIn = useSession().session.status === 'signedIn';
  return useQuery({ queryKey: supportKeys.cases, queryFn: supportApi.cases, enabled: signedIn, staleTime: STALE });
}

export function useConversation(id: string, watching: boolean) {
  return useQuery({ queryKey: supportKeys.conversation(id), queryFn: () => supportApi.conversation(id), staleTime: STALE, refetchInterval: watching ? pause(EVERY_MS) : false });
}

/** After writing: the answer already has everything. */
export function conversationChanged(conversation: SupportConversation): void {
  queryClient.setQueryData(supportKeys.conversation(conversation.supportCase.id), conversation);
  void queryClient.invalidateQueries({ queryKey: supportKeys.cases });
}
