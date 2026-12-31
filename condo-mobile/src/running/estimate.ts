/** What the booked seats of a trip bring the driver: their fares less the fee, in the share the server works out for this trip. */
import { useEstimate } from '@/api/rides';
import type { DriverRide } from '@/api/ride-types';
import type { ManifestPassenger } from '@/api/run-types';
import type { Money } from '@/lib/format';

/** In whole birr: it is an estimate. */
export function bookedNet(passengers: (Pick<ManifestPassenger, 'status' | 'payable'> & Partial<Pick<ManifestPassenger, 'pickupSurcharge'>>)[], full: { passengerFares: Money; driverNet: Money }): Money {
  const expected = passengers.filter((p) => p.status !== 'NO_SHOW');
  // For coming to the block: theirs without a fee. A list kept from an older version has none.
  const surcharges = expected.reduce((sum, p) => sum + (p.pickupSurcharge?.amountMinor ?? 0), 0);
  const fares = expected.reduce((sum, p) => sum + p.payable.amountMinor, -surcharges);
  const share = full.passengerFares.amountMinor > 0 ? full.driverNet.amountMinor / full.passengerFares.amountMinor : 0;
  return { amountMinor: Math.round((fares * share + surcharges) / 100) * 100, currency: full.passengerFares.currency };
}

/** Null while one of the two is not known: a wrong number would be worse than none. */
export function useBookedNet(ride: Pick<DriverRide, 'departureAt' | 'routeVersionId' | 'seatsTotal' | 'vehicle'>, passengers: ManifestPassenger[] | undefined): Money | null {
  const { data } = useEstimate({ departureAt: ride.departureAt, routeVersionId: ride.routeVersionId, vehicleId: ride.vehicle.id, seatsOffered: ride.seatsTotal });
  return data && passengers ? bookedNet(passengers, data.fullOccupancy) : null;
}
