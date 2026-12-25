/**
 * Asking to join a ride on its way (product requirements §10.7, §13.2). It is a request until the driver accepts, and
 * the only one this passenger can make for the ride, whatever becomes of it.
 */
import type { Booking, RideDetails } from '@/api/booking-types';

export type JoinState = 'waiting' | 'rejected' | 'expired' | 'withdrawn' | null;

/** Null: not a request, or one that was accepted. */
export function joinState(booking: Pick<Booking, 'status' | 'participationType' | 'cancelledBy'>): JoinState {
  if (booking.status === 'PENDING_DRIVER_APPROVAL') return 'waiting';
  if (booking.participationType !== 'EN_ROUTE') return null;
  if (booking.status === 'REJECTED') return 'rejected';
  if (booking.status === 'EXPIRED') return 'expired';
  // Once accepted on a started ride the passenger cannot cancel any more, so this was still a request.
  return booking.status === 'CANCELLED' && booking.cancelledBy === 'PASSENGER' ? 'withdrawn' : null;
}

/** The ride has left: a seat on it can only be asked for. */
export const isOnTheWay = (ride: Pick<RideDetails, 'status' | 'needsDriverApproval'>) => ride.status === 'IN_PROGRESS' || ride.needsDriverApproval;
