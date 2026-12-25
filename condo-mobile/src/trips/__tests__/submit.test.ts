import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DriverRide, Schedule } from '@/api/ride-types';

import type { TripRequest } from '../draft';
import { findRide, findSchedule, submitTrip, type Attempt, type Published, type SubmitPorts } from '../submit';

const ride = (departureAt: string): TripRequest => ({
  kind: 'ride',
  body: { vehicleId: 'car', routeVersionId: 'v1', departureAt, seatsOffered: 4, paymentMethods: ['CASH'] },
});
const FIRST = ride('2026-12-26T04:30:00.000Z');
const EDITED = ride('2026-12-26T05:00:00.000Z');
const offline = () => new ApiError({ status: 0, code: NETWORK_ERROR });

/** A server that honours keys; `lose` drops that many answers after the work is done. */
function server(lose = 0) {
  const byKey = new Map<string, Published>();
  const made: TripRequest[] = [];
  const events: string[] = [];
  let keys = 0;
  let toLose = lose;
  const ports: SubmitPorts = {
    newKey: () => `key-${++keys}`,
    remember: (attempt) => events.push(`remember ${attempt.key}`),
    async send({ key, request }: Attempt) {
      events.push(`send ${key}`);
      if (!byKey.has(key)) {
        made.push(request);
        byKey.set(key, { kind: 'ride', id: `ride-${made.length}` });
      }
      if (toLose-- > 0) throw offline();
      return byKey.get(key) as Published;
    },
    find: async (request) => (made.some((m) => JSON.stringify(m) === JSON.stringify(request)) ? { kind: 'ride', id: 'found' } : null),
  };
  return { ports, made, events };
}

describe('submitTrip', () => {
  it('writes the key down before the request leaves', async () => {
    const { ports, events } = server();
    expect(await submitTrip(FIRST, null, ports)).toEqual({ result: 'published', trip: { kind: 'ride', id: 'ride-1' } });
    expect(events).toEqual(['remember key-1', 'send key-1']);
  });

  it('repeats the same key after a lost answer and publishes once', async () => {
    const { ports, made } = server(1);
    const lost = await submitTrip(FIRST, null, ports);
    expect(lost).toMatchObject({ result: 'failed', attempt: { key: 'key-1' } });
    const again = await submitTrip(FIRST, lost.result === 'failed' ? lost.attempt : null, ports);
    expect(again).toEqual({ result: 'published', trip: { kind: 'ride', id: 'ride-1' } });
    expect(made).toHaveLength(1);
  });

  it('does not publish an edited trip when the first one had arrived', async () => {
    const { ports, made } = server(1);
    const lost = await submitTrip(FIRST, null, ports);
    const edited = await submitTrip(EDITED, lost.result === 'failed' ? lost.attempt : null, ports);
    expect(edited).toEqual({ result: 'earlier', trip: { kind: 'ride', id: 'found' } });
    expect(made).toHaveLength(1);
  });

  it('uses a new key for an edited trip when the first one never arrived', async () => {
    const { ports, made } = server();
    const outcome = await submitTrip(EDITED, { key: 'key-0', request: FIRST }, ports);
    expect(outcome.result).toBe('published');
    expect(made).toEqual([EDITED]);
  });

  it('sends nothing while it cannot look up the first one', async () => {
    const { ports, events } = server();
    const pending = { key: 'key-0', request: FIRST };
    const outcome = await submitTrip(EDITED, pending, { ...ports, find: () => Promise.reject(offline()) });
    expect(outcome).toMatchObject({ result: 'failed', attempt: pending });
    expect(events).toEqual([]);
  });

  it.each([
    [409, 'JOURNEY_CONFLICT', null],
    [403, 'DRIVER_NOT_ELIGIBLE', null],
    [409, 'REQUEST_IN_PROGRESS', 'key-1'],
    [503, 'SERVICE_UNAVAILABLE', 'key-1'],
  ])('after %i %s keeps key %s', async (status, code, key) => {
    const { ports } = server();
    const outcome = await submitTrip(FIRST, null, { ...ports, send: () => Promise.reject(new ApiError({ status, code })) });
    expect(outcome.result === 'failed' && (outcome.attempt?.key ?? null)).toBe(key);
  });
});

describe('finding what a request made', () => {
  const body = FIRST.kind === 'ride' ? FIRST.body : never();
  const made = { status: 'PUBLISHED', routeVersionId: 'v1', vehicle: { id: 'car' }, departureAt: '2026-12-26T04:30:00Z' } as DriverRide;

  it('matches the instant, not its spelling, and never a cancelled trip', () => {
    expect(findRide([made], body)).toBe(made);
    expect(findRide([{ ...made, status: 'CANCELLED' }], body)).toBeUndefined();
    expect(findRide([{ ...made, departureAt: '2026-12-26T05:30:00Z' }], body)).toBeUndefined();
  });

  it('matches a schedule by route, vehicle, time and days', () => {
    const schedule = { status: 'ACTIVE', routeVersionId: 'v1', vehicle: { id: 'car' }, departureTime: '07:30:00', daysOfWeek: [5, 1] } as Schedule;
    const wanted = { vehicleId: 'car', routeVersionId: 'v1', departureTime: '07:30', daysOfWeek: [1, 5], seatsOffered: 4, paymentMethods: ['CASH' as const] };
    expect(findSchedule([schedule], wanted)).toBe(schedule);
    expect(findSchedule([{ ...schedule, status: 'ENDED' }], wanted)).toBeUndefined();
    expect(findSchedule([schedule], { ...wanted, daysOfWeek: [1] })).toBeUndefined();
  });
});

function never(): never {
  throw new Error('unreachable');
}
