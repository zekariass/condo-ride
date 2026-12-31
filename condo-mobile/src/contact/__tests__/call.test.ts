import type { Contact } from '@/api/contacts';

import { callOf } from '../call';

const at = (time: string) => `2026-12-28T${time}:00Z`;
const now = (time: string) => Date.parse(at(time));
const contact = (more: Partial<Contact> = {}): Contact => ({ bookingId: 'b', rideId: 'r', role: 'DRIVER', firstName: 'Abebe', canWrite: true, callFrom: at('04:00'), unread: 0, ...more });

it('says from when they can call', () => {
  expect(callOf(contact(), null, now('03:30'))).toEqual({ from: at('04:00') });
});

it('calls while the server gives the number', () => {
  expect(callOf(contact({ phone: '+251911' }), null, now('04:10'))).toEqual({ phone: '+251911' });
  expect(callOf(contact({ phone: '+251911', openUntil: at('06:00') }), null, now('05:59'))).toEqual({ phone: '+251911' });
});

it('forgets a number the server has not been asked about again', () => {
  expect(callOf(contact({ phone: '+251911', openUntil: at('06:00') }), null, now('06:00'))).toBeNull();
  expect(callOf(contact({ phone: '+251911' }), null, now('16:00'))).toBeNull();
});

it('offers nothing once it is over', () => {
  expect(callOf(contact({ canWrite: false }), '+251911', now('08:00'))).toBeNull();
  // Before the answer with the number is there: neither a time that has passed nor a guess.
  expect(callOf(contact(), null, now('04:01'))).toBeNull();
});

it('uses the number on this phone when the server cannot be asked', () => {
  expect(callOf(undefined, '+251911', now('04:10'))).toEqual({ phone: '+251911' });
  expect(callOf(undefined, null, now('04:10'))).toBeNull();
});
