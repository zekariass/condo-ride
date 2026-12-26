import type { QueryClient, QueryKey } from '@tanstack/react-query';

/**
 * Shows a change at once, before the server has answered. When it is refused or never arrives, only this change is taken
 * back: what else was read or changed in the meantime stays. Throws what `send` threw.
 */
export async function optimistically<T, R>(
  client: QueryClient,
  queryKey: QueryKey,
  { change, undo, send }: { change: (data: T) => T; undo: (data: T) => T; send: () => Promise<R> },
): Promise<R> {
  // An answer on its way was asked for before the change and would overwrite it.
  await client.cancelQueries({ queryKey, exact: true });
  client.setQueryData<T>(queryKey, (data) => data && change(data));
  try {
    return await send();
  } catch (error) {
    client.setQueryData<T>(queryKey, (data) => data && undo(data));
    throw error;
  }
}
