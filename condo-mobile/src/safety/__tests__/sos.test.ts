import type { PhonePosition, Sos } from '@/api/safety';

import { emergencyNumbers, maskedPhone } from '../numbers';
import { SosKeeper, type SosPorts } from '../sos';

const HERE: PhonePosition = { lat: 9.01, lng: 38.8, accuracyM: 12 };
const sos = (change: Partial<Sos> = {}): Sos => ({ id: 's1', rideId: 'r1', raisedAt: '2026-12-28T04:52:00Z', closed: false, contacts: [], ...change });

let ports: { [K in keyof SosPorts]: jest.Mock };
let keeper: SosKeeper;
const pass = (seconds: number) => jest.advanceTimersByTimeAsync(seconds * 1000);

beforeEach(() => {
  jest.useFakeTimers();
  ports = {
    locate: jest.fn(async () => HERE),
    allowLocation: jest.fn(async () => true),
    send: jest.fn(async () => sos()),
    read: jest.fn(async () => sos()),
    moved: jest.fn(async () => sos()),
    safe: jest.fn(async () => sos({ safeAt: '2026-12-28T05:00:00Z' })),
    isFinal: jest.fn((error: Error) => error.message === 'final'),
  };
  keeper = new SosKeeper(ports);
});
afterEach(() => {
  keeper.clear();
  jest.useRealTimers();
});

it('sends at once and then tells every ten seconds where the phone is', async () => {
  keeper.call('r1');
  expect(keeper.now().phase).toBe('sending');
  await pass(0);
  expect(ports.send).toHaveBeenCalledWith('r1', HERE);
  expect(keeper.now()).toMatchObject({ phase: 'sent', rideId: 'r1', located: true });
  expect(ports.moved).toHaveBeenCalledTimes(1);
  await pass(20);
  expect(ports.moved).toHaveBeenCalledTimes(3);
});

it('does not wait for a position', async () => {
  ports.locate.mockImplementation(() => new Promise(() => {}));
  keeper.call('r1');
  await pass(2);
  expect(ports.send).toHaveBeenCalledWith('r1', null);
  expect(keeper.now().phase).toBe('sent');
});

it('asks for the position only after the call is out, and follows the call without one', async () => {
  let answer: (allowed: boolean) => void = () => {};
  ports.locate.mockResolvedValue(null);
  ports.allowLocation.mockImplementation(() => new Promise((resolve) => (answer = resolve)));
  keeper.call('r1');
  await pass(0);
  expect(keeper.now()).toMatchObject({ phase: 'sent', located: null });
  answer(false);
  await pass(0);
  expect(keeper.now().located).toBe(false);
  ports.read.mockResolvedValue(sos({ seenAt: '2026-12-28T04:53:00Z' }));
  await pass(10);
  expect(ports.moved).not.toHaveBeenCalled();
  expect(keeper.now().sos?.seenAt).toBeTruthy();
});

it('tries again every five seconds until it gets through, also when there is no answer at all', async () => {
  ports.send.mockRejectedValueOnce(new Error('offline')).mockImplementationOnce(() => new Promise(() => {}));
  keeper.call('r1');
  await pass(0);
  expect(keeper.now().phase).toBe('trying');
  await pass(5);
  expect(ports.send).toHaveBeenCalledTimes(2);
  await pass(8);
  expect(keeper.now().phase).toBe('trying');
  await pass(5);
  expect(keeper.now().phase).toBe('sent');
});

it('tapping again while it is on its way changes nothing', async () => {
  keeper.call('r1');
  keeper.call('r1');
  await pass(0);
  expect(ports.send).toHaveBeenCalledTimes(1);
});

it('stops trying when told to, and an answer that comes later is not lost for good', async () => {
  let arrive: (value: Sos) => void = () => {};
  ports.send.mockImplementation(() => new Promise((resolve) => (arrive = resolve)));
  keeper.call('r1');
  await pass(1);
  keeper.stopTrying();
  arrive(sos());
  await pass(30);
  expect(keeper.now().phase).toBe('none');
  expect(ports.send).toHaveBeenCalledTimes(1);
  await keeper.refresh('r1');
  expect(keeper.now().phase).toBe('sent');
});

it('says so when the server will never take it', async () => {
  ports.send.mockRejectedValue(new Error('final'));
  keeper.call('r1');
  await pass(30);
  expect(keeper.now().phase).toBe('refused');
  expect(ports.send).toHaveBeenCalledTimes(1);
});

it('stops telling once the person is safe, and can be called again', async () => {
  keeper.call('r1');
  await pass(0);
  await keeper.safe();
  const before = ports.moved.mock.calls.length;
  await pass(60);
  expect(ports.moved).toHaveBeenCalledTimes(before);
  expect(keeper.now().sos?.safeAt).toBeTruthy();
  keeper.call('r1');
  await pass(0);
  expect(keeper.now().sos?.safeAt).toBeUndefined();
});

it('goes on telling when "I am safe" did not get through', async () => {
  ports.safe.mockRejectedValue(new Error('offline'));
  keeper.call('r1');
  await pass(0);
  await expect(keeper.safe()).rejects.toThrow('offline');
  const before = ports.moved.mock.calls.length;
  await pass(10);
  expect(ports.moved.mock.calls.length).toBeGreaterThan(before);
});

it('takes up a call again after the app was closed, and drops one that is over', async () => {
  await keeper.refresh('r1');
  expect(keeper.now()).toMatchObject({ phase: 'sent', rideId: 'r1' });
  expect(ports.moved).toHaveBeenCalledTimes(1);
  ports.moved.mockResolvedValue(sos({ closed: true }));
  await pass(10);
  expect(keeper.now().phase).toBe('none');
  ports.read.mockResolvedValue(null);
  await keeper.refresh('r1');
  expect(keeper.now().phase).toBe('none');
});

it('keeps what it knows when it cannot be read, and leaves the call of another ride alone', async () => {
  keeper.call('r1');
  await pass(0);
  ports.read.mockRejectedValue(new Error('offline'));
  await keeper.refresh('r1');
  expect(keeper.now().phase).toBe('sent');
  ports.read.mockResolvedValue(null);
  await keeper.refresh('r2');
  expect(keeper.now()).toMatchObject({ phase: 'sent', rideId: 'r1' });
});

it('forgets everything at sign-out', async () => {
  keeper.call('r1');
  await pass(0);
  keeper.clear();
  const before = ports.moved.mock.calls.length;
  await pass(60);
  expect(ports.moved).toHaveBeenCalledTimes(before);
  expect(keeper.now().phase).toBe('none');
});

it('has the emergency numbers without a network, and the server may change them', () => {
  expect(emergencyNumbers(undefined).map((one) => one.number)).toEqual(['991', '907', '939']);
  expect(emergencyNumbers([{ key: 'ambulance', number: '952' }]).map((one) => one.number)).toEqual(['991', '952', '939']);
});

it('shows enough of a phone number to know whose it is', () => {
  expect(maskedPhone('+251911234421')).toBe('0911 •• 44 21');
});
