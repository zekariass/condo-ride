/**
 * Repeating a ride exactly once, for exactly the time and price agreed to. As in src/riding/book.ts, the idempotency key is
 * on the phone before the request leaves and is used again until the server has answered.
 */
import { ApiError } from '@/api/client';
import type { NewRepeat, Repeat } from '@/api/repeat-types';
import { outcomeUnknown } from '@/trips/submit';

export interface RepeatAttempt {
  key: string;
  body: NewRepeat;
}

export type RepeatOutcome =
  | { result: 'started'; repeat: Repeat }
  /** An earlier try whose answer was lost had worked: nothing new was sent. */
  | { result: 'earlier'; id: string }
  /** Repeated before, here or on another phone. */
  | { result: 'already'; id: string | null }
  /** Nothing was booked: the time or the price is another one by now. */
  | { result: 'changed' }
  /** `attempt` stays when the outcome is unknown and the same key has to be used again. */
  | { result: 'failed'; error: unknown; attempt: RepeatAttempt | null };

export interface RepeatPorts {
  newKey(): string;
  /** Durable: returns once it survives the app being closed. Null forgets it. */
  remember(attempt: RepeatAttempt | null): void;
  send(attempt: RepeatAttempt): Promise<Repeat>;
  list(): Promise<Repeat[]>;
}

const same = (a: NewRepeat, b: NewRepeat) => JSON.stringify(a) === JSON.stringify(b);

export async function startRepeat(body: NewRepeat, pending: RepeatAttempt | null, ports: RepeatPorts): Promise<RepeatOutcome> {
  // Somebody repeats a schedule once, so only a try for this one matters here.
  const unanswered = pending?.body.scheduleId === body.scheduleId ? pending : null;
  if (unanswered && !same(unanswered.body, body)) {
    try {
      const made = (await ports.list()).find(({ scheduleId }) => scheduleId === body.scheduleId);
      if (made) return { result: 'earlier', id: made.id };
    } catch (error) {
      return { result: 'failed', error, attempt: unanswered };
    }
  }
  const attempt = unanswered && same(unanswered.body, body) ? unanswered : { key: ports.newKey(), body };
  ports.remember(attempt);
  try {
    return { result: 'started', repeat: await ports.send(attempt) };
  } catch (error) {
    if (outcomeUnknown(error)) return { result: 'failed', error, attempt };
    // A refusal is an answer: the server would repeat it for this key, so the next try needs a new one.
    ports.remember(null);
    if (error instanceof ApiError && error.code === 'QUOTE_CHANGED') return { result: 'changed' };
    if (error instanceof ApiError && error.code === 'ALREADY_REPEATED') {
      const id = error.problem.recurringBookingId ?? null;
      return unanswered && id ? { result: 'earlier', id } : { result: 'already', id };
    }
    return { result: 'failed', error, attempt: null };
  }
}
