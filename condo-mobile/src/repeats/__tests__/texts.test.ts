import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Repeat } from '@/api/repeat-types';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';
import type { DisplayPrefs } from '@/lib/format';

import { released } from '../days';
import { bookLabel, cardLine, changeProblem, goOnLabel, lastDayOf, offeredDay, releasedText, repeatedDay, startProblem, stayingTexts, stoppedText, untilText, whenText } from '../texts';
import { day, etb, repeat } from './support';

jest.mock('expo-sqlite/kv-store', () => ({ __esModule: true, default: {} }));

const english: DisplayPrefs = { language: 'en', clock: 'international', calendar: 'gregorian' };
const amharic: DisplayPrefs = { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' };
const error = (code: string, status = 409) => new ApiError({ status, code });
const proposal = (departureTime: string, pickupTime: string, minor: number) => ({ departureTime, pickupTime, dropoffTime: '08:00', payablePerDay: etb(minor) });

it('says on the button how many days are booked', () => {
  expect([0, 1, 8].map((count) => bookLabel(count, en))).toEqual([en.repeat.title, en.repeat.bookOne, 'Book 8 days']);
  expect(bookLabel(8, am)).toContain('8');
});

it('shows when they get on, on their clock and calendar', () => {
  expect(whenText(repeat(), en, english)).toBe('Mon–Fri · 07:30');
  expect(whenText(repeat(), am, amharic)).toContain('ጠዋት 1:30');
  expect(whenText(repeat({ proposal: proposal('07:05', '07:15', 4500) }), en, english)).toBe('Mon–Fri');
  expect(untilText(null, en, english)).toBe(en.repeat.untilStopped);
  expect(untilText('2026-12-28', en, english)).toContain('28 Dec 2026');
  expect(untilText('2026-12-28', am, amharic)).toContain('2019');
});

it('says what agreeing means', () => {
  const label = (now: ReturnType<typeof proposal> | null) => goOnLabel(repeat({ proposal: now }), en, english);
  expect(label(null)).toBe(en.repeat.goOn);
  // The time where they get on, although the time of the route is what is agreed to.
  expect(label(proposal('07:05', '07:15', 4500))).toContain('07:15');
  expect(label(proposal('07:20', '07:30', 5000))).toMatch(/50/);
  expect(label(proposal('07:05', '07:15', 5000))).toMatch(/07:15.*50/);
});

it('has other words for a day booked by hand than for one that is late', () => {
  const booked = (more: object) => day('2026-12-28', 'BOOKED', more);
  const texts = (more: object) => stayingTexts(released([booked(more)]), en, english);
  expect(texts({ freeToCancel: true })).toEqual([]);
  expect(texts({ freeToCancel: false })[0].body).toBe(en.repeat.lateOne);
  expect(texts({ freeToCancel: true, byHand: true })[0].body).toBe(en.repeat.ownOne);
  expect(releasedText(released([booked({ freeToCancel: false })]), en)).toBeNull();
  expect(releasedText(released([booked({ freeToCancel: true })]), en)).toBe(en.repeat.cancelsOne);
});

it('explains a day without a seat', () => {
  expect(offeredDay(day('2026-12-28', 'MISSED', { reason: 'FULL' }), '07:30', en)).toEqual({ label: en.repeat.full, tone: 'amber', detail: '07:30' });
  expect(repeatedDay(day('2026-12-28', 'MISSED', { reason: 'OTHER_TIME' }), en).detail).toBe(en.repeat.otherTime);
  expect(repeatedDay(day('2026-12-28', 'MISSED', { reason: 'CASH_NOT_AVAILABLE' }), en).detail).toBe(en.repeat.noCash);
  expect(repeatedDay(day('2026-12-28', 'MISSED', { reason: 'LATER' as never }), en).detail).toBe(en.repeat.notAvailable);
});

const STOPPED: [Partial<Repeat>, string][] = [
  [{ status: 'PAUSED', pauseReason: 'PASSENGER' }, en.repeat.pausedYou],
  [{ status: 'PAUSED', pauseReason: 'NO_SHOWS' }, en.repeat.noShows],
  [{ status: 'PAUSED', pauseReason: 'TIME_CHANGED' }, en.repeat.timeChanged],
  [{ status: 'PAUSED', pauseReason: 'FARE_CHANGED' }, en.repeat.fareChanged],
  [{ status: 'ENDED', endReason: 'PASSENGER' }, en.repeat.endedYou],
  [{ status: 'ENDED', endReason: 'DRIVER' }, en.repeat.endedDriver],
  [{ status: 'ENDED', endReason: 'EXPIRED' }, en.repeat.endedOver],
];
it.each(STOPPED)('%j has its own reason', (more, title) => {
  expect(stoppedText(repeat(more), en)?.title).toBe(title);
  expect(stoppedText(repeat(more), en)?.body).not.toContain(en.repeat.stay);
  // And says that a seat already booked is still theirs.
  expect(stoppedText(repeat({ ...more, days: [day('2026-12-28', 'BOOKED')] }), en)?.body).toContain(en.repeat.stay);
});
it('has no reason while it runs', () => expect(stoppedText(repeat(), en)).toBeNull());

it('shows the next day in My rides, or what needs a look', () => {
  expect(cardLine(repeat({ days: [day('2026-12-28', 'SKIPPED'), day('2026-12-29', 'BOOKED')] }), en, english)).toEqual({ text: expect.stringContaining('29 Dec'), attention: false });
  expect(cardLine(repeat(), en, english).text).toBe(en.repeat.nextNone);
  expect(cardLine(repeat({ status: 'PAUSED', pauseReason: 'TIME_CHANGED' }), en, english)).toEqual({ text: en.repeat.lookTime, attention: true });
  expect(cardLine(repeat({ status: 'PAUSED', pauseReason: 'PASSENGER' }), en, english).attention).toBe(false);
});

it('explains a change that was not made', () => {
  expect(changeProblem(error('PRECONDITION_FAILED', 412), 'change', en)).toBe(en.repeat.changedElsewhere);
  expect(changeProblem(error('QUOTE_CHANGED'), 'change', en)).toBe(en.repeat.changedAgain);
  expect(changeProblem(error('INVALID_STATE'), 'skip', en)).toBe(en.repeat.skipLate);
  expect(changeProblem(error('INVALID_STATE'), 'change', en)).not.toBe(en.repeat.skipLate);
  expect(changeProblem(error(NETWORK_ERROR, 0), 'change', en)).toBe(en.repeat.offline);
  expect(changeProblem(error('INTERNAL_ERROR', 500), 'change', en)).toBe(en.repeat.unknown);
});

it('says that it may have started only when it was sent', () => {
  expect(startProblem(error(NETWORK_ERROR, 0), true, en)).toMatchObject({ title: en.repeat.unknownTitle, help: 'retry' });
  expect(startProblem(error(NETWORK_ERROR, 0), false, en)).toMatchObject({ title: en.trips.offlineTitle, help: 'retry' });
  expect(startProblem(error('INVALID_STATE'), true, en)).toMatchObject({ title: en.repeat.noSchedule, help: 'rides' });
  expect(startProblem(error('RIDE_NOT_BOOKABLE'), false, en).help).toBe('rides');
});

test('the last day is the earlier one of the passenger and the driver', () => {
  expect(lastDayOf({ validUntil: null, scheduleValidUntil: undefined })).toBeNull();
  expect(lastDayOf({ validUntil: null, scheduleValidUntil: '2027-01-04' })).toBe('2027-01-04');
  expect(lastDayOf({ validUntil: '2026-12-31', scheduleValidUntil: '2027-01-04' })).toBe('2026-12-31');
  expect(lastDayOf({ validUntil: '2027-02-01', scheduleValidUntil: '2027-01-04' })).toBe('2027-01-04');
});
