import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Repeat } from '@/api/repeat-types';

import { bodyOf } from '../days';
import { startRepeat, type RepeatAttempt, type RepeatPorts } from '../submit';
import { etb, preview, repeat } from './support';

const BODY = bodyOf(preview(), { days: null, until: null });
const OTHER = bodyOf(preview(), { days: [1], until: null });
const lost = () => new ApiError({ status: 0, code: NETWORK_ERROR });
const refused = (code: string, recurringBookingId?: string) => new ApiError({ status: 409, code, recurringBookingId });

/** A phone that remembers, and a server that answers in turn. */
function world(answers: (Repeat | Error)[], there: Repeat[] | Error = []) {
  const sent: { key: string; rememberedFirst: boolean }[] = [];
  let stored: RepeatAttempt | null = null;
  let keys = 0;
  const ports: RepeatPorts = {
    newKey: () => `key-${++keys}`,
    remember: (attempt) => {
      stored = attempt && (JSON.parse(JSON.stringify(attempt)) as RepeatAttempt);
    },
    send: async ({ key }) => {
      sent.push({ key, rememberedFirst: stored?.key === key });
      const answer = answers.shift()!;
      if (answer instanceof Error) throw answer;
      return answer;
    },
    list: async () => {
      if (there instanceof Error) throw there;
      return there;
    },
  };
  return { ports, sent, stored: () => stored };
}

it('has the key on the phone before the request leaves', async () => {
  const { ports, sent } = world([repeat()]);
  await expect(startRepeat(BODY, null, ports)).resolves.toMatchObject({ result: 'started', repeat: { id: 'one' } });
  expect(sent).toEqual([{ key: 'key-1', rememberedFirst: true }]);
});

it('sends nothing when the key cannot be written', async () => {
  const { ports, sent } = world([repeat()]);
  ports.remember = () => {
    throw new Error('disk full');
  };
  await expect(startRepeat(BODY, null, ports)).rejects.toThrow('disk full');
  expect(sent).toEqual([]);
});

it('uses the same key again after a lost answer, also when the app was closed', async () => {
  const { ports, sent, stored } = world([lost(), repeat()]);
  await expect(startRepeat(BODY, null, ports)).resolves.toMatchObject({ result: 'failed', attempt: { key: 'key-1' } });
  await expect(startRepeat(BODY, stored(), ports)).resolves.toMatchObject({ result: 'started' });
  expect(sent.map(({ key }) => key)).toEqual(['key-1', 'key-1']);
});

describe('when something else is chosen after a lost answer', () => {
  const pending = { key: 'old', body: BODY };
  it('first looks whether the earlier try had worked', async () => {
    const { ports, sent } = world([], [repeat({ id: 'made' })]);
    await expect(startRepeat(OTHER, pending, ports)).resolves.toEqual({ result: 'earlier', id: 'made' });
    expect(sent).toEqual([]);
  });
  it('sends the new choice with a new key when it had not', async () => {
    const { ports, sent } = world([repeat()]);
    await expect(startRepeat(OTHER, pending, ports)).resolves.toMatchObject({ result: 'started' });
    expect(sent[0].key).toBe('key-1');
  });
  it('sends nothing while that cannot be found out', async () => {
    const { ports, sent } = world([], lost());
    await expect(startRepeat(OTHER, pending, ports)).resolves.toMatchObject({ result: 'failed', attempt: pending });
    expect(sent).toEqual([]);
  });
  it('does not mind a try for another driver', async () => {
    const { ports, sent } = world([repeat()]);
    await startRepeat(BODY, { key: 'old', body: { ...BODY, scheduleId: 's-2' } }, ports);
    expect(sent[0].key).toBe('key-1');
  });
});

it('asks again and forgets the key when the time or price has changed', async () => {
  const { ports, stored } = world([refused('QUOTE_CHANGED')]);
  await expect(startRepeat({ ...BODY, agreedPayable: etb(4000) }, null, ports)).resolves.toEqual({ result: 'changed' });
  expect(stored()).toBeNull();
});

it('tells one repeated elsewhere from an earlier try of its own', async () => {
  await expect(startRepeat(BODY, null, world([refused('ALREADY_REPEATED', 'x')]).ports)).resolves.toEqual({ result: 'already', id: 'x' });
  await expect(startRepeat(BODY, { key: 'old', body: BODY }, world([refused('ALREADY_REPEATED', 'x')]).ports)).resolves.toEqual({ result: 'earlier', id: 'x' });
  await expect(startRepeat(BODY, null, world([refused('ALREADY_REPEATED')]).ports)).resolves.toEqual({ result: 'already', id: null });
});
