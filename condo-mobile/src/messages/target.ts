/** Where a message or a push leads (API specification §3.13). */
import type { MessageTarget } from '@/api/message-types';

/** The part of the app a screen belongs to; `any`: reachable in both. */
export type Side = 'passenger' | 'driver' | 'any';

export interface Destination {
  side: Side;
  pathname:
    | '/riding/booking/[id]'
    | '/riding/ride/[id]'
    | '/riding/alert-rides'
    | '/riding/repeat/[id]'
    | '/rides'
    | '/trips'
    | '/driving/trip/[id]'
    | '/driving/run/[id]'
    | '/driving/commission'
    | '/driving/rewards'
    | '/riding/credit'
    | '/drive'
    | '/help/[id]'
    | '/help/new'
    | '/chat/[id]'
    | '/safety/emergency'
    | '/messages';
  params?: Record<string, string>;
}

const INBOX: Destination = { side: 'any', pathname: '/messages' };

/** Reminders about several at once have no target: the list has them all. */
const LISTS: Record<string, Destination | undefined> = {
  RIDES_TOMORROW: { side: 'passenger', pathname: '/rides' },
  TRIPS_TOMORROW: { side: 'driver', pathname: '/trips' },
};

/** Null for a message that leads nowhere, or somewhere this version does not know. */
export function destinationOf(target: MessageTarget | null | undefined, type?: string): Destination | null {
  if (!target) return type === undefined ? null : (LISTS[type] ?? null);
  const { kind, id, query } = target;
  switch (kind) {
    case 'BOOKING':
      return { side: 'passenger', pathname: '/riding/booking/[id]', params: { id } };
    case 'RIDE': {
      const { pickup, dropoff, seats } = query ?? {};
      return { side: 'passenger', pathname: '/riding/ride/[id]', params: { id, ...(pickup && dropoff ? { pickup, dropoff } : {}), ...(seats ? { seats } : {}) } };
    }
    case 'SAVED_ROUTE':
      return { side: 'passenger', pathname: '/riding/alert-rides', params: { id, ...(query?.day ? { day: query.day } : {}) } };
    case 'RECURRING_BOOKING':
      return { side: 'passenger', pathname: '/riding/repeat/[id]', params: { id } };
    case 'DRIVER_RIDE':
      // Somebody waits for an answer, which is given while running the trip.
      return { side: 'driver', pathname: type === 'JOIN_REQUESTED' ? '/driving/run/[id]' : '/driving/trip/[id]', params: { id } };
    case 'DRIVER_APPLICATION':
      return { side: 'any', pathname: '/drive' };
    case 'DRIVER_WALLET':
      return { side: 'driver', pathname: '/driving/commission' };
    case 'DRIVER_REWARDS':
      return { side: 'driver', pathname: '/driving/rewards' };
    case 'RIDE_CREDIT':
      return { side: 'passenger', pathname: '/riding/credit' };
    case 'SUPPORT_CASE':
      return { side: 'any', pathname: '/help/[id]', params: { id } };
    case 'CHAT':
      return { side: 'any', pathname: '/chat/[id]', params: { id } };
    default:
      return null;
  }
}

export type Step = { do: 'go'; to: Destination } | { do: 'switch'; mode: 'passenger' | 'driver' };

/** A tab lies under every other screen: it is gone back to, not opened once more. */
export const isTab = ({ pathname }: Destination) => pathname === '/rides' || pathname === '/trips';

/** What to do next to get there: change sides first when it is on the other one. */
export function nextStep(to: Destination, mode: 'passenger' | 'driver', canDrive: boolean): Step {
  if (to.side === 'any' || to.side === mode) return { do: 'go', to };
  // No longer a driver, or not known to be one yet: the message itself says what happened.
  if (to.side === 'driver' && !canDrive) return { do: 'go', to: INBOX };
  return { do: 'switch', mode: to.side };
}

/** From the data of a push. The inbox when it leads nowhere; null when it is not one of ours. */
export function pushedDestination(data: unknown): { to: Destination; messageId?: string } | null {
  if (typeof data !== 'object' || data === null) return null;
  const { type, messageId, target } = data as Record<string, unknown>;
  if (typeof type !== 'string') return null;
  const to = target == null ? destinationOf(null, type) : isTarget(target) ? destinationOf(target, type) : null;
  return { to: to ?? INBOX, ...(typeof messageId === 'string' ? { messageId } : {}) };
}

function isTarget(value: unknown): value is MessageTarget {
  if (typeof value !== 'object' || value === null) return false;
  const { kind, id, query } = value as Record<string, unknown>;
  const strings = query == null || (typeof query === 'object' && Object.values(query).every((v) => typeof v === 'string'));
  return typeof kind === 'string' && typeof id === 'string' && strings;
}
