import { ApiError, NETWORK_ERROR } from '@/api/client';
import { en } from '@/i18n/en';

import { bookingRefusal, cancelledText } from '../texts';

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
