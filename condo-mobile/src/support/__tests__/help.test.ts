import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { SupportCase, SupportConversation } from '@/api/support';

import { complaintIn, recentCases, sendOnce, topicOf, topicsFor, type Attempt } from '../help';

const one = (id: string, status: SupportCase['status']): SupportCase => ({ id, code: `SC-${id}`, topic: 'OTHER', status, createdAt: '', lastMessageAt: '', canReply: true });
const talk: SupportConversation = { supportCase: one('a', 'OPEN'), messages: [] };

it('offers what fits the person and the place they ask from', () => {
  expect(topicsFor('PASSENGER', false).questions).toContain('ACCOUNT');
  expect(topicsFor('PASSENGER', true).questions).not.toContain('ACCOUNT');
  expect(topicsFor('PASSENGER', true).safety).toEqual(['ACCIDENT', 'HARASSMENT', 'UNSAFE_DRIVING']);
  expect(topicsFor('DRIVER', true).safety).toEqual(['ACCIDENT', 'HARASSMENT']);
  expect(topicOf('PAYMENT')).toBe('PAYMENT');
  expect(topicOf('constructor')).toBeNull();
});

it('shows every request that is not closed, and the latest that is', () => {
  const cases = [one('1', 'CLOSED'), one('2', 'ANSWERED'), one('3', 'CLOSED'), one('4', 'OPEN')];
  expect(recentCases(cases).map(({ id }) => id)).toEqual(['2', '4', '1']);
  expect(recentCases([])).toEqual([]);
});

it('offers help after a rating that says something serious', () => {
  expect(complaintIn(['LATE', 'UNSAFE_DRIVING', 'RUDE'])).toEqual({ topic: 'UNSAFE_DRIVING' });
  expect(complaintIn(['RUDE'])).toEqual({});
  expect(complaintIn(['LATE', 'DIRTY_CAR'])).toBeNull();
});

describe('sending', () => {
  let keys = 0;
  const newKey = () => `key-${++keys}`;
  const failing = (code: string, status: number) => async () => Promise.reject(new ApiError({ status, code }));

  it('repeats the same words with the same key after a lost answer, and other words with a new one', async () => {
    const lost = await sendOnce({ text: 'My umbrella' }, null, { newKey, send: failing(NETWORK_ERROR, 0) });
    const { attempt } = lost as { attempt: Attempt<unknown> };
    const sent: string[] = [];
    const send = async ({ key }: Attempt<unknown>) => {
      sent.push(key);
      return talk;
    };
    expect(await sendOnce({ text: 'My umbrella' }, attempt, { newKey, send })).toEqual({ result: 'sent', conversation: talk });
    await sendOnce({ text: 'My black umbrella' }, attempt, { newKey, send });
    expect(sent[0]).toBe(attempt.key);
    expect(sent[1]).not.toBe(attempt.key);
  });

  it('starts anew after a refusal', async () => {
    expect(await sendOnce({ text: 'x' }, null, { newKey, send: failing('INVALID_STATE', 409) })).toMatchObject({ result: 'failed', attempt: null });
  });
});
