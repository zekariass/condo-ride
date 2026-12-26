import { bodyOf, changedTerms, chosenDays, comingDays, released, toBook } from '../days';
import { day, etb, preview, repeat } from './support';

// Monday to Thursday, then the Monday after.
const DAYS = [day('2026-12-28'), day('2026-12-29', 'MISSED', { reason: 'FULL' }), day('2026-12-30'), day('2026-12-31'), day('2027-01-04')];

describe('the days of the form', () => {
  const shown = preview({ days: DAYS });
  it('are all the days the driver drives until some are chosen', () => {
    expect(chosenDays(shown, { days: null, until: null })).toEqual([1, 2, 3, 4, 5]);
    expect(comingDays(shown, { days: null, until: null })).toEqual(DAYS);
  });
  it('leave out what the driver does not drive', () => expect(chosenDays(shown, { days: [1, 6], until: null })).toEqual([1]));
  it('end with the last day, which still counts', () => {
    expect(comingDays(shown, { days: [1, 4], until: '2026-12-31' }).map(({ date }) => date)).toEqual(['2026-12-28', '2026-12-31']);
  });
  it('count only those with a free seat', () => expect(toBook(DAYS)).toBe(4));
  it('send what was shown, and an end only when there is one', () => {
    const body = bodyOf(shown, { days: [1, 3], until: null });
    // The time at the first stop of the route, not the one where they get on.
    expect(body).toMatchObject({ daysOfWeek: 5, agreedDepartureTime: '07:20', agreedPayable: etb(4500), pickupPlaceId: 'p-1' });
    expect(body).not.toHaveProperty('validUntil');
    expect(bodyOf(shown, { days: null, until: '2027-01-31' })).toMatchObject({ daysOfWeek: 31, validUntil: '2027-01-31' });
  });
});

describe('the booked days a change concerns', () => {
  const days = [
    day('2026-12-28', 'BOOKED', { freeToCancel: false }),
    day('2026-12-29', 'BOOKED', { freeToCancel: true }),
    day('2026-12-30', 'BOOKED', { freeToCancel: true, byHand: true }),
    day('2026-12-31'),
    day('2027-01-04', 'BOOKED', { freeToCancel: true }),
  ];
  const dates = (change: ReturnType<typeof released>) => Object.values(change).map((list) => list.map(({ date }: { date: string }) => date));
  it('are cancelled when it is free, and stay when it is late or was booked by hand', () => {
    expect(dates(released(days))).toEqual([['2026-12-29', '2027-01-04'], ['2026-12-28'], ['2026-12-30']]);
  });
  it('are only those taken out or after the new end', () => {
    expect(dates(released(days, { daysOfWeek: 29, validUntil: null }))).toEqual([['2026-12-29'], [], []]);
    expect(dates(released(days, { daysOfWeek: 31, validUntil: '2026-12-31' }))).toEqual([['2027-01-04'], [], []]);
  });
});

it('knows whether the time, the price or both are new', () => {
  expect(changedTerms(repeat(), { departureTime: '07:20', payablePerDay: etb(4500) })).toBeNull();
  expect(changedTerms(repeat(), { departureTime: '07:05', payablePerDay: etb(4500) })).toEqual({ time: true, price: false });
  expect(changedTerms(repeat(), { departureTime: '07:05', payablePerDay: etb(5000) })).toEqual({ time: true, price: true });
});
