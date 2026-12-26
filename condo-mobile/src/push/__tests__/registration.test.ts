import { permissionOf, syncRegistration, type Permission, type Registered, type RegistrationPorts } from '../registration';

const HOUR = 3_600_000;

function phone(permission: Permission, registered: Registered | null = null) {
  const state = { registered, now: 1_000 * HOUR, current: true };
  const ports = {
    permission: jest.fn(async () => permission),
    token: jest.fn(async () => 'token-1'),
    tell: jest.fn(async (_token: string) => {}),
    registered: () => state.registered,
    remember: (value: Registered | null) => void (state.registered = value),
    now: () => state.now,
    current: () => state.current,
  } satisfies RegistrationPorts;
  return { state, ports, sync: (user = 'u') => syncRegistration(user, '1.0', ports) };
}
const told: Registered = { userId: 'u', token: 'token-1', appVersion: '1.0', at: 999 * HOUR };

it.each([
  [{ granted: true, canAskAgain: false, provisional: false }, 'on'],
  [{ granted: false, canAskAgain: true, provisional: true }, 'on'],
  [{ granted: false, canAskAgain: true, provisional: false }, 'off'],
  [{ granted: false, canAskAgain: false, provisional: false }, 'blocked'],
])('%j is %s', (answer, state) => expect(permissionOf(answer)).toBe(state));

it('tells the server where to reach this phone', async () => {
  const { sync, ports, state } = phone('on');
  await expect(sync()).resolves.toBe('on');
  expect(ports.tell).toHaveBeenCalledWith('token-1');
  expect(state.registered).toEqual({ ...told, at: state.now });
});

it('does not ask for an address or tell anything without permission', async () => {
  const { sync, ports } = phone('off');
  await expect(sync()).resolves.toBe('off');
  expect(ports.token).not.toHaveBeenCalled();
  expect(ports.tell).not.toHaveBeenCalled();
});

it.each([
  ['nothing has changed', {}, 0],
  ['the address is another one', { token: 'token-0' }, 1],
  ['the app is another version', { appVersion: '0.9' }, 1],
  ['a day has passed', { at: 976 * HOUR }, 1],
  ['somebody else was signed in', { userId: 'other' }, 1],
])('when %s it tells the server: %j, %i times', async (_what, change, times) => {
  const { sync, ports } = phone('on', { ...told, ...change });
  await sync();
  expect(ports.tell).toHaveBeenCalledTimes(times);
});

it('takes the address back when messages were turned off on the phone, once', async () => {
  const { sync, ports, state } = phone('blocked', told);
  await expect(sync()).resolves.toBe('blocked');
  expect(ports.tell).toHaveBeenCalledWith('');
  expect(state.registered).toBeNull();
  await sync();
  expect(ports.tell).toHaveBeenCalledTimes(1);
});

it('tries again after a failure', async () => {
  const { sync, ports, state } = phone('on');
  ports.tell.mockRejectedValueOnce(new Error('offline'));
  await expect(sync()).resolves.toBe('on');
  expect(state.registered).toBeNull();
  await sync();
  expect(state.registered).not.toBeNull();
});

it('neither tells nor remembers anything for somebody who has signed out meanwhile', async () => {
  const first = phone('on');
  first.ports.token.mockImplementation(async () => {
    first.state.current = false;
    return 'token-1';
  });
  await first.sync();
  expect(first.ports.tell).not.toHaveBeenCalled();
  const second = phone('on');
  second.ports.tell.mockImplementation(async () => void (second.state.current = false));
  await second.sync();
  expect(second.state.registered).toBeNull();
});
