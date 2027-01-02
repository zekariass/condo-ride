import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Booking, QuoteRequest } from '@/api/booking-types';

import { book, findBooking, type BookingAttempt, sameBooking, type BookingPorts } from '../book';
import type { HeldQuote } from '../quote';

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const REQUEST: QuoteRequest = { rideId: 'r-1', pickupPlaceId: 'p-1', dropoffPlaceId: 'p-2', seats: 1 };
const quoteOf = (quoteId: string, amount: number) => ({ quoteId, payable: etb(amount), expiresAt: '', offsetMs: 0 }) as unknown as HeldQuote;
const BOOKING = { id: 'b-1', status: 'CONFIRMED', ride: { id: 'r-1' }, pickup: { placeId: 'p-1' }, dropoff: { placeId: 'p-2' }, seats: 1 } as Booking;
const refused = (code: string) => new ApiError({ status: 409, code });
const lost = () => new ApiError({ status: 0, code: NETWORK_ERROR });

/** A server that books once per key, and a phone that remembers. */
function world(options: { expired?: string[]; next?: HeldQuote } = {}) {
  const booked = new Map<string, Booking>();
  const sent: { key: string; quoteId: string; method?: string; rememberedFirst: boolean }[] = [];
  const failures: ((attempt: BookingAttempt) => void)[] = [];
  let stored: BookingAttempt | null = null;
  let keys = 0;
  const ports: BookingPorts = {
    newKey: () => `key-${++keys}`,
    remember: (attempt) => {
      stored = attempt && (JSON.parse(JSON.stringify(attempt)) as BookingAttempt);
    },
    send: async (attempt) => {
      sent.push({ key: attempt.key, quoteId: attempt.quote.quoteId, method: attempt.paymentMethod, rememberedFirst: stored?.key === attempt.key });
      const before = failures.shift();
      before?.(attempt);
      if (!booked.has(attempt.key)) booked.set(attempt.key, { ...BOOKING, id: `b-${booked.size + 1}` });
      return booked.get(attempt.key)!;
    },
    quote: jest.fn(async () => options.next ?? quoteOf('q-2', 4500)),
    find: async (request) => findBooking([...booked.values()], request) ?? null,
    isExpired: (quote) => (options.expired ?? []).includes(quote.quoteId),
  };
  return { ports, booked, sent, failures, stored: () => stored };
}

it('has the key on the phone before the request leaves', async () => {
  const { ports, sent } = world();
  await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'booked' });
  expect(sent).toEqual([{ key: 'key-1', quoteId: 'q-1', method: 'GATEWAY', rememberedFirst: true }]);
});

it('sends nothing when the key cannot be written', async () => {
  const { ports, sent } = world();
  ports.remember = () => {
    throw new Error('disk full');
  };
  await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).rejects.toThrow('disk full');
  expect(sent).toHaveLength(0);
});

it('books once when the first answer is lost, also after a restart and with an expired quote', async () => {
  const { ports, booked, sent, failures, stored } = world({ expired: ['q-1'] });
  ports.isExpired = () => false;
  failures.push((attempt) => {
    booked.set(attempt.key, BOOKING);
    throw lost();
  });
  const first = await book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY');
  expect(first).toMatchObject({ result: 'failed', attempt: { key: 'key-1' } });

  // The app starts again: only what was stored is left, and the quote has run out meanwhile.
  ports.isExpired = () => true;
  // Nor does another way to pay change what was sent.
  const second = await book(REQUEST, quoteOf('q-9', 9900), stored(), ports, 'CASH');

  expect(second).toEqual({ result: 'booked', booking: BOOKING });
  expect(sent.map(({ key, quoteId, method }) => [key, quoteId, method])).toEqual([['key-1', 'q-1', 'GATEWAY'], ['key-1', 'q-1', 'GATEWAY']]);
  expect(booked.size).toBe(1);
  expect(ports.quote).not.toHaveBeenCalled();
});

it.each([['a server error', new ApiError({ status: 503, code: 'INTERNAL_ERROR' })], ['a request in progress', refused('REQUEST_IN_PROGRESS')]])('keeps the key after %s', async (_name, error) => {
  const { ports, failures, stored } = world();
  failures.push(() => {
    throw error;
  });
  await book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY');
  expect(stored()?.key).toBe('key-1');
});

it('forgets the key after a refusal, so the next try is a new one', async () => {
  const { ports, failures, stored, sent } = world();
  failures.push(() => {
    throw refused('SEATS_UNAVAILABLE');
  });
  await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'failed', attempt: null });
  expect(stored()).toBeNull();
  await book(REQUEST, quoteOf('q-1', 4500), stored(), ports, 'GATEWAY');
  expect(sent.map(({ key }) => key)).toEqual(['key-1', 'key-2']);
});

describe('a quote that has run out', () => {
  it('is replaced without asking when the fare is the same', async () => {
    const { ports, sent } = world({ expired: ['q-1'] });
    await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'booked' });
    expect(sent).toEqual([{ key: 'key-1', quoteId: 'q-2', method: 'GATEWAY', rememberedFirst: true }]);
  });

  it.each([5000, 4000])('books nothing until the passenger agrees to %i', async (amount) => {
    const next = quoteOf('q-2', amount);
    const { ports, sent, booked } = world({ expired: ['q-1'], next });
    await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toEqual({ result: 'fareChanged', quote: next });
    expect(sent).toHaveLength(0);

    // Pressing the button with the new amount agrees to it.
    await expect(book(REQUEST, next, null, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'booked' });
    expect(booked.size).toBe(1);
  });

  it('asks again when only the server knew it had run out and the fare is another one', async () => {
    const next = quoteOf('q-2', 5000);
    const { ports, failures, stored, sent } = world({ next });
    failures.push(() => {
      throw refused('QUOTE_EXPIRED');
    });
    await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toEqual({ result: 'fareChanged', quote: next });
    expect(sent).toHaveLength(1);
    expect(stored()).toBeNull();
  });

  it('is not replaced for ever', async () => {
    const { ports, failures, sent } = world();
    const expired = () => {
      throw refused('QUOTE_EXPIRED');
    };
    failures.push(expired, expired, expired);
    await expect(book(REQUEST, quoteOf('q-1', 4500), null, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'failed', attempt: null });
    expect(sent).toHaveLength(2);
  });
});

describe('another booking while an earlier one has no answer', () => {
  const other: QuoteRequest = { ...REQUEST, rideId: 'r-2' };
  const pending: BookingAttempt = { key: 'old', request: REQUEST, quote: quoteOf('q-0', 4500) };

  it('shows the earlier one when it had worked', async () => {
    const { ports, booked, sent } = world();
    booked.set('old', BOOKING);
    await expect(book(other, quoteOf('q-1', 4500), pending, ports, 'GATEWAY')).resolves.toEqual({ result: 'earlier', booking: BOOKING });
    expect(sent).toHaveLength(0);
  });

  it('is sent when the earlier one never arrived', async () => {
    const { ports, sent } = world();
    await expect(book(other, quoteOf('q-1', 4500), pending, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'booked' });
    expect(sent[0].key).toBe('key-1');
  });

  it('waits when that cannot be looked up', async () => {
    const { ports, sent } = world();
    ports.find = async () => {
      throw lost();
    };
    await expect(book(other, quoteOf('q-1', 4500), pending, ports, 'GATEWAY')).resolves.toMatchObject({ result: 'failed', attempt: pending });
    expect(sent).toHaveLength(0);
  });
});

it('does not take a cancelled booking for the one that was asked for', () => {
  expect(findBooking([{ ...BOOKING, status: 'CANCELLED' }], REQUEST)).toBeUndefined();
  expect(findBooking([{ ...BOOKING, seats: 2 }], REQUEST)).toBeUndefined();
  expect(findBooking([BOOKING], REQUEST)).toBe(BOOKING);
});

it('does not repeat a pickup at the stop for one at the block', () => {
  const block = { label: 'Blk 14', location: { lat: 9.02, lng: 38.87 } };
  expect(sameBooking(REQUEST, { ...REQUEST, blockPickup: block })).toBe(false);
  expect(sameBooking({ ...REQUEST, blockPickup: block }, { ...REQUEST, blockPickup: { ...block } })).toBe(true);
});
