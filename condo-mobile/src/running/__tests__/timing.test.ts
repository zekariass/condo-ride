import type { JoinRequest } from '@/api/run-types';

import { learnServerTime, restoreClock, serverNow } from '../clock';
import { openRequests } from '../requests';
import { clockText, graceShare, readyFrom, secondsLeft, startFrom, usualWait, waitsUntil } from '../timing';
import { at, DEPARTURE } from './support';

describe('waiting for a rider', () => {
  it('starts at the arrival, but not before the planned departure', () => {
    expect(waitsUntil(at(-5), at(0), 3)).toBe(Date.parse(at(3)));
    expect(waitsUntil(at(4), at(0), 3)).toBe(Date.parse(at(7)));
    expect(waitsUntil(at(4), at(0), usualWait('MINIVAN'))).toBe(Date.parse(at(7)));
    expect(waitsUntil(at(4), at(0), usualWait('MINIBUS'))).toBe(Date.parse(at(9)));
  });

  it('fills the ring by the grace period and empties it', () => {
    const until = waitsUntil(at(0), at(0), 3);
    expect(graceShare(until, Date.parse(at(-10)), 3)).toBe(1);
    expect(graceShare(until, Date.parse(at(1.5)), 3)).toBe(0.5);
    expect(graceShare(until, Date.parse(at(20)), 3)).toBe(0);
  });

  it('lets the driver set off an hour and leave ten minutes before departure', () => {
    expect(readyFrom({ departureAt: at(0) })).toBe(DEPARTURE - 3_600_000);
    expect(startFrom({ departureAt: at(0) })).toBe(DEPARTURE - 600_000);
  });
});

describe('countdown', () => {
  it('counts whole seconds down to zero', () => {
    expect(secondsLeft(at(2), DEPARTURE)).toBe(120);
    expect(secondsLeft(at(0), DEPARTURE - 1)).toBe(1);
    expect(secondsLeft(at(0), DEPARTURE)).toBe(0);
    expect(secondsLeft(at(0), DEPARTURE + 5_000)).toBe(0);
    expect([102, 60, 9, 0].map(clockText)).toEqual(['1:42', '1:00', '0:09', '0:00']);
  });

  it("goes by the server's clock when this phone's is wrong", () => {
    jest.useFakeTimers({ now: DEPARTURE - 7 * 60_000 });
    learnServerTime(at(0));
    expect(secondsLeft(at(2), serverNow())).toBe(120);
    jest.advanceTimersByTime(30_000);
    expect(secondsLeft(at(2), serverNow())).toBe(90);
    learnServerTime('not a time');
    expect(secondsLeft(at(2), serverNow())).toBe(90);
    restoreClock(0);
    jest.useRealTimers();
  });

  it('shows open requests only, soonest pickup first', () => {
    const request = (bookingId: string, pickup: number, expires: number) => ({ bookingId, estimatedPickupAt: at(pickup), expiresAt: at(expires) }) as JoinRequest;
    const items = [request('far', 20, 2), request('near', 8, 1), request('over', 5, -1)];
    expect(openRequests(items, DEPARTURE).map((r) => r.bookingId)).toEqual(['near', 'far']);
    expect(openRequests(items, Date.parse(at(1))).map((r) => r.bookingId)).toEqual(['far']);
  });
});
