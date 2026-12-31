/** What the map of one ride shows: the way ahead and behind, where the vehicle is, the walk to the stop, and what to look at. */
import { between, boxAround, distanceM, lengthM, onRoad, spotsOf, type Box, type Line, type Spot } from './geo';

/** Streets are not straight: a walk is about this much longer. */
const DETOUR = 1.3;
const METRES_PER_MINUTE = 80;
/** Closer than this they are at the stop, farther away nobody walks. */
const AT_STOP_M = 40;
const WALK_M = 2_500;
/** The map goes along when the vehicle has moved about this far, in degrees. */
const STEP = 0.004;

export interface TripStop extends Spot {
  id: string;
  behind?: boolean;
}

/** A block where somebody is collected instead of at `from`. */
export interface TripHome extends Spot {
  id: string;
  label: string;
}

export interface Trip {
  /** The whole route, if it is known. */
  line?: Line;
  stops: TripStop[];
  from: Spot;
  to: Spot;
  vehicle?: Spot | null;
  me?: Spot | null;
  homes?: TripHome[];
  /** `all` of the way, `meet`: the vehicle coming to `from`, `rest`: from the vehicle to `to`. */
  see: 'all' | 'meet' | 'rest';
}

export interface TripPicture {
  box: Box;
  focus: string;
  /** Not marked any more once the vehicle has left it. */
  from: Spot | null;
  to: Spot;
  line: Line;
  behind?: Line;
  stops: TripStop[];
  vehicle: { at: Spot; heading: number | null } | null;
  me: Spot | null;
  walk: Line | null;
  homes: TripHome[];
}

/** Minutes on foot, or null when that is not a walk. */
export function walkTo(me: Spot | null | undefined, stop: Spot): number | null {
  const metres = me ? distanceM(me, stop) : Infinity;
  return metres < AT_STOP_M || metres > WALK_M ? null : Math.ceil((metres * DETOUR) / METRES_PER_MINUTE);
}

export const kilometres = (line: Line): string => {
  const km = lengthM(line) / 1000;
  return km < 10 ? km.toFixed(1) : String(Math.round(km));
};

const same = (a: Spot, b: Spot) => distanceM(a, b) < 1;

export function tripPicture({ line, stops, from, to, vehicle, me, homes = [], see }: Trip): TripPicture {
  const car = vehicle ? onRoad(vehicle, line) : null;
  const start = car && see !== 'all' ? car.at : from;
  const ahead = between(start, to, line);
  const first = stops[0];
  const behind = car && see !== 'all' && first && stops.some((stop) => stop.behind) ? between(first, car.at, line) : undefined;
  const shown = see === 'rest' ? [] : homes;
  // Collected at the block, nobody walks to the stop.
  const walks = see !== 'rest' && shown.length === 0 && walkTo(me, from) !== null;
  const seen: Spot[] = {
    all: [...spotsOf(ahead), ...shown, ...(walks ? [me!] : [])],
    meet: [from, ...shown, ...(car ? spotsOf(between(car.at, from, line)) : [to]), ...(walks ? [me!] : [])],
    rest: [...spotsOf(ahead), start],
  }[see];
  const cell = car ? `${Math.round(car.at.lat / STEP)},${Math.round(car.at.lng / STEP)}` : '';
  return {
    box: boxAround(seen),
    focus: [see, from.lat, from.lng, to.lat, to.lng, cell, walks, ...shown.map((home) => home.id)].join(' '),
    from: see === 'rest' ? null : from,
    to,
    line: ahead,
    behind,
    // The ends have marks of their own.
    stops: stops.filter((stop) => !same(stop, to) && (see === 'rest' || !same(stop, from))),
    vehicle: car,
    me: see === 'rest' ? null : (me ?? null),
    walk: walks ? [[me!.lng, me!.lat], [from.lng, from.lat]] : null,
    homes: shown,
  };
}
