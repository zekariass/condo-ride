import type { LocationPoint } from '@/api/run-types';

import { LocationSharer, worthKeeping, type Fix } from '../location';
import { DEPARTURE } from './support';

const fix = (latitude: number, extra: Partial<Fix['coords']> = {}): Fix => ({
  coords: { latitude, longitude: 38.8, accuracy: 8.4, heading: 90.2, speed: 5.55, ...extra },
});

let clock: number;
let give: (...fixes: Fix[]) => void;
let sent: LocationPoint[][];
let result: 'sent' | 'refused' | 'later';
let running: boolean;
let here: Fix | null;
const remove = jest.fn();
const watch = jest.fn();
let sharer: LocationSharer;
const settle = async () => {
  for (let i = 0; i < 20; i++) await Promise.resolve();
};

beforeEach(() => {
  jest.useFakeTimers();
  here = null;
  clock = DEPARTURE;
  sent = [];
  result = 'sent';
  running = true;
  remove.mockClear();
  watch.mockReset().mockImplementation(async (onFixes: (fixes: Fix[]) => void) => {
    give = (...fixes) => onFixes(fixes);
    return { remove };
  });
  sharer = new LocationSharer({
    now: () => clock,
    watch,
    locate: async () => here,
    send: async (_ride, points) => {
      sent.push(points);
      return result;
    },
    mayRunOnServer: () => running,
  });
});

afterEach(() => {
  sharer.stop();
  jest.useRealTimers();
});

/** Time passes for the timers and for the clock the points are stamped with. */
const pass = async (seconds: number) => {
  for (let i = 0; i < seconds; i += 10) {
    clock += 10_000;
    await jest.advanceTimersByTimeAsync(10_000);
  }
};

it('asks for the position of a standing vehicle when the phone reports nothing, until it is stopped', async () => {
  await sharer.share('r');
  give(fix(9));
  await settle();
  here = fix(9);
  await pass(90);
  expect(sent.flat().map((p) => (Date.parse(p.recordedAt) - DEPARTURE) / 1000)).toEqual([0, 30, 60, 90]);
  sharer.stop();
  await pass(60);
  expect(sent).toHaveLength(4);
});

it('sends waiting points again without a new position', async () => {
  await sharer.share('r');
  result = 'later';
  give(fix(9));
  await settle();
  result = 'sent';
  sent = [];
  await pass(10);
  expect(sent.flat()).toHaveLength(1);
});

it('sends points as the contract has them, leaving out what the phone does not know', async () => {
  await sharer.share('r');
  give(fix(9.0123456789));
  await settle();
  clock += 30_000;
  give(fix(9.02, { heading: -1, speed: -1, accuracy: null }));
  await settle();
  expect(sent).toEqual([
    [{ lat: 9.012346, lng: 38.8, recordedAt: '2026-12-28T04:30:00.000Z', headingDeg: 90, speedMps: 5.5, accuracyM: 8 }],
    [{ lat: 9.02, lng: 38.8, recordedAt: '2026-12-28T04:30:30.000Z' }],
  ]);
});

it('keeps a point every 15 s while moving and every 30 s while standing', () => {
  const point = (seconds: number, lat: number): LocationPoint => ({ lat, lng: 38.8, recordedAt: new Date(DEPARTURE + seconds * 1000).toISOString() });
  expect(worthKeeping(undefined, point(0, 9))).toBe(true);
  expect(worthKeeping(point(0, 9), point(10, 9.01))).toBe(false);
  expect(worthKeeping(point(0, 9), point(15, 9.01))).toBe(true);
  expect(worthKeeping(point(0, 9), point(15, 9.00001))).toBe(false);
  expect(worthKeeping(point(0, 9), point(30, 9))).toBe(true);
});

it('dates positions that come together by their distance in time, whatever the clock of the phone says', async () => {
  await sharer.share('r');
  const phone = DEPARTURE - 3_600_000;
  give({ ...fix(9), timestamp: phone - 40_000 }, { ...fix(9.01), timestamp: phone - 20_000 }, { ...fix(9.011), timestamp: phone - 15_000 }, { ...fix(9.02), timestamp: phone });
  await settle();
  expect(sent.flat().map((p) => [p.lat, (Date.parse(p.recordedAt) - DEPARTURE) / 1000])).toEqual([[9, -40], [9.01, -20], [9.02, 0]]);
  expect(sharer.recent()).toEqual({ lat: 9.02, lng: 38.8 });
});

it('collects points without a network and sends at most 50 together', async () => {
  await sharer.share('r');
  result = 'later';
  for (let i = 0; i < 70; i++) {
    give(fix(9 + i / 1000));
    clock += 30_000;
    await settle();
  }
  sent = [];
  result = 'sent';
  await sharer.flush();
  expect(sent.map((batch) => batch.length)).toEqual([50, 20]);
});

it('waits until the server knows that the ride is running', async () => {
  running = false;
  await sharer.share('r');
  give(fix(9));
  await settle();
  expect(sent).toEqual([]);
  running = true;
  await sharer.flush();
  expect(sent).toHaveLength(1);
});

it('stops at once: no watching, no points, no position for actions', async () => {
  await sharer.share('r');
  result = 'later';
  give(fix(9));
  expect(sharer.recent()).toEqual({ lat: 9, lng: 38.8 });
  await sharer.share(null);
  expect(remove).toHaveBeenCalledTimes(1);
  expect(sharer.sharing()).toBe('off');
  expect(sharer.recent()).toBeUndefined();
  sent = [];
  give(fix(9.1));
  await sharer.flush();
  expect(sent).toEqual([]);
});

it('does not start when it was stopped while the phone was asking', async () => {
  let allow = (_: { remove(): void }) => {};
  watch.mockImplementation(() => new Promise((resolve) => (allow = resolve)));
  const starting = sharer.share('r');
  sharer.stop();
  allow({ remove });
  await starting;
  expect(remove).toHaveBeenCalledTimes(1);
  expect(sharer.sharing()).toBe('off');
});

it('says when it is not allowed, and tries again when asked again', async () => {
  watch.mockResolvedValueOnce(null);
  await sharer.share('r');
  expect(sharer.sharing()).toBe('denied');
  await sharer.share('r');
  expect(sharer.sharing()).toBe('sharing');
  await sharer.share('r');
  expect(watch).toHaveBeenCalledTimes(2);
});

it('does not give an old position to an action', async () => {
  await sharer.share('r');
  give(fix(9));
  clock += 61_000;
  expect(sharer.recent()).toBeUndefined();
});
