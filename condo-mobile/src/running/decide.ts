/** Answering a rider who asks to join on the way (API specification §3.11). Needs the network: only the server knows. */
import { ApiError } from '@/api/client';
import type { JoinDecision } from '@/api/run-types';
import { outcomeUnknown } from '@/trips/submit';

export type Answer = 'accept' | 'reject';

/**
 * `gone`: too late, withdrawn or too close to the stop; nothing changes for the driver. `cash`: this trip may not take
 * cash now; the request stays open. `unknown`: ask again.
 */
export type Decision = 'accepted' | 'declined' | 'gone' | 'cash' | 'unknown';

export interface DecisionPorts {
  newKey(): string;
  send(bookingId: string, answer: Answer, key: string): Promise<JoinDecision>;
}

/** One key per rider and answer, until the server has replied. */
export function createDecider(ports: DecisionPorts) {
  const keys = new Map<string, string>();
  return async function decide(bookingId: string, answer: Answer): Promise<Decision> {
    const intent = `${answer}:${bookingId}`;
    const key = keys.get(intent) ?? ports.newKey();
    keys.set(intent, key);
    try {
      const { status } = await ports.send(bookingId, answer, key);
      keys.delete(intent);
      if (answer === 'reject') return 'declined';
      return status === 'CONFIRMED' || status === 'HELD' ? 'accepted' : 'gone';
    } catch (error) {
      if (outcomeUnknown(error) || (error instanceof ApiError && error.problem.status === 429)) return 'unknown';
      keys.delete(intent);
      return error instanceof ApiError && error.code === 'CASH_NOT_AVAILABLE' ? 'cash' : 'gone';
    }
  };
}
