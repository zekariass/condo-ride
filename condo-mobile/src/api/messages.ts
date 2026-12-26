/** The inbox and what is sent to the phone (API specification §3.13). One inbox per person, for riding and driving. */
import { useInfiniteQuery, useQuery, type InfiniteData } from '@tanstack/react-query';

import { useSession } from '@/session/session';

import type { MessagePage, MessageSettings } from './message-types';
import { api, unwrap } from './client';
import { optimistically } from './optimistic';
import { queryClient } from './queries';

const PAGE = 20;
/** Shown under the alerts. */
export const NEWEST = 3;
const STALE = 15_000;

export const messageApi = {
  page: (limit: number, cursor?: string) => unwrap(api.GET('/v1/me/messages', { params: { query: { limit, ...(cursor ? { cursor } : {}) } } })),
  read: (upTo: string) => unwrap(api.POST('/v1/me/messages/read', { body: { upTo } })),
  settings: () => unwrap(api.GET('/v1/me/message-settings')),
  changeSettings: (body: Partial<MessageSettings>) => unwrap(api.PATCH('/v1/me/message-settings', { body })),
};

export const messageKeys = {
  all: ['messages'] as const,
  newest: ['messages', 'newest'] as const,
  list: ['messages', 'list'] as const,
  settings: ['messages', 'settings'] as const,
};

function useSignedIn(): boolean {
  return useSession().session.status === 'signedIn';
}

/** The newest few and how many are unread: for the badge, the bell and the list under the alerts. */
export function useNewestMessages() {
  return useQuery({ queryKey: messageKeys.newest, queryFn: () => messageApi.page(NEWEST), enabled: useSignedIn(), staleTime: STALE });
}

export function useMessages() {
  return useInfiniteQuery({
    queryKey: messageKeys.list,
    queryFn: ({ pageParam }) => messageApi.page(PAGE, pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    enabled: useSignedIn(),
    staleTime: STALE,
  });
}

/**
 * Everything up to this message has been seen. The marks in the open list stay until it is read again, so that the
 * person can still tell what was new. Best effort: what fails stays unread and is marked the next time.
 */
export async function markRead(upTo: string): Promise<void> {
  try {
    await messageApi.read(upTo);
  } catch {
    return;
  }
  await queryClient.invalidateQueries({ queryKey: messageKeys.newest });
}

/** After a message was opened: it is no longer new, wherever it is listed. */
export function openedMessage(upTo: string): void {
  const seen = (page: MessagePage): MessagePage => {
    const at = page.items.findIndex((item) => item.id === upTo);
    return at < 0 ? page : { ...page, items: page.items.map((item, i) => (i >= at ? { ...item, read: true } : item)) };
  };
  queryClient.setQueryData<MessagePage>(messageKeys.newest, (page) => page && seen(page));
  queryClient.setQueryData<InfiniteData<MessagePage>>(messageKeys.list, (data) => data && { ...data, pages: data.pages.map(seen) });
  void markRead(upTo);
}

export function useMessageSettings() {
  return useQuery({ queryKey: messageKeys.settings, queryFn: messageApi.settings, enabled: useSignedIn(), staleTime: STALE });
}

export async function changeSetting(name: keyof MessageSettings, on: boolean): Promise<void> {
  const set = (value: boolean) => (settings: MessageSettings) => ({ ...settings, [name]: value });
  const settings = await optimistically<MessageSettings, MessageSettings>(queryClient, messageKeys.settings, {
    change: set(on),
    undo: set(!on),
    send: () => messageApi.changeSettings({ [name]: on }),
  });
  // Only the one that was changed: another switch may be on its way.
  queryClient.setQueryData<MessageSettings>(messageKeys.settings, (now) => now && { ...now, [name]: settings[name] });
}
