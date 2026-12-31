import { kilometres, tripPicture, walkTo } from '../trip';

const at = (lat: number, lng: number) => ({ lat, lng });
/** East for 5.5 km, then north for as long. */
const LINE = [[38.75, 9], [38.8, 9], [38.8, 9.05]];
const STOPS = [
  { id: 'a', ...at(9, 38.75), behind: true },
  { id: 'b', ...at(9, 38.78) },
  { id: 'c', ...at(9, 38.8) },
  { id: 'd', ...at(9.05, 38.8) },
];
const [, b, , d] = STOPS;

it('tells a walk from being there and from being far away', () => {
  expect(walkTo(at(9, 38.7801), b)).toBeNull();
  expect(walkTo(at(9.0045, 38.78), b)).toBe(9);
  expect(walkTo(at(9.05, 38.75), b)).toBeNull();
  expect(walkTo(undefined, b)).toBeNull();
});

it('gives short ways with a decimal', () => {
  expect(kilometres(LINE.slice(0, 2))).toBe('5.5');
  expect(kilometres(LINE)).toBe('11');
});

it('shows the vehicle coming, with the part behind it and the walk', () => {
  const picture = tripPicture({ line: LINE, stops: STOPS, from: b, to: d, vehicle: at(9.0005, 38.76), me: at(9.004, 38.78), see: 'meet' });
  expect(picture.vehicle?.heading).toBeCloseTo(90);
  expect(picture.line[0][0]).toBeCloseTo(38.76);
  expect(picture.line.at(-1)).toEqual([38.8, 9.05]);
  expect(picture.behind?.[0][0]).toBeCloseTo(38.75);
  expect(picture.behind?.at(-1)?.[0]).toBeCloseTo(38.76);
  expect(picture.walk).toEqual([[38.78, 9.004], [38.78, 9]]);
  expect(picture.stops.map((stop) => stop.id)).toEqual(['a', 'c']);
  // What happens between the vehicle and the stop, not the far end.
  expect(picture.box[2]).toBeLessThan(38.8);
});

it('shows the rest of the way on board, without the walk', () => {
  const picture = tripPicture({ line: LINE, stops: STOPS, from: b, to: d, vehicle: at(9, 38.79), me: at(9.004, 38.78), see: 'rest' });
  expect(picture.walk).toBeNull();
  expect(picture.me).toBeNull();
  expect(picture.stops.map((stop) => stop.id)).toEqual(['a', 'b', 'c']);
  expect(picture.box[3]).toBeGreaterThanOrEqual(9.05);
});

it('shows the way between the stops when no vehicle is known, also without a route', () => {
  const picture = tripPicture({ stops: [], from: b, to: d, see: 'meet' });
  expect(picture.vehicle).toBeNull();
  expect(picture.line).toEqual([[38.78, 9], [38.8, 9.05]]);
  expect(picture.behind).toBeUndefined();
});

it('looks again only when the vehicle has moved a good way', () => {
  const focus = (lng: number) => tripPicture({ line: LINE, stops: STOPS, from: b, to: d, vehicle: at(9, lng), see: 'meet' }).focus;
  expect(focus(38.76)).toBe(focus(38.7605));
  expect(focus(38.76)).not.toBe(focus(38.77));
});

it('shows the block and no walk when they are collected there', () => {
  const homes = [{ id: 'h', label: 'Blk 14', ...at(9.009, 38.78) }];
  const picture = tripPicture({ line: LINE, stops: STOPS, from: b, to: d, me: at(9.004, 38.78), homes, see: 'meet', vehicle: at(9, 38.779) });
  expect(picture.homes).toEqual(homes);
  expect(picture.walk).toBeNull();
  expect(picture.box[3]).toBeGreaterThanOrEqual(9.009);
  expect(tripPicture({ line: LINE, stops: STOPS, from: b, to: d, homes, see: 'rest' }).homes).toEqual([]);
});
