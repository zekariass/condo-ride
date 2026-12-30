/** What the passenger is looking for, and the request it becomes (product requirements §10.3). */
import type { SearchEmptyAction } from '@/api/alert-types';
import type { Place, SearchCriteria, SearchSort, SearchTab, WindowSemantics } from '@/api/booking-types';
import { addDays, addisInstant } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

export type PlaceRef = Pick<Place, 'id' | 'nameEn' | 'nameAm'>;

export interface RideSearch {
  from: PlaceRef | null;
  to: PlaceRef | null;
  /** Addis Ababa day. */
  date: string;
  /** `HH:mm`; null = any time of that day. */
  time: string | null;
  /** `HH:mm`, with `time`: the window ends then. Only from a route alert; choosing a time ends it. */
  until?: string;
  semantics: WindowSemantics;
  seats: number;
  /** Days looked at from `date` on, when there is no time. */
  days: number;
  walkMeters: number;
  /** The seat is wanted every weekday: the ride chosen is repeated instead of booked once. */
  weekdays?: boolean;
}

export const MAX_SEATS = 12;
export const MAX_DAYS_AHEAD = 30;
const DAY_STEPS = [1, 3, 7];
const WALK_STEPS = [500, 1000, 2000];
const HOUR = 3_600_000;
/** Minutes before and after the chosen time that still fit. */
const AROUND: Record<WindowSemantics, [number, number]> = {
  LEAVE_AFTER: [0, 3 * HOUR],
  ARRIVE_BY: [3 * HOUR, 0],
  AROUND: [HOUR, HOUR],
};

/** Shown as tabs. AVAILABLE_SEATS is not: every result has the seats asked for. */
export const TABS: readonly SearchTab[] = ['ON_THE_WAY', 'DEPARTING_SOON', 'SCHEDULED', 'NEW'];

/** In the order of Figma P05; the first is what everybody sees at first. */
export const SORTS: readonly SearchSort[] = ['EARLIEST', 'CHEAPEST', 'TOP_RATED', 'MOST_SEATS', 'BEST_MATCH'];

export function newSearch(now: Date): RideSearch {
  return { from: null, to: null, date: isoDateInAddis(now), time: null, semantics: 'LEAVE_AFTER', seats: 1, days: 1, walkMeters: WALK_STEPS[0] };
}

/** The window in time, cut to what is still ahead; null when all of it has passed. */
export function windowOf(search: RideSearch, now: Date): SearchCriteria['window'] | null {
  let start: number;
  let end: number;
  if (search.time) {
    const at = addisInstant(search.date, search.time).getTime();
    const [before, after] = AROUND[search.semantics];
    start = search.until ? at : at - before;
    end = search.until ? addisInstant(search.date, search.until).getTime() : at + after;
  } else {
    start = addisInstant(search.date, '00:00').getTime();
    end = addisInstant(addDays(search.date, search.days), '00:00').getTime();
  }
  start = Math.max(start, now.getTime());
  if (start >= end) return null;
  return { start: new Date(start).toISOString(), end: new Date(end).toISOString(), semantics: search.time ? search.semantics : 'LEAVE_AFTER' };
}

export type SearchProblem = 'places' | 'same' | 'past';

export function problemOf(search: RideSearch, now: Date): SearchProblem | null {
  if (!search.from || !search.to) return 'places';
  if (search.from.id === search.to.id) return 'same';
  return windowOf(search, now) ? null : 'past';
}

export function criteriaOf(search: RideSearch, now: Date): SearchCriteria | null {
  const window = windowOf(search, now);
  if (!search.from || !search.to || search.from.id === search.to.id || !window) return null;
  return {
    origin: { placeId: search.from.id },
    destination: { placeId: search.to.id },
    window,
    seats: search.seats,
    maxWalkMeters: search.walkMeters,
    paymentPreference: 'CASH',
  };
}

/** The next wider search for what the server says can still help; null when there is no wider one. */
export function widened(search: RideSearch, action: SearchEmptyAction): RideSearch | null {
  if (action === 'INCREASE_WALK') {
    const walkMeters = WALK_STEPS.find((step) => step > search.walkMeters);
    return walkMeters ? { ...search, walkMeters } : null;
  }
  if (action !== 'WIDEN_WINDOW') return null;
  if (search.time) return { ...search, time: null, until: undefined, days: 1 };
  const days = DAY_STEPS.find((step) => step > search.days);
  return days ? { ...search, days } : null;
}

/** Newest first, each pair once. */
export function withRecent(recents: RecentTrip[], from: PlaceRef, to: PlaceRef): RecentTrip[] {
  const ref = ({ id, nameEn, nameAm }: PlaceRef): PlaceRef => ({ id, nameEn, nameAm });
  return [{ from: ref(from), to: ref(to) }, ...recents.filter((trip) => trip.from.id !== from.id || trip.to.id !== to.id)].slice(0, 3);
}

export interface RecentTrip {
  from: PlaceRef;
  to: PlaceRef;
}
