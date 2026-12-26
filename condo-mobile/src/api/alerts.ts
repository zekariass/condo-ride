/** The passenger's route alerts: saved ways with days and a time of day (API specification §3.4). */
import { useQuery } from '@tanstack/react-query';

import { sameAlert } from '@/alerts/draft';
import { outcomeUnknown } from '@/trips/submit';

import type { NewSavedRoute, SavedRoute, SavedRoutePatch } from './alert-types';
import { api, ApiError, unwrap } from './client';
import { optimistically } from './optimistic';
import { queryClient } from './queries';

const at = (id: string) => ({ path: { id } });
const STALE = 15_000;

export const alertApi = {
  list: () => unwrap(api.GET('/v1/me/saved-routes')),
  one: (id: string) => unwrap(api.GET('/v1/me/saved-routes/{id}', { params: at(id) })),
  create: (body: NewSavedRoute) => unwrap(api.POST('/v1/me/saved-routes', { body })),
  update: ({ id, version }: Pick<SavedRoute, 'id' | 'version'>, body: SavedRoutePatch) =>
    unwrap(api.PATCH('/v1/me/saved-routes/{id}', { params: { ...at(id), header: { 'If-Match': `"${version}"` } }, body })),
  remove: (id: string) => unwrap(api.DELETE('/v1/me/saved-routes/{id}', { params: at(id) })),
};

export const alertKeys = {
  all: ['alerts'] as const,
  list: ['alerts', 'list'] as const,
  one: (id: string) => ['alerts', 'one', id] as const,
};

export function useAlerts() {
  return useQuery({ queryKey: alertKeys.list, queryFn: alertApi.list, staleTime: STALE });
}

export function useAlert(id: string | undefined) {
  return useQuery({ queryKey: alertKeys.one(id ?? ''), queryFn: () => alertApi.one(id as string), enabled: !!id, staleTime: STALE });
}

const alertsChanged = () => queryClient.invalidateQueries({ queryKey: alertKeys.all });

/** The switch moves at once and goes back when it could not be saved. */
export async function switchAlert(alert: SavedRoute, on: boolean): Promise<void> {
  const patch = (change: Partial<SavedRoute>) => (alerts: SavedRoute[]) => alerts.map((one) => (one.id === alert.id ? { ...one, ...change } : one));
  try {
    const saved = await optimistically<SavedRoute[], SavedRoute>(queryClient, alertKeys.list, {
      change: patch({ alertsEnabled: on }),
      undo: patch({ alertsEnabled: alert.alertsEnabled }),
      send: () => alertApi.update(alert, { alertsEnabled: on }),
    });
    // The next change needs the new version, also before the list has been read again.
    queryClient.setQueryData<SavedRoute[]>(alertKeys.list, (alerts) => alerts && patch({ version: saved.version })(alerts));
  } finally {
    // Also after a failure: it may have been changed on another phone, or saved although the answer was lost.
    void alertsChanged();
  }
}

/**
 * `unsure`: an earlier try got no answer. The server refuses the same alert twice; that it is there already then
 * means that the first try worked.
 */
export async function createAlert(body: NewSavedRoute, unsure: boolean): Promise<void> {
  try {
    await alertApi.create(body);
  } catch (error) {
    const refused = error instanceof ApiError && error.code === 'INVALID_STATE';
    if (!(unsure && refused && (await alertApi.list()).some((alert) => sameAlert(alert, body)))) throw error;
  }
  void alertsChanged();
}

export async function updateAlert(alert: SavedRoute, body: SavedRoutePatch): Promise<void> {
  try {
    await alertApi.update(alert, body);
  } finally {
    void alertsChanged();
  }
}

export async function removeAlert(id: string): Promise<void> {
  try {
    await alertApi.remove(id);
  } catch (error) {
    if (outcomeUnknown(error)) void alertsChanged();
    throw error;
  }
  queryClient.setQueryData<SavedRoute[]>(alertKeys.list, (alerts) => alerts?.filter((alert) => alert.id !== id));
  // Not the removed one itself: its screen is still closing and would ask for it again.
  void queryClient.invalidateQueries({ queryKey: alertKeys.list });
}
