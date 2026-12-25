import type { JoinRequest } from '@/api/run-types';

import { secondsLeft } from './timing';

/** Those that can still be answered, soonest pickup first. */
export function openRequests(items: JoinRequest[], now: number): JoinRequest[] {
  return items
    .filter((item) => secondsLeft(item.expiresAt, now) > 0)
    .sort((a, b) => Date.parse(a.estimatedPickupAt) - Date.parse(b.estimatedPickupAt));
}
