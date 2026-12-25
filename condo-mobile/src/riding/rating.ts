/** Rating a ride once (P11). */
import type { NewRating, RatingTag } from '@/api/booking-types';
import { ApiError } from '@/api/client';
import { outcomeUnknown } from '@/trips/submit';

export const MAX_TAGS = 4;
export const MAX_COMMENT = 500;

const GOOD: readonly RatingTag[] = ['ON_TIME', 'SAFE_DRIVING', 'CLEAN_CAR', 'FRIENDLY'];
const BAD: readonly RatingTag[] = ['LATE', 'UNSAFE_DRIVING', 'DIRTY_CAR', 'RUDE'];

export function tagsFor(stars: number): readonly RatingTag[] {
  if (stars === 0) return [];
  if (stars === 3) return [...GOOD, ...BAD];
  return stars > 3 ? GOOD : BAD;
}

export function toggleTag(tags: RatingTag[], tag: RatingTag): RatingTag[] {
  if (tags.includes(tag)) return tags.filter((one) => one !== tag);
  return tags.length < MAX_TAGS ? [...tags, tag] : tags;
}

export function ratingOf(stars: number, tags: RatingTag[], comment: string): NewRating {
  // Tags chosen before the stars were changed and no longer on the screen are not sent.
  const shown = tags.filter((tag) => tagsFor(stars).includes(tag));
  const words = comment.trim().slice(0, MAX_COMMENT);
  return { stars, ...(shown.length ? { tags: shown } : {}), ...(words ? { comment: words } : {}) };
}

export interface RatingAttempt {
  key: string;
  body: NewRating;
}

export type RatingOutcome =
  | { result: 'rated'; stars: number }
  /** There is one already, perhaps from a try whose answer was lost, or the time for it is over: read the booking. */
  | { result: 'closed' }
  /** `attempt` stays when the outcome is unknown: the same rating goes again with the same key. */
  | { result: 'failed'; error: unknown; attempt: RatingAttempt | null };

export async function rateRide(
  body: NewRating,
  pending: RatingAttempt | null,
  ports: { newKey(): string; send(attempt: RatingAttempt): Promise<unknown> },
): Promise<RatingOutcome> {
  const same = pending && JSON.stringify(pending.body) === JSON.stringify(body);
  const attempt = same ? pending : { key: ports.newKey(), body };
  try {
    await ports.send(attempt);
    return { result: 'rated', stars: body.stars };
  } catch (error) {
    if (error instanceof ApiError && error.code === 'INVALID_STATE') return { result: 'closed' };
    return { result: 'failed', error, attempt: outcomeUnknown(error) ? attempt : null };
  }
}
