import { ApiError, NETWORK_ERROR } from '@/api/client';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { bookingRefusal, bookingStatus, cancelledText, notBookableText, ratingText } from '../texts';

const refused = (code: string, status = 409) => new ApiError({ status, code });

it('explains a cancelled ride in words, never with the code or the passenger’s own reason', () => {
  const texts = [
    cancelledText({ cancelledBy: 'PASSENGER', cancelReason: 'Plans changed' }, en),
    cancelledText({ cancelledBy: 'DRIVER', cancelReason: 'DRIVER_CANCELLED' }, en),
    cancelledText({ cancelledBy: 'SYSTEM', cancelReason: 'RIDE_CANCELLED' }, en),
    cancelledText({ cancelledBy: 'STAFF' }, en),
  ];
  expect(new Set(texts).size).toBe(4);
  expect(texts.join()).not.toMatch(/_CANCELLED|Plans/);
});

it('says where to go after a refusal, also of the quote', () => {
  const help = (code: string) => bookingRefusal(refused(code), false, en).help;
  expect(help('DUPLICATE_ACTIVE_BOOKING')).toBe('booking');
  expect(help('OVERLAPPING_BOOKING')).toBe('booking');
  expect(help('SEATS_UNAVAILABLE')).toBe('rides');
  expect(help('FARE_NOT_AVAILABLE')).toBe('rides');
  expect(help('QUOTE_EXPIRED')).toBe('retry');
  expect(bookingRefusal(refused('RATE_LIMITED', 429), false, en).help).toBe('retry');
});

it('tells a request that never left from one without an answer', () => {
  const offline = refused(NETWORK_ERROR, 0);
  expect(bookingRefusal(offline, false, en).title).not.toBe(en.riding.unknownTitle);
  expect(bookingRefusal(offline, true, en).title).toBe(en.riding.unknownTitle);
});

it('speaks of a request, not of a booking, when the ride has left', () => {
  const offline = refused(NETWORK_ERROR, 0);
  const said = [
    bookingRefusal(offline, false, en, true),
    bookingRefusal(offline, true, en, true),
    bookingRefusal(refused('PICKUP_NOT_REACHABLE'), true, en, true),
    bookingRefusal(refused('SOMETHING_NEW'), true, en, true),
  ];
  expect(said.map(({ title, body }) => `${title} ${body}`).join(' ')).not.toMatch(/book/i);
  expect(bookingRefusal(refused('PICKUP_NOT_REACHABLE'), true, en, true).help).toBe('rides');
  expect(bookingRefusal(refused('JOIN_REQUEST_CLOSED'), true, en, true)).toMatchObject({ help: 'booking', title: en.join.askedTitle });
});

it('explains a ride that did not run', () => {
  expect(cancelledText({ cancelledBy: 'SYSTEM', cancelReason: 'RIDE_NOT_OPERATED' }, en)).toBe(en.follow.notRunTitle);
});

it('names what became of a request', () => {
  const label = (status: 'EXPIRED' | 'CANCELLED', participationType: 'ADVANCE' | 'EN_ROUTE') => bookingStatus({ status, participationType, cancelledBy: 'PASSENGER' }, en).label;
  expect(label('CANCELLED', 'EN_ROUTE')).toBe(en.join.withdrawnPill);
  expect(label('CANCELLED', 'ADVANCE')).toBe(en.trips.statusCancelled);
  expect(label('EXPIRED', 'EN_ROUTE')).toBe(en.join.expiredPill);
});

it('never tells a passenger why a driver takes no bookings', () => {
  for (const [m, debt] of [[en, /cash|commission|owe|pa(y|id)|debt/i], [am, /ገንዘብ|ኮሚሽን|ክፍያ|ዕዳ/]] as const) {
    const before = notBookableText('CASH_NOT_AVAILABLE', m);
    const { title, body, help } = bookingRefusal(new ApiError({ status: 409, code: 'CASH_NOT_AVAILABLE', detail: 'commission owed' }), true, m);
    expect({ title, body }).toEqual(before);
    expect(help).toBe('rides');
    expect(`${title} ${body}`).not.toMatch(debt);
  }
});

it('offers the stop when the driver can no longer come to the block', () => {
  expect(bookingRefusal(refused('BLOCK_PICKUP_NOT_AVAILABLE'), false, en)).toMatchObject({ help: 'stop', title: en.riding.noBlockTitle, body: en.riding.noBlockBody });
});

it('says a rating with the number of ratings, and without it for an older server', () => {
  expect(ratingText(4.8, 23, en)).toBe('Rating 4.8 of 5, from 23 ratings');
  expect(ratingText(5, undefined, en)).toBe('Rating 5.0 of 5');
  expect(ratingText(4.8, 23, am)).toMatch(/4\.8.*23/);
});
