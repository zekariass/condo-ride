import { isOlder } from '../version';

it('compares versions by their numbers', () => {
  expect(isOlder('0.1.0', '0.1.0')).toBe(false);
  expect(isOlder('0.1.0', '0.1.1')).toBe(true);
  expect(isOlder('0.9.2', '0.10.0')).toBe(true);
  expect(isOlder('1.0.0', '0.10.9')).toBe(false);
  expect(isOlder('1.0', '1.0.0')).toBe(false);
  expect(isOlder('1.0', '1.0.1')).toBe(true);
});
