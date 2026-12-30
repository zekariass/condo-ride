import type { ManifestPassenger, RunEventDetail, RunRide } from '@/api/run-types';

import type { Snapshot, StoredAction } from '../store';
import { gettingOffAt, gettingOnAt, missingAt, noShowFrom, openAt, openPassengers, problemsOf, runView } from '../view';
import { at, RIDE, rider, snapshot } from './support';

let serial = 0;
const event = (detail: RunEventDetail, minutes: number, extra: Partial<StoredAction> = {}): StoredAction => {
  serial++;
  const id = `e-${serial}`;
  return { id, rideId: RIDE, position: serial, type: detail.type, at: at(minutes), state: 'pending', event: { eventId: id, deviceRecordedAt: at(minutes), ...detail }, ...extra };
};
const command = (type: 'READY' | 'START' | 'COMPLETE', minutes: number, extra: Partial<StoredAction> = {}): StoredAction => {
  serial++;
  return { id: `c-${serial}`, rideId: RIDE, position: serial, type, at: at(minutes), state: 'pending', ...extra };
};
const viewOf = (passengers: ManifestPassenger[], actions: StoredAction[], ride: Partial<RunRide> = {}, extra: Partial<Snapshot> = {}) => {
  const view = runView({ snapshot: snapshot(passengers, ride, extra), actions, completion: null });
  if (!view) throw new Error('no view');
  return view;
};
const arrive = (stopSeq: number, minutes: number) => event({ type: 'ARRIVED_AT_STOP', stopSeq }, minutes);
const depart = (stopSeq: number, minutes: number) => event({ type: 'DEPARTED_STOP', stopSeq }, minutes);
const board = (bookingId: string, minutes: number) => event({ type: 'BOARDED', bookingId, method: 'PIN' }, minutes);

it('knows nothing before the trip was read once', () => {
  expect(runView({ snapshot: null, actions: [], completion: null })).toBeNull();
});

it('runs a whole trip from the phone alone', () => {
  const riders = [rider('a', 1, 4), rider('b', 3, 4)];
  const actions: StoredAction[] = [];
  const view = () => viewOf(riders, actions, { status: 'PUBLISHED' });
  expect(view().phase).toBe('ahead');
  actions.push(command('READY', -20));
  expect(view()).toMatchObject({ phase: 'driving', status: 'READY_TO_DEPART', next: { seq: 1 } });
  actions.push(arrive(1, -5));
  expect(view()).toMatchObject({ phase: 'atStop', current: { seq: 1, waitsUntil: Date.parse(at(3)) } });
  actions.push(board('a', -2), event({ type: 'CASH_COLLECTED', bookingId: 'a', amountMinor: 4500 }, -2), command('START', 0));
  // Nobody gets on or off at the second stop.
  expect(view()).toMatchObject({ phase: 'driving', status: 'IN_PROGRESS', next: { seq: 3 }, onBoard: 1, expected: 2 });
  actions.push(arrive(3, 24));
  expect(missingAt(view(), 3).map((p) => p.bookingId)).toEqual(['b']);
  actions.push(event({ type: 'NO_SHOW', bookingId: 'b' }, 29), depart(3, 29), arrive(4, 41));
  expect(view()).toMatchObject({ phase: 'atStop', current: { seq: 4 } });
  expect(openPassengers(view())).toEqual([]);
  actions.push(event({ type: 'DROPPED_OFF', bookingId: 'a' }, 42), command('COMPLETE', 42));
  expect(view()).toMatchObject({ phase: 'finished', completing: true, onBoard: 0 });
});

it('waits as long as staff have decided, also without a network', () => {
  const longer = viewOf([rider('a', 1, 4)], [arrive(1, -5)], {}, { waitMinutes: 6 });
  expect(longer).toMatchObject({ waitMinutes: 6, current: { waitsUntil: Date.parse(at(6)) } });
});

it('shows a refused action as not done', () => {
  const refused = { ...board('a', 1), state: 'rejected' as const, code: 'CODE_INVALID' };
  expect(viewOf([rider('a', 1, 4)], [refused]).passengers[0].status).toBe('CONFIRMED');
});

it('goes back to the stop when the start is refused at once, but not when the driver has gone on', () => {
  const refused = command('START', 0, { state: 'rejected', code: 'BOOKINGS_UNRESOLVED' });
  const arrived = arrive(1, -5);
  expect(viewOf([], [arrived, refused])).toMatchObject({ phase: 'atStop', current: { seq: 1 } });
  expect(viewOf([], [arrived, refused, arrive(2, 10)])).toMatchObject({ status: 'IN_PROGRESS', current: { seq: 2 } });
});

it('carries riders who were missed to the next stops', () => {
  const view = viewOf([rider('late', 1, 3), rider('b', 2, 3), rider('sleeper', 1, 2, { status: 'BOARDED' })], [arrive(1, 0), depart(1, 1), arrive(2, 10)], { status: 'IN_PROGRESS' });
  expect(gettingOnAt(view, 2).map((p) => p.bookingId)).toEqual(['late', 'b']);
  expect(gettingOffAt(view, 3).map((p) => p.bookingId)).toEqual(['sleeper']);
  expect(gettingOffAt(view, 2).map((p) => p.bookingId)).toEqual(['sleeper']);
  // Waited for at the first stop until minute 3, at the second until 13.
  expect(noShowFrom(view, view.passengers[0])).toBe(Date.parse(at(3)));
  expect(noShowFrom(view, view.passengers[1])).toBe(Date.parse(at(13)));
});

it('keeps a trip open while cash is not recorded, and takes the last word about it', () => {
  const riders = [rider('a', 1, 4, { status: 'BOARDED' })];
  expect(openPassengers(viewOf(riders, []))).toHaveLength(1);
  const view = viewOf(riders, [event({ type: 'CASH_COLLECTED', bookingId: 'a', amountMinor: 4500 }, 1), event({ type: 'CASH_NOT_COLLECTED', bookingId: 'a' }, 2)]);
  expect(view.passengers[0].cashCollectionStatus).toBe('NOT_COLLECTED');
  expect(openPassengers(view)).toEqual([]);
});

it('believes the server that a trip is over', () => {
  expect(viewOf([], [arrive(1, 0)], { status: 'CANCELLED' })).toMatchObject({ phase: 'over', status: 'CANCELLED' });
});

it('puts the refusals of one rider together, with the first cause', () => {
  const no = (action: StoredAction, code: string): StoredAction => ({ ...action, state: 'rejected', code });
  const problems = problemsOf([
    no(board('a', 1), 'CODE_INVALID'),
    no(event({ type: 'CASH_COLLECTED', bookingId: 'a', amountMinor: 1 }, 2), 'INVALID_STATE'),
    no(command('START', 3), 'INVALID_STATE'),
    board('b', 4),
  ]);
  expect(problems.map((p) => [p.cause.code, p.ids.length])).toEqual([['INVALID_STATE', 1], ['CODE_INVALID', 2]]);
});

it('shows the seats that are free from the next stop to the end', () => {
  const stop = (seq: number, departedAt?: string) => ({ ...viewOf([], []).stops[0], seq, pickup: seq < 4, departedAt });
  const open = (taken: number[], departed = 0, enRouteBookingEnabled = true) => {
    const { ride } = viewOf([], []);
    const segments = taken.map((seatsReserved, i) => ({ seq: i + 1, startSeq: i + 1, endSeq: i + 2, capacitySeats: 4, seatsReserved }));
    return openAt({ ride: { ...ride, segments, enRouteBookingEnabled }, stops: [1, 2, 3, 4].map((seq) => stop(seq, seq <= departed ? at(0) : undefined)) });
  };
  expect(open([2, 3, 3])).toEqual({ seq: 1, seats: 1 });
  // Full at first: from the third stop.
  expect(open([4, 4, 2])).toEqual({ seq: 3, seats: 2 });
  // Full later: at least for the first part.
  expect(open([1, 4, 4])).toEqual({ seq: 1, seats: 3 });
  expect(open([1, 4, 4], 1)).toBeNull();
  expect(open([4, 4, 4])).toBeNull();
  expect(open([0, 0, 0], 0, false)).toBeNull();
});
