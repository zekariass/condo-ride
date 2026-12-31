/** Small geometry on the map of one city, where the earth is flat enough. Lines are `[lng, lat]`, as in GeoJSON. */
export interface Spot {
  lat: number;
  lng: number;
}
export type Line = number[][];
/** `[west, south, east, north]`. */
export type Box = [number, number, number, number];

/** Addis Ababa, between the first routes. */
export const ADDIS: Spot = { lat: 9.0157, lng: 38.822 };

const METRES_PER_DEGREE = 111_320;
/** On the way: a vehicle farther from its route than this is shown where it is. */
const ON_THE_ROAD_M = 250;
const IN_TOWN_M = 60_000;
/** Half the height and width of the first view: at least the streets around, at most as far as buildings are drawn. */
const NARROW = { lat: 0.004, lng: 0.008 };
const WIDE = { lat: 0.006, lng: 0.014 };

/** A name of a stop, as a part of the width and the height of what is seen. */
const NAME_WIDE = 0.34;
const NAME_HIGH = 0.16;
const MOST_NAMES = 12;

const metres = (a: Spot, b: Spot): [east: number, north: number] => [
  (b.lng - a.lng) * METRES_PER_DEGREE * Math.cos((a.lat * Math.PI) / 180),
  (b.lat - a.lat) * METRES_PER_DEGREE,
];

export function distanceM(a: Spot, b: Spot): number {
  return Math.hypot(...metres(a, b));
}

/** Somebody abroad, or a simulator, is not near any ride. */
export const inTown = (spot: Spot) => distanceM(ADDIS, spot) < IN_TOWN_M;

/** Degrees from north, clockwise. */
export function bearing(a: Spot, b: Spot): number {
  const [east, north] = metres(a, b);
  return ((Math.atan2(east, north) * 180) / Math.PI + 360) % 360;
}

const spotOf = ([lng, lat]: number[]): Spot => ({ lat, lng });

/** The nearest place on a line: after its point `i`, by `part` of the way to the next one. */
function along(at: Spot, line: Line | undefined): { i: number; part: number; at: Spot; off: number; heading: number } | null {
  let best: ReturnType<typeof along> = null;
  for (let i = 1; i < (line?.length ?? 0); i++) {
    const [a, b] = [spotOf(line![i - 1]), spotOf(line![i])];
    const [east, north] = metres(a, b);
    const length = east * east + north * north;
    if (length === 0) continue;
    const [x, y] = metres(a, at);
    const part = Math.min(1, Math.max(0, (x * east + y * north) / length));
    const near = { lat: a.lat + (b.lat - a.lat) * part, lng: a.lng + (b.lng - a.lng) * part };
    const off = distanceM(near, at);
    if (!best || off < best.off) best = { i: i - 1, part, at: near, off, heading: bearing(a, b) };
  }
  return best;
}

/**
 * A vehicle on its route: moved onto the line, because its position is only roughly known, and facing the way the line
 * goes there. Off the line it stays where it is, without a direction.
 */
export function onRoad(at: Spot, line: Line | undefined): { at: Spot; heading: number | null } {
  const best = along(at, line);
  return best && best.off <= ON_THE_ROAD_M ? { at: best.at, heading: best.heading } : { at, heading: null };
}

/** What Home shows first: the surroundings of a place, a little wider when that brings cars into view. */
export function viewAround(centre: Spot, cars: Spot[]): Box {
  // The centre stays in the middle; a car is not at the very edge.
  const away = cars
    .map((car) => ({ lat: Math.abs(car.lat - centre.lat) * 1.1, lng: Math.abs(car.lng - centre.lng) * 1.1 }))
    .filter(({ lat, lng }) => lat <= WIDE.lat && lng <= WIDE.lng);
  const lat = Math.max(NARROW.lat, ...away.map((one) => one.lat));
  const lng = Math.max(NARROW.lng, ...away.map((one) => one.lng));
  return [centre.lng - lng, centre.lat - lat, centre.lng + lng, centre.lat + lat];
}

/** The part of a line from beside one place to beside another; straight between them where the line does not go that way. */
export function between(a: Spot, b: Spot, line: Line | undefined): Line {
  const [from, to] = [along(a, line), along(b, line)];
  if (!line || !from || !to || from.i + from.part >= to.i + to.part) return [[a.lng, a.lat], [b.lng, b.lat]];
  const part = [[from.at.lng, from.at.lat], ...line.slice(from.i + 1, to.i + 1), [to.at.lng, to.at.lat]];
  // One end may be a corner of the line.
  return part.filter(([lng, lat], i) => i === 0 || lng !== part[i - 1][0] || lat !== part[i - 1][1]);
}

/** Around all of them, and never closer than the streets around one place. */
export function boxAround(spots: Spot[]): Box {
  const [lats, lngs] = [spots.map((spot) => spot.lat), spots.map((spot) => spot.lng)];
  const [south, north, west, east] = [Math.min(...lats), Math.max(...lats), Math.min(...lngs), Math.max(...lngs)];
  const lat = Math.max(0, NARROW.lat - (north - south) / 2);
  const lng = Math.max(0, NARROW.lng - (east - west) / 2);
  return [west - lng, south - lat, east + lng, north + lat];
}

const CORNERS = 72;

/** Around a place, closed. */
export function circle({ lat, lng }: Spot, radiusM: number): Line {
  const north = radiusM / METRES_PER_DEGREE;
  const east = north / Math.cos((lat * Math.PI) / 180);
  return Array.from({ length: CORNERS + 1 }, (_, i) => {
    const turn = ((i % CORNERS) / CORNERS) * 2 * Math.PI;
    return [lng + east * Math.sin(turn), lat + north * Math.cos(turn)];
  });
}

/** Points of a map of the whole world, side to side, at zoom 0. */
const WORLD = 512;
export const ZOOM = { min: 8, max: 18 };

/** Where the camera stands so that the box fills what is left of a map of this size between things that cover its edges. */
export function cameraFor(box: Box, size: { width: number; height: number }, covered: { top: number; right: number; bottom: number; left: number }): { center: [number, number]; zoom: number } {
  const [west, south, east, north] = box;
  const middle = { lat: (south + north) / 2, lng: (west + east) / 2 };
  const cos = Math.cos((middle.lat * Math.PI) / 180);
  const width = Math.max(1, size.width - covered.left - covered.right);
  const height = Math.max(1, size.height - covered.top - covered.bottom);
  const fits = Math.min(width / (east - west), (height * cos) / (north - south));
  const zoom = Math.min(ZOOM.max, Math.max(ZOOM.min, Math.log2((fits * 360) / WORLD)));
  const perDegree = (WORLD * 2 ** zoom) / 360;
  return {
    center: [middle.lng - (covered.left - covered.right) / 2 / perDegree, middle.lat + (((covered.top - covered.bottom) / 2) * cos) / perDegree],
    zoom,
  };
}

export const lengthM = (line: Line): number => line.slice(1).reduce((sum, point, i) => sum + distanceM(spotOf(line[i]), spotOf(point)), 0);
export const spotsOf = (line: Line): Spot[] => line.map(spotOf);

/** Names on a map without streets: the stops nearest to its middle, and none so close to another that they would cover each other. */
export function namedStops<T extends Spot & { name: string }>(stops: T[], [west, south, east, north]: Box): T[] {
  const middle = { lat: (south + north) / 2, lng: (west + east) / 2 };
  const [wide, high] = [(east - west) * NAME_WIDE, (north - south) * NAME_HIGH];
  return stops
    .filter((stop) => stop.name)
    .sort((a, b) => distanceM(a, middle) - distanceM(b, middle))
    .reduce<T[]>((named, stop) => (named.some((other) => Math.abs(other.lng - stop.lng) < wide && Math.abs(other.lat - stop.lat) < high) ? named : [...named, stop]), [])
    .slice(0, MOST_NAMES);
}
