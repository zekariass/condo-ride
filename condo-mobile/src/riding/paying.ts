/**
 * Paying for a seat online (payments document §5). The seat is held while the passenger pays on the provider's page;
 * only the server knows whether the money arrived, so everything here follows from the booking it describes.
 */
import type { Booking, NewBooking, OnlinePayment } from '@/api/booking-types';

export type PaymentMethod = NewBooking['paymentMethod'];

/** What the passenger chose while the ride takes it, otherwise online, and cash only where nothing else is possible. */
export function methodFor(methods: readonly string[], chosen: PaymentMethod | null): PaymentMethod | null {
  if (chosen && methods.includes(chosen)) return chosen;
  if (methods.includes('GATEWAY')) return 'GATEWAY';
  return methods.includes('CASH') ? 'CASH' : null;
}

/** `open`: held until it is paid. `tooLate`: the money came when the seat was given up, and goes back. */
export type PayState = 'open' | 'notPaid' | 'tooLate' | null;

export function payState({ status, paymentMethod, paymentStatus, refund }: Pick<Booking, 'status' | 'paymentMethod' | 'paymentStatus' | 'refund'>): PayState {
  if (status === 'HELD') return 'open';
  // A request to join that the driver never answered expires too, and was never to be paid.
  if (status !== 'EXPIRED' || paymentMethod !== 'GATEWAY') return null;
  return refund ? 'tooLate' : paymentStatus === 'FAILED' ? 'notPaid' : null;
}

/** Another payment has to be started: this one will not bring the money any more. */
export const isOver = (payment: Pick<OnlinePayment, 'status'> | undefined): boolean => !!payment && ['FAILED', 'EXPIRED', 'CANCELLED'].includes(payment.status);

/** Worth asking about again. */
export const isUnderWay = (payment: Pick<OnlinePayment, 'status'> | undefined): boolean => !!payment && ['CREATED', 'PENDING', 'UNDER_REVIEW'].includes(payment.status);
