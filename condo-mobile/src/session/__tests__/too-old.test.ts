import type { Booking } from '@/api/booking-types';
import type { DriverRide } from '@/api/ride-types';

import { useUpcomingBookings } from '@/api/bookings';
import { useUpcomingRides } from '@/api/rides';
import { runningRide } from '@/running/runs';

import { useSession } from '../session';
import { needsApp, useNeedsApp } from '../too-old';

jest.mock('expo-constants', () => ({ __esModule: true, default: { expoConfig: { version: '0.1.0' } } }));
jest.mock('@/running/runs', () => ({ runningRide: jest.fn() }));
jest.mock('@/api/bookings', () => ({ useUpcomingBookings: jest.fn() }));
jest.mock('@/api/rides', () => ({ useUpcomingRides: jest.fn() }));
jest.mock('@/trips/hooks', () => ({ useNow: () => new Date('2027-01-04T05:00:00Z') }));
jest.mock('../session', () => ({ useSession: jest.fn() }));

const now = new Date('2027-01-04T05:00:00Z');
const at = (minutes: number) => new Date(now.getTime() + minutes * 60_000).toISOString();
const booking = (status: string, ride: string, minutes: number) => ({ status, ride: { status: ride, departureAt: at(minutes) } }) as Pick<Booking, 'status' | 'ride'>;
const trip = (status: string, minutes: number) => ({ status, departureAt: at(minutes) }) as Pick<DriverRide, 'status' | 'departureAt'>;

it('leaves the app to whoever is on a trip or about to be', () => {
  expect(needsApp([booking('BOARDED', 'IN_PROGRESS', -20)], [], now)).toBe(true);
  expect(needsApp([booking('CONFIRMED', 'PUBLISHED', 40)], [], now)).toBe(true);
  expect(needsApp([booking('PENDING_DRIVER_APPROVAL', 'IN_PROGRESS', -5)], [], now)).toBe(true);
  expect(needsApp([], [trip('IN_PROGRESS', -20)], now)).toBe(true);
  expect(needsApp([], [trip('PUBLISHED', 40)], now)).toBe(true);
});

it('asks everybody else for the update', () => {
  expect(needsApp([], [], now)).toBe(false);
  expect(needsApp([booking('CONFIRMED', 'PUBLISHED', 600)], [trip('PUBLISHED', 600)], now)).toBe(false);
});

describe('what is known of the trips', () => {
  const useAsDriver = (rides: { data?: unknown[]; isPending: boolean }, running: string | null) => {
    jest.mocked(useSession).mockReturnValue({ session: { status: 'signedIn' }, canDrive: true } as never);
    jest.mocked(useUpcomingBookings).mockReturnValue({ query: { isPending: false }, bookings: [], saved: false } as never);
    jest.mocked(useUpcomingRides).mockReturnValue(rides as never);
    jest.mocked(runningRide).mockReturnValue(running);
    return useNeedsApp();
  };

  it('believes the phone about a running trip only until the server says', () => {
    expect(useAsDriver({ isPending: true }, 'ride')).toBe(true);
    expect(useAsDriver({ isPending: false }, 'ride')).toBe(true);
    expect(useAsDriver({ data: [], isPending: false }, 'ride')).toBe(false);
  });

  it('waits for the answer when the phone remembers no trip', () => {
    expect(useAsDriver({ isPending: true }, null)).toBeNull();
    expect(useAsDriver({ isPending: false }, null)).toBe(false);
  });
});
