import type { Booking, OnlinePayment } from '@/api/booking-types';

import { isOver, isUnderWay, methodFor, payState } from '../paying';

describe('how to pay', () => {
  it('is online unless cash was chosen', () => {
    expect(methodFor(['CASH', 'GATEWAY'], null)).toBe('GATEWAY');
    expect(methodFor(['CASH', 'GATEWAY'], 'CASH')).toBe('CASH');
  });

  it('follows what the ride takes by now', () => {
    expect(methodFor(['GATEWAY'], 'CASH')).toBe('GATEWAY');
    expect(methodFor(['CASH'], 'GATEWAY')).toBe('CASH');
    expect(methodFor([], 'CASH')).toBeNull();
  });
});

describe('a seat to be paid for', () => {
  const state = (booking: Partial<Booking>) => payState({ status: 'EXPIRED', paymentMethod: 'GATEWAY', paymentStatus: 'FAILED', ...booking } as Booking);

  it('is open while it is held', () => expect(state({ status: 'HELD', paymentStatus: 'PENDING' })).toBe('open'));

  it('was not paid, or the money came too late', () => {
    expect(state({})).toBe('notPaid');
    expect(state({ refund: { amount: { amountMinor: 4500, currency: 'ETB' }, sent: false } })).toBe('tooLate');
  });

  it('is something else when the driver never answered, or it was booked or cancelled', () => {
    expect(state({ paymentStatus: 'PENDING' })).toBeNull();
    expect(state({ paymentMethod: 'CASH', paymentStatus: 'NOT_REQUIRED' })).toBeNull();
    expect(state({ status: 'CONFIRMED', paymentStatus: 'PAID' })).toBeNull();
    expect(state({ status: 'CANCELLED', paymentStatus: 'PENDING' })).toBeNull();
  });
});

it('knows when another payment has to be started', () => {
  const states = (test: (payment: OnlinePayment) => boolean) =>
    (['CREATED', 'PENDING', 'UNDER_REVIEW', 'SUCCEEDED', 'FAILED', 'EXPIRED', 'CANCELLED'] as const).filter((status) => test({ status } as OnlinePayment));
  expect(states(isOver)).toEqual(['FAILED', 'EXPIRED', 'CANCELLED']);
  expect(states(isUnderWay)).toEqual(['CREATED', 'PENDING', 'UNDER_REVIEW']);
  expect(isOver(undefined)).toBe(false);
});
