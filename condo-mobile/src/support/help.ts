/** What people can ask for or report, and sending it once (P18, technical design §15.2). */
import { ApiError } from '@/api/client';
import type { RatingTag } from '@/api/booking-types';
import type { SupportCase, SupportConversation, SupportTopic } from '@/api/support';
import type { IconName } from '@/components/ui';
import { outcomeUnknown } from '@/trips/submit';

export type Role = 'PASSENGER' | 'DRIVER';

/** Read by the safety team only. */
const SAFETY: readonly SupportTopic[] = ['ACCIDENT', 'HARASSMENT', 'UNSAFE_DRIVING'];
const QUESTIONS: readonly SupportTopic[] = ['LOST_ITEM', 'PAYMENT', 'TRIP', 'ACCOUNT', 'OTHER'];

export const isSafety = (topic: SupportTopic) => SAFETY.includes(topic);

/** Drivers do not report how somebody else drives; an account is not about a trip. */
export function topicsFor(role: Role, aboutTrip: boolean): { questions: SupportTopic[]; safety: SupportTopic[] } {
  return {
    questions: QUESTIONS.filter((topic) => topic !== 'ACCOUNT' || !aboutTrip),
    safety: SAFETY.filter((topic) => topic !== 'UNSAFE_DRIVING' || role === 'PASSENGER'),
  };
}

/** Null for what a link made up. */
export const topicOf = (value: unknown): SupportTopic | null => [...QUESTIONS, ...SAFETY].find((topic) => topic === value) ?? null;

export const TOPIC_ICON: Record<SupportTopic, IconName> = {
  LOST_ITEM: 'bag',
  PAYMENT: 'cash',
  TRIP: 'route',
  ACCOUNT: 'person',
  OTHER: 'more',
  ACCIDENT: 'alert',
  HARASSMENT: 'shield',
  UNSAFE_DRIVING: 'car',
};

export const STATUS_TONE = { OPEN: 'teal', ANSWERED: 'success', CLOSED: 'gray' } as const satisfies Record<SupportCase['status'], string>;

/** Those that are still open and the latest closed one: what somebody may be looking for. */
export function recentCases(cases: SupportCase[]): SupportCase[] {
  const open = cases.filter((one) => one.status !== 'CLOSED');
  const closed = cases.find((one) => one.status === 'CLOSED');
  return closed ? [...open, closed] : open;
}

/** Said in a rating, worth telling somebody who can do something about it. The rating itself starts nothing. */
export function complaintIn(tags: readonly RatingTag[]): { topic?: SupportTopic } | null {
  if (tags.includes('UNSAFE_DRIVING')) return { topic: 'UNSAFE_DRIVING' };
  // Rude can mean many things: they choose.
  return tags.includes('RUDE') ? {} : null;
}

export interface Attempt<T> {
  key: string;
  body: T;
}

export type SendOutcome<A = SupportConversation> =
  | { result: 'sent'; answer: A }
  /** `attempt` stays when the outcome is unknown: the same words go again with the same key, and arrive once. */
  | { result: 'failed'; error: unknown; attempt: Attempt<unknown> | null };

export async function sendOnce<T, A = SupportConversation>(body: T, pending: Attempt<unknown> | null, ports: { newKey(): string; send(attempt: Attempt<T>): Promise<A> }): Promise<SendOutcome<A>> {
  const same = pending !== null && JSON.stringify(pending.body) === JSON.stringify(body);
  const attempt = { key: same ? pending.key : ports.newKey(), body };
  try {
    return { result: 'sent', answer: await ports.send(attempt) };
  } catch (error) {
    return { result: 'failed', error, attempt: outcomeUnknown(error) ? attempt : null };
  }
}

export const notFound = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
