/** The map of a trip as the driver sees it (Figma D05, D06): what is behind, where they are, and the stop that comes next. */
import { useRoutes } from '@/api/rides';
import type { MapPicture } from '@/components/map/map-screen';
import { pictureOf } from '@/components/map/map-screen';
import { ADDIS, between, distanceM, lengthM, viewAround, type Spot } from '@/map/geo';
import { tripPicture } from '@/map/trip';
import { usePosition } from '@/running/hooks';
import type { RunStop, RunView } from '@/running/view';

export interface RunMap {
  picture: MapPicture;
  /** Along the route to the stop; null when the phone does not know where it is. */
  metres: number | null;
}

export function useRunMap(view: RunView, stop: RunStop | undefined): RunMap {
  const position = usePosition();
  const route = useRoutes().data?.find(({ id }) => id === view.ride.route.id);
  const line = route?.geometry?.coordinates;
  const places = view.stops.flatMap(({ seq, placeId, location, departedAt }) => {
    const spot: Spot | undefined = location ?? route?.locations.find((one) => one.placeId === placeId)?.place.location;
    return spot ? [{ id: String(seq), lat: spot.lat, lng: spot.lng, behind: !!departedAt }] : [];
  });
  const to = places.find(({ id }) => id === String(view.last.seq));
  const target = places.find(({ id }) => id === String(stop?.seq));
  // Without a connection since the start nothing is known about the places: the town, and the trip goes on.
  if (!to || !target) return { picture: { box: viewAround(position ?? ADDIS, []), focus: 'town', stops: [], cars: [], me: position }, metres: null };
  const last = target.id === to.id;
  const homes = view.passengers.flatMap(({ bookingId, blockPickup, status, pickupSeq }) =>
    blockPickup && status === 'CONFIRMED' && String(pickupSeq) === target.id ? [{ id: bookingId, label: blockPickup.label, ...blockPickup.location }] : [],
  );
  const trip = tripPicture({ line, stops: places, from: target, to, vehicle: position, homes, see: last && position ? 'rest' : 'meet' });
  return {
    picture: pictureOf(trip, { from: { mark: 'next' } }),
    metres: position ? Math.max(distanceM(position, target), lengthM(between(position, target, line))) : null,
  };
}
