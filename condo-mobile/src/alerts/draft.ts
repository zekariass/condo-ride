/** What the alert form holds, where it comes from (a search or a saved alert) and the request it becomes. */
import type { NewSavedRoute, SavedRoute } from '@/api/alert-types';
import { addDays, minutesOf, toTime, weekdayOf } from '@/lib/addis-time';
import type { PlaceRef, RideSearch } from '@/riding/search';

import { daysOf, maskOf } from './days';

export interface AlertDraft {
  from: PlaceRef | null;
  to: PlaceRef | null;
  /** ISO weekdays, Monday = 1. */
  days: number[];
  /** `HH:mm`, Addis Ababa. */
  start: string;
  end: string;
  seats: number;
  walkMeters: number;
}

const WORKDAYS = [1, 2, 3, 4, 5];
/** A search for any time: when rides run. */
const ALL_DAY = { start: '05:00', end: '22:00' };
/** The time sheet goes in steps of five minutes, and a window stays within its day. */
const LAST_MINUTE = 23 * 60 + 55;
/** Minutes around the time searched for in which the passenger would get on. */
const PICKUP: Record<RideSearch['semantics'], [number, number]> = {
  LEAVE_AFTER: [0, 90],
  AROUND: [-60, 60],
  // By then they want to be there, so they get on well before it.
  ARRIVE_BY: [-120, -30],
};

export function newDraft(): AlertDraft {
  return { from: null, to: null, days: WORKDAYS, start: '07:00', end: '08:30', seats: 1, walkMeters: 500 };
}

/** Nothing the search already knows is asked again (product requirements AC-07). */
export function draftFromSearch(search: RideSearch): AlertDraft {
  return {
    from: search.from,
    to: search.to,
    days: daysFrom(search),
    ...windowFrom(search),
    seats: search.seats,
    walkMeters: search.walkMeters,
  };
}

/** Somebody who looks for a ride on a working day usually travels on the others too; a weekend trip is for that day. */
function daysFrom({ date, days, time }: RideSearch): number[] {
  const searched = Array.from({ length: time ? 1 : Math.min(days, 7) }, (_, i) => weekdayOf(addDays(date, i)));
  return searched.every((day) => WORKDAYS.includes(day)) ? WORKDAYS : searched.sort((a, b) => a - b);
}

function windowFrom({ time, until, semantics }: RideSearch): { start: string; end: string } {
  if (!time) return ALL_DAY;
  if (until) return { start: time, end: until };
  const [before, after] = PICKUP[semantics];
  const end = Math.min(LAST_MINUTE, Math.max(30, minutesOf(time) + after));
  const start = Math.max(0, Math.min(minutesOf(time) + before, end - 30));
  return { start: fromMinutes(start), end: fromMinutes(end) };
}

const fromMinutes = (minutes: number) => toTime(Math.floor(minutes / 60), minutes % 60);
const placeOf = ({ placeId, nameEn, nameAm }: SavedRoute['origin']): PlaceRef => ({ id: placeId, nameEn, nameAm });
const hhmm = (time: string) => time.slice(0, 5);

export function draftFromAlert(alert: SavedRoute): AlertDraft {
  return {
    from: placeOf(alert.origin),
    to: placeOf(alert.destination),
    days: daysOf(alert.daysOfWeek),
    start: hhmm(alert.windowStart),
    end: hhmm(alert.windowEnd),
    seats: alert.seats,
    walkMeters: alert.maxWalkMeters,
  };
}

/** Another start moves the end along, so that the window keeps its length as far as the day goes. */
export function withStart(draft: AlertDraft, start: string): AlertDraft {
  const length = minutesOf(draft.end) - minutesOf(draft.start);
  if (length <= 0) return { ...draft, start };
  return { ...draft, start, end: fromMinutes(Math.min(LAST_MINUTE, minutesOf(start) + length)) };
}

export type AlertProblem = 'places' | 'same' | 'days' | 'window';

export function alertProblem(draft: AlertDraft): AlertProblem | null {
  if (!draft.from || !draft.to) return 'places';
  if (draft.from.id === draft.to.id) return 'same';
  if (draft.days.length === 0) return 'days';
  return minutesOf(draft.end) > minutesOf(draft.start) ? null : 'window';
}

/** Null while something is missing. */
export function bodyOf(draft: AlertDraft): NewSavedRoute | null {
  if (alertProblem(draft) || !draft.from || !draft.to) return null;
  return {
    originPlaceId: draft.from.id,
    destinationPlaceId: draft.to.id,
    daysOfWeek: maskOf(draft.days),
    windowStart: draft.start,
    windowEnd: draft.end,
    seats: draft.seats,
    maxWalkMeters: draft.walkMeters,
  };
}

/** What the server allows only once: the way, the days and the window. */
export function sameAlert(alert: SavedRoute, body: NewSavedRoute): boolean {
  return (
    alert.origin.placeId === body.originPlaceId &&
    alert.destination.placeId === body.destinationPlaceId &&
    alert.daysOfWeek === body.daysOfWeek &&
    hhmm(alert.windowStart) === body.windowStart &&
    hhmm(alert.windowEnd) === body.windowEnd
  );
}

/** The search that shows the rides of an alert on one day. */
export function searchFromAlert(alert: SavedRoute, day: string): RideSearch {
  return {
    from: placeOf(alert.origin),
    to: placeOf(alert.destination),
    date: day,
    time: hhmm(alert.windowStart),
    until: hhmm(alert.windowEnd),
    semantics: 'LEAVE_AFTER',
    seats: alert.seats,
    days: 1,
    walkMeters: alert.maxWalkMeters,
  };
}
