/** What the driver sees: the last ride and manifest read, with everything done on this phone since. */
import type { CashStatus, Manifest, ManifestPassenger, PassengerStatus, RunRide } from '@/api/run-types';

import { isCommand } from './queue';
import { hasEnded, type LocalRun, type StoredAction } from './store';
import { usualWait, waitsUntil } from './timing';

export interface RunStop {
  seq: number;
  placeId: string;
  nameEn: string;
  nameAm: string;
  plannedAt: string;
  pickup: boolean;
  dropoff: boolean;
  location?: { lat: number; lng: number };
  eta?: string;
  approximate: boolean;
  arrivedAt?: string;
  departedAt?: string;
  /** From when a missing rider may be marked; once the vehicle has arrived. */
  waitsUntil?: number;
}

/**
 * - `ahead`: published, the driver has not said that they are on the way.
 * - `driving`: on the way to `next`; also to the first stop, before the start.
 * - `atStop`: at `current`.
 * - `finished`: completed, or only the confirmation is missing. `over`: cancelled or not operated.
 */
export type Phase = 'ahead' | 'driving' | 'atStop' | 'finished' | 'over';

export interface RunView {
  ride: RunRide;
  manifest: Manifest;
  status: RunRide['status'];
  phase: Phase;
  stops: RunStop[];
  passengers: ManifestPassenger[];
  /** Where the trip starts: the first stop where riders get on. */
  first: RunStop;
  last: RunStop;
  current?: RunStop;
  next?: RunStop;
  /** Travellers on board, and all who are or will be. */
  onBoard: number;
  expected: number;
  /** At a stop, for missing riders. */
  waitMinutes: number;
  /** Completing is waiting for the network. */
  completing: boolean;
}

const LATEST_FIRST = -1;

function applyToPassenger(passenger: ManifestPassenger, { event }: StoredAction): ManifestPassenger {
  if (!event || !('bookingId' in event) || event.bookingId !== passenger.bookingId) return passenger;
  const change = (status: PassengerStatus, extra: Partial<ManifestPassenger> = {}) => ({ ...passenger, status, ...extra });
  const cash = (cashCollectionStatus: CashStatus) => ({ ...passenger, cashCollectionStatus });
  switch (event.type) {
    case 'BOARDED':
      return change('BOARDED', { boardedAt: event.deviceRecordedAt });
    case 'NO_SHOW':
      return change('NO_SHOW');
    case 'DROPPED_OFF':
      return change('COMPLETED', { droppedOffAt: event.deviceRecordedAt });
    case 'CASH_COLLECTED':
      return cash('COLLECTED');
    case 'CASH_NOT_COLLECTED':
      return cash('NOT_COLLECTED');
    default:
      return passenger;
  }
}

/** Refused actions had no effect. A refused start did happen, though, when the driver has gone on since. */
function effective(actions: StoredAction[]): StoredAction[] {
  return actions.filter(
    (action, i) => action.state !== 'rejected' || (action.type === 'START' && actions.slice(i + 1).some((later) => later.state !== 'rejected')),
  );
}

export function runView({ snapshot, actions }: LocalRun): RunView | null {
  if (!snapshot) return null;
  const { ride, manifest, liveStops } = snapshot;
  const waitMinutes = snapshot.waitMinutes ?? usualWait(ride.vehicle.categoryCode);
  let status = ride.status;
  let completing = false;
  const done = hasEnded(ride) ? [] : effective(actions);

  const stops: RunStop[] = ride.stops.map((stop) => {
    const live = liveStops?.find((l) => l.seq === stop.seq);
    return {
      seq: stop.seq,
      placeId: stop.placeId,
      nameEn: stop.nameEn,
      nameAm: stop.nameAm,
      plannedAt: stop.plannedDepartureAt,
      pickup: stop.pickup,
      dropoff: stop.dropoff,
      location: live?.location,
      eta: live?.eta ?? undefined,
      approximate: live?.approximate ?? true,
      arrivedAt: stop.arrivedAt ?? live?.arrivedAt ?? undefined,
      departedAt: stop.departedAt ?? live?.departedAt ?? undefined,
    };
  });
  const first = stops.find((stop) => stop.pickup) ?? stops[0];
  const last = stops[stops.length - 1];
  const leave = (seq: number, at: string) => stops.filter((stop) => stop.seq <= seq).forEach((stop) => (stop.departedAt ??= at));

  let passengers = manifest.passengers;
  for (const action of done) {
    if (action.type === 'READY') {
      if (status === 'PUBLISHED') status = 'READY_TO_DEPART';
    } else if (action.type === 'START') {
      status = 'IN_PROGRESS';
      first.arrivedAt ??= action.at;
      leave(first.seq, action.at);
    } else if (action.type === 'COMPLETE') {
      status = 'COMPLETED';
      completing = action.state === 'pending';
    } else if (action.event?.type === 'ARRIVED_AT_STOP') {
      const { stopSeq } = action.event;
      const stop = stops.find((s) => s.seq === stopSeq);
      if (stop) stop.arrivedAt ??= action.at;
    } else if (action.event?.type === 'DEPARTED_STOP') {
      leave(action.event.stopSeq, action.at);
    } else {
      passengers = passengers.map((passenger) => applyToPassenger(passenger, action));
    }
  }

  // A stop behind the vehicle is behind it, whether or not anybody pressed "arrived" there.
  const behind = Math.max(0, ...stops.filter((stop) => stop.departedAt).map((stop) => stop.seq));
  for (const stop of stops) {
    if (stop.arrivedAt) {
      const live = liveStops?.find((l) => l.seq === stop.seq)?.waitsUntil;
      stop.waitsUntil = live ? Date.parse(live) : waitsUntil(stop.arrivedAt, stop.plannedAt, waitMinutes);
    }
  }
  const running = status === 'READY_TO_DEPART' || status === 'IN_PROGRESS';
  const reached = stops.filter((stop) => stop.arrivedAt && !stop.departedAt && stop.seq > behind);
  const current = running ? reached[reached.length - 1] : undefined;
  const ahead = stops.filter((stop) => stop.seq > Math.max(behind, current?.seq ?? 0));
  const work = (stop: RunStop) =>
    passengers.some(
      (p) => (p.status === 'CONFIRMED' && (p.pickupSeq === stop.seq || p.dropoffSeq === stop.seq)) || (p.status === 'BOARDED' && p.dropoffSeq === stop.seq),
    );
  const next = running ? (status === 'READY_TO_DEPART' && !current ? first : (ahead.find(work) ?? ahead[ahead.length - 1])) : undefined;

  const phase: Phase =
    status === 'COMPLETED' ? 'finished' : status === 'CANCELLED' || status === 'NOT_OPERATED' ? 'over' : !running ? 'ahead' : current || !next ? 'atStop' : 'driving';
  const seats = (...statuses: PassengerStatus[]) =>
    passengers.filter((p) => statuses.includes(p.status)).reduce((sum, p) => sum + p.seats, 0);

  return {
    ride,
    // Codes are checked against what is on the screen, not against an older list.
    manifest: { ...manifest, passengers },
    status,
    phase,
    stops,
    passengers,
    first,
    last,
    // Past the last stop there is nothing but finishing the trip there.
    current: current ?? (running && !next ? last : undefined),
    next,
    onBoard: seats('BOARDED'),
    expected: seats('BOARDED', 'CONFIRMED'),
    waitMinutes,
    completing,
  };
}

/** Riders who should have got on by now and were neither checked in nor marked. */
export function missingAt(view: RunView, seq: number): ManifestPassenger[] {
  return view.passengers.filter((p) => p.status === 'CONFIRMED' && p.pickupSeq <= seq);
}

export function gettingOnAt(view: RunView, seq: number): ManifestPassenger[] {
  return view.passengers.filter((p) => p.pickupSeq === seq || (p.status === 'CONFIRMED' && p.pickupSeq < seq));
}

/** Also riders whose stop has passed and who are still on board. */
export function gettingOffAt(view: RunView, seq: number): ManifestPassenger[] {
  return view.passengers.filter((p) => p.pickupSeq < seq && ((p.status === 'BOARDED' && p.dropoffSeq <= seq) || (p.status === 'COMPLETED' && p.dropoffSeq === seq)));
}

export const owesCash = (p: ManifestPassenger) =>
  p.paymentMethod === 'CASH' && p.cashCollectionStatus === 'PENDING' && (p.status === 'BOARDED' || p.status === 'COMPLETED');

/**
 * Where somebody could still get on: the next stop after which a seat is free. Counted are the seats free from there to
 * the end, as on Today; more may be free for a part of the way.
 */
export function openAt({ ride, stops }: Pick<RunView, 'ride' | 'stops'>): { seq: number; seats: number } | null {
  if (!ride.enRouteBookingEnabled) return null;
  const free = (from: number) => ride.segments.filter(({ startSeq }) => startSeq >= from).map((s) => s.capacitySeats - s.seatsReserved);
  const stop = stops.find(({ seq, pickup, departedAt }) => pickup && !departedAt && (free(seq)[0] ?? 0) > 0);
  if (!stop) return null;
  return { seq: stop.seq, seats: Math.min(...free(stop.seq)) || free(stop.seq)[0] };
}

/** What still keeps the trip from being completed. Riders on board whose cash is recorded are closed by completing. */
export function openPassengers(view: RunView): ManifestPassenger[] {
  return view.passengers.filter((p) => p.status === 'CONFIRMED' || owesCash(p));
}

/** Riders whose no-show can be marked, by the stop where they were expected. */
export function noShowFrom(view: RunView, passenger: ManifestPassenger): number | null {
  const stop = view.stops.find((s) => s.seq === passenger.pickupSeq);
  if (stop?.waitsUntil) return stop.waitsUntil;
  // The driver never said "arrived" there: the wait counts from the stop where they are now.
  return view.current && view.current.seq > passenger.pickupSeq ? (view.current.waitsUntil ?? null) : null;
}

/** Refused actions, by rider, latest trouble first; a refused command stands alone. */
export interface Problem {
  key: string;
  ids: string[];
  /** The first one refused: the others follow from it. */
  cause: StoredAction;
  bookingId?: string;
}

export function problemsOf(actions: StoredAction[]): Problem[] {
  const problems = new Map<string, Problem>();
  for (const action of actions) {
    if (action.state !== 'rejected') continue;
    const bookingId = action.event && 'bookingId' in action.event ? action.event.bookingId : undefined;
    const key = isCommand(action.type) ? action.id : (bookingId ?? `stop-${action.id}`);
    const known = problems.get(key);
    if (known) known.ids.push(action.id);
    else problems.set(key, { key, ids: [action.id], cause: action, bookingId });
  }
  return [...problems.values()].sort((a, b) => LATEST_FIRST * (a.cause.position - b.cause.position));
}
