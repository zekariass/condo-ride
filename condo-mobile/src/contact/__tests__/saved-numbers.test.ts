import Storage from 'expo-sqlite/kv-store';

import type { Contact } from '@/api/contacts';

import { savedNumbers } from '../saved-numbers';

jest.mock('expo-sqlite/kv-store', () => {
  const items = new Map<string, string>();
  return { __esModule: true, default: { getItemSync: (key: string) => items.get(key) ?? null, setItemSync: (key: string, value: string) => void items.set(key, value), removeItemSync: (key: string) => void items.delete(key) } };
});

const NOW = Date.parse('2026-12-28T04:10:00Z');
const HOUR = 3_600_000;
const contact = (bookingId: string, more: Partial<Contact> = {}): Contact => ({ bookingId, rideId: 'r', role: 'DRIVER', canWrite: true, callFrom: '2026-12-28T04:00:00Z', unread: 0, ...more });

beforeEach(() => {
  savedNumbers.clear();
  savedNumbers.open('hana');
});

it('keeps a number as long as the server would give it', () => {
  savedNumbers.keep('hana', [contact('a', { phone: '+1' }), contact('b', { phone: '+2', openUntil: '2026-12-28T05:00:00Z' })], NOW);
  expect(savedNumbers.of('hana', 'b', NOW)).toBe('+2');
  expect(savedNumbers.of('hana', 'b', NOW + HOUR)).toBeNull();
  expect(savedNumbers.of('hana', 'a', NOW + HOUR)).toBe('+1');
  expect(savedNumbers.of('hana', 'a', NOW + 13 * HOUR)).toBeNull();
});

it('forgets what the server takes back, and what is over', () => {
  savedNumbers.keep('hana', [contact('a', { phone: '+1' }), contact('b', { phone: '+2' })], NOW);
  savedNumbers.keep('hana', [contact('a')], NOW);
  expect(savedNumbers.of('hana', 'a', NOW)).toBeNull();
  expect(savedNumbers.of('hana', 'b', NOW)).toBe('+2');
  savedNumbers.keep('hana', [], NOW + 13 * HOUR);
  expect(Storage.getItemSync('contacts.saved.v1')).toBeNull();
});

it('leaves nothing for the next person on this phone', () => {
  savedNumbers.keep('hana', [contact('a', { phone: '+1' })], NOW);
  savedNumbers.open('dawit');
  expect(Storage.getItemSync('contacts.saved.v1')).toBeNull();
  // An answer that arrives after signing out.
  savedNumbers.keep('hana', [contact('a', { phone: '+1' })], NOW);
  expect(Storage.getItemSync('contacts.saved.v1')).toBeNull();
});
