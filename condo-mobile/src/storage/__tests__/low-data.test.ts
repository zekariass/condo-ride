const mockKept = new Map<string, string>();
let mockFull = false;
jest.mock('expo-sqlite/kv-store', () => ({
  __esModule: true,
  default: {
    getItemSync: (key: string) => mockKept.get(key) ?? null,
    setItemSync: (key: string, value: string) => {
      if (mockFull) throw new Error('full');
      mockKept.set(key, value);
    },
  },
}));

const load = () => {
  jest.resetModules();
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  return require('../low-data') as typeof import('../low-data');
};

beforeEach(() => {
  mockKept.clear();
  mockFull = false;
});

it('is off until somebody turns it on, and still on when the app starts again', () => {
  const first = load();
  expect(first.lowData.on()).toBe(false);
  first.lowData.set(true);
  expect(load().lowData.on()).toBe(true);
  first.lowData.set(false);
  expect(load().lowData.on()).toBe(false);
});

it('asks half as often, but never keeps somebody waiting for an answer', () => {
  const { lowData, pause } = load();
  expect([12_000, 60_000, 4_000].map((ms) => pause(ms))).toEqual([12_000, 60_000, 4_000]);
  lowData.set(true);
  expect(pause(12_000)).toBe(24_000);
  expect(pause(60_000)).toBe(120_000);
  // A driver's answer to a request to join, and the requests themselves.
  expect(pause(4_000)).toBe(4_000);
  expect(pause(5_000)).toBe(5_000);
  expect(pause(false)).toBe(false);
});

it('tells the screens, also when it cannot be kept', () => {
  const { lowData } = load();
  const tell = jest.fn();
  const stop = lowData.subscribe(tell);
  mockFull = true;
  lowData.set(true);
  expect(tell).toHaveBeenCalledTimes(1);
  expect(lowData.on()).toBe(true);
  stop();
  lowData.set(false);
  expect(tell).toHaveBeenCalledTimes(1);
});
