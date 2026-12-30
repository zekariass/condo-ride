import type { TimelineRide } from '@/api/booking-types';
import { en } from '@/i18n/en';

import { departureNote, isNear, nearestFirst, peakPill } from '../home-route';

const NOW = new Date('2026-12-30T05:00:00Z');
const PREFS = { language: 'en', clock: 'international', calendar: 'gregorian' } as const;
const ride = (rideId: string, at: string, extra: object = {}) =>
  ({ rideId, pickup: { at, location: { lat: 9.02, lng: 38.87 } }, departureCommitment: 'GUARANTEED', ...extra }) as TimelineRide;
const note = (one: TimelineRide) => departureNote(one, NOW, en, PREFS);

it('puts rides near the passenger first, then the soonest', () => {
  const far = ride('far', '2026-12-30T05:05:00Z', { pickup: { at: '2026-12-30T05:05:00Z', location: { lat: 9.01, lng: 38.76 } } });
  const rides = [ride('late', '2026-12-30T07:00:00Z'), far, ride('soon', '2026-12-30T05:30:00Z')];
  const me = { lat: 9.021, lng: 38.872 };
  expect(nearestFirst(rides, me).map((one) => one.rideId)).toEqual(['soon', 'late', 'far']);
  expect(nearestFirst(rides, null).map((one) => one.rideId)).toEqual(['far', 'soon', 'late']);
  expect(isNear(far, me)).toBe(false);
  expect(isNear(far, null)).toBe(false);
});

it('says how far away a ride is, how soon it leaves, or its day', () => {
  const away = (waitingTimeMinutes: number) => ride('way', '2026-12-30T05:06:00Z', { enRoute: { waitingTimeMinutes } });
  expect(note(away(6))).toEqual({ label: 'On the way · 6 min away', tone: 'teal', icon: 'live' });
  expect(note(away(0)).label).toBe(en.join.awayNow);
  expect(note(ride('soon', '2026-12-30T05:39:10Z'))).toEqual({ label: 'Departs in 40 min', tone: 'amber', icon: 'clock' });
  expect(note(ride('now', '2026-12-30T05:00:00Z')).label).toBe('Departs in 1 min');
  expect(note(ride('later', '2026-12-30T09:00:00Z'))).toEqual({ label: 'Today', tone: 'gray', icon: 'calendar' });
  expect(note(ride('tomorrow', '2026-12-31T05:00:00Z')).label).toBe('Tomorrow');
});

it('never hides that a ride leaves only with enough riders', () => {
  expect(note(ride('maybe', '2026-12-31T05:00:00Z', { departureCommitment: 'CONDITIONAL' }))).toMatchObject({ label: 'Tomorrow · only with enough riders', tone: 'amber' });
});

it('says the peak hours of today over the map, not those of tomorrow', () => {
  const pill = (start: string, end: string) => peakPill({ start, end }, NOW, en, PREFS);
  expect(pill('2026-12-30T04:00:00Z', '2026-12-30T06:00:00Z')).toBe('Peak hours · until 09:00');
  expect(pill('2026-12-30T13:30:00Z', '2026-12-30T16:00:00Z')).toContain('16:30');
  expect(pill('2026-12-31T04:00:00Z', '2026-12-31T06:00:00Z')).toBeNull();
});
