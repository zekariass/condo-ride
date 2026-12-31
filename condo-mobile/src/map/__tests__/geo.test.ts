import { ADDIS, bearing, between, boxAround, cameraFor, circle, distanceM, inTown, namedStops, onRoad, viewAround } from '../geo';

const at = (lat: number, lng: number) => ({ lat, lng });
/** East for 5.5 km, then north. */
const LINE = [
  [38.75, 9.0],
  [38.8, 9.0],
  [38.8, 9.05],
];

it('measures distances and directions', () => {
  expect(distanceM(at(9, 38.8), at(9.01, 38.8))).toBeCloseTo(1113, 0);
  expect(bearing(at(9, 38.8), at(9.01, 38.8))).toBeCloseTo(0);
  expect(bearing(at(9, 38.8), at(9, 38.81))).toBeCloseTo(90);
  expect(bearing(at(9, 38.8), at(9, 38.79))).toBeCloseTo(270);
});

it('puts a roughly known vehicle on its road, facing the way it goes', () => {
  const first = onRoad(at(9.001, 38.77), LINE);
  expect(first.at.lat).toBeCloseTo(9);
  expect(first.at.lng).toBeCloseTo(38.77);
  expect(first.heading).toBeCloseTo(90);
  expect(onRoad(at(9.03, 38.801), LINE).heading).toBeCloseTo(0);
});

it('leaves a vehicle off its road where it is, without a direction', () => {
  expect(onRoad(at(9.02, 38.77), LINE)).toEqual({ at: at(9.02, 38.77), heading: null });
  expect(onRoad(at(9.02, 38.77), undefined)).toEqual({ at: at(9.02, 38.77), heading: null });
  // Two equal points have no direction.
  expect(onRoad(at(9, 38.75), [[38.75, 9], [38.75, 9]]).heading).toBeNull();
});

it('shows the surroundings, wider for cars close by', () => {
  const alone = viewAround(ADDIS, []);
  expect((alone[0] + alone[2]) / 2).toBeCloseTo(ADDIS.lng);
  const car = at(ADDIS.lat, ADDIS.lng + 0.012);
  const wide = viewAround(ADDIS, [car, at(9.3, 38.8)]);
  expect(wide[2]).toBeGreaterThan(car.lng);
  // The one far away changes nothing.
  expect(wide[3]).toBeCloseTo(alone[3]);
  expect((wide[0] + wide[2]) / 2).toBeCloseTo(ADDIS.lng);
});

it('knows who is in town', () => {
  expect(inTown(at(9.02, 38.87))).toBe(true);
  expect(inTown(at(37.33, -122.03))).toBe(false);
});

it('cuts the part of a road between two places beside it', () => {
  const part = between(at(9.001, 38.77), at(9.02, 38.801), LINE);
  expect(part).toHaveLength(3);
  expect(part[0][0]).toBeCloseTo(38.77);
  expect(part[1]).toEqual([38.8, 9.0]);
  expect(part[2][1]).toBeCloseTo(9.02);
  // Ends on a corner: it is not there twice.
  expect(between(at(9, 38.75), at(9, 38.8), LINE)).toHaveLength(2);
});

it('goes straight without a road, or against its direction', () => {
  const [a, b] = [at(9.02, 38.8), at(9, 38.77)];
  const straight = [[38.8, 9.02], [38.77, 9]];
  expect(between(a, b, LINE)).toEqual(straight);
  expect(between(a, b, undefined)).toEqual(straight);
  expect(between(a, b, [])).toEqual(straight);
});

it('shows all places, and streets around a single one', () => {
  expect(boxAround([at(9, 38.7), at(9.05, 38.8)])).toEqual([38.7, 9, 38.8, 9.05]);
  const [west, south, east, north] = boxAround([ADDIS]);
  expect(east - west).toBeGreaterThan(0.01);
  expect((south + north) / 2).toBeCloseTo(ADDIS.lat);
});

it('puts a box into the part of the map that nothing covers', () => {
  const size = { width: 400, height: 800 };
  const free = { top: 0, right: 0, bottom: 0, left: 0 };
  // 360 degrees over 512 points at zoom 0: 0.1 degrees over 400 points.
  const whole = cameraFor([38.75, 9, 38.85, 9.01], size, free);
  expect(whole.zoom).toBeCloseTo(Math.log2((400 / 0.1) * (360 / 512)));
  expect(whole.center[0]).toBeCloseTo(38.8);
  expect(whole.center[1]).toBeCloseTo(9.005);

  // A sheet over the lower half: the camera looks at a place south of the box, which is then in the upper half.
  const sheet = cameraFor([38.75, 9, 38.85, 9.01], size, { ...free, bottom: 400 });
  expect(sheet.zoom).toBeCloseTo(whole.zoom);
  expect(sheet.center[0]).toBeCloseTo(38.8);
  expect(sheet.center[1]).toBeCloseTo(9.005 - (200 * 0.1 * Math.cos((9.005 * Math.PI) / 180)) / 400);

  // Covered altogether, or one single place: still a view.
  expect(cameraFor([38.75, 9, 38.85, 9.01], size, { ...free, bottom: 900 }).zoom).toBe(8);
  expect(cameraFor([38.8, 9, 38.8, 9], size, free).zoom).toBe(18);
});

it('goes around a place at the same distance everywhere, and closes', () => {
  const ring = circle(at(9, 38.8), 500);
  for (const [lng, lat] of ring) expect(distanceM(at(9, 38.8), at(lat, lng))).toBeCloseTo(500, 5);
  expect(ring.at(-1)).toEqual(ring[0]);
});

it('names the stops nearest to the middle, and none over another', () => {
  const stop = (name: string, lat: number, lng: number) => ({ name, lat, lng });
  const view: [number, number, number, number] = [38.79, 8.99, 38.81, 9.01];
  const middle = stop('middle', 9, 38.8);
  const beside = stop('beside', 9.001, 38.802);
  const above = stop('above', 9.006, 38.801);
  const far = stop('far', 9.0, 38.83);
  expect(namedStops([far, above, beside, stop('', 9.0001, 38.8), middle], view)).toEqual([middle, above, far]);
  expect(namedStops([], view)).toEqual([]);
  expect(namedStops(Array.from({ length: 40 }, (_, i) => stop(`${i}`, 9 + i / 100, 38.8)), view)).toHaveLength(12);
});
