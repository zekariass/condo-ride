import type { Booking, TimelineRide } from '@/api/booking-types';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { departuresAhead, routeToOpen } from '../home-route';
import { joinState } from '../join';

const state = (status: Booking['status'], participationType: Booking['participationType'], cancelledBy?: Booking['cancelledBy']) =>
  joinState({ status, participationType, cancelledBy });

it('tells a request from a booking', () => {
  expect(state('PENDING_DRIVER_APPROVAL', 'EN_ROUTE')).toBe('waiting');
  expect(state('REJECTED', 'EN_ROUTE')).toBe('rejected');
  expect(state('EXPIRED', 'EN_ROUTE')).toBe('expired');
  expect(state('CANCELLED', 'EN_ROUTE', 'PASSENGER')).toBe('withdrawn');
  // Accepted, or never a request.
  expect(state('CONFIRMED', 'EN_ROUTE')).toBeNull();
  expect(state('CANCELLED', 'EN_ROUTE', 'DRIVER')).toBeNull();
  expect(state('CANCELLED', 'ADVANCE', 'PASSENGER')).toBeNull();
  expect(state('EXPIRED', 'ADVANCE')).toBeNull();
});

it('never calls a waiting request booked', () => {
  const { sent, waitingTitle, waitingBody, held, timeLeft, button, canClose, offline } = en.join;
  // "not a booking" is the one place for the word.
  expect([sent, waitingTitle, waitingBody.replace('not a booking', ''), held, timeLeft, button, canClose, offline].join(' ')).not.toMatch(/book/i);
  expect(en.join.note).toMatch(/Nothing is booked and you pay nothing until then/);
});

it('has the same placeholders in both languages', () => {
  const marks = (text: string) => [...new Set(text.match(/\{\w+\}/g) ?? [])].sort().join();
  for (const section of ['join', 'follow', 'rate'] as const) {
    for (const [key, text] of Object.entries(en[section])) expect([key, marks((am[section] as Record<string, string>)[key])]).toEqual([key, marks(text)]);
  }
});

it('opens Home on a route with departures', () => {
  expect(routeToOpen(['a', 'b', 'c'], [0, 0, 2])).toEqual({ routeId: 'c', waiting: false });
  expect(routeToOpen(['a', 'b'], [3, null])).toEqual({ routeId: 'a', waiting: false });
  // The first one may still turn out to have some.
  expect(routeToOpen(['a', 'b'], [null, 2])).toEqual({ waiting: true });
  expect(routeToOpen(['a', 'b'], [0, 0])).toEqual({ routeId: 'a', waiting: false });
  expect(routeToOpen(['a', 'b'], [0, 2], 'a')).toEqual({ routeId: 'a', waiting: false });
  expect(routeToOpen([], [])).toEqual({ routeId: undefined, waiting: false });
});

it('keeps a ride that has left only while it can be joined', () => {
  const rides = [
    { rideId: 'gone', departureAt: '2026-12-25T04:00:00Z' },
    { rideId: 'way', departureAt: '2026-12-25T04:10:00Z', onTheWay: true },
    { rideId: 'soon', departureAt: '2026-12-25T05:00:00Z' },
  ] as TimelineRide[];
  expect(departuresAhead(rides, Date.parse('2026-12-25T04:30:00Z')).map((one) => one.rideId)).toEqual(['way', 'soon']);
});
