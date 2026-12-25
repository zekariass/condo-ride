import type { SQLiteDatabase } from 'expo-sqlite';

import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Completion, EventResult, RunEvent, RunRide } from '@/api/run-types';

import { RunQueue, type QueuePorts } from '../queue';
import { RunStore, type CommandType } from '../store';
import { at, memoryDatabase, ride, RIDE, rider, snapshot } from './support';

const offline = () => new ApiError({ status: 0, code: NETWORK_ERROR });
const refusal = (code: string, extra = {}) => new ApiError({ status: 409, code, ...extra });
const APPLIED = (events: RunEvent[]): EventResult[] => events.map(({ eventId }) => ({ eventId, result: 'APPLIED' }));

type Sent = { kind: 'events'; events: RunEvent[] } | { kind: CommandType; key: string; at: string };

let db: SQLiteDatabase;
let store: RunStore;
let queue: RunQueue;
let sent: Sent[];
let serial: number;
let clock: number;
let events: (events: RunEvent[]) => Promise<{ results: EventResult[] }>;
let command: (type: CommandType, key: string) => Promise<RunRide | Completion>;
let status: RunRide['status'];
const onAnswered = jest.fn();

function newQueue(): RunQueue {
  const ports: QueuePorts = {
    newId: () => `id-${++serial}`,
    now: () => clock,
    location: () => undefined,
    sendEvents: (_ride, batch) => {
      sent.push({ kind: 'events', events: structuredClone(batch) });
      return events(batch);
    },
    sendCommand: (_ride, type, key, when) => {
      sent.push({ kind: type, key, at: when });
      return command(type, key);
    },
    rideStatus: async () => status,
    onAnswered,
  };
  return new RunQueue(store, ports);
}

const actions = () => store.run(RIDE).actions;
const states = () => actions().map((a) => `${a.type}:${a.state}`);
const board = (bookingId: string, code = '4821') => queue.record(RIDE, { type: 'BOARDED', bookingId, method: 'PIN', code });
/** Lets a sync that was started by an action finish. */
const settle = async () => {
  for (let i = 0; i < 30; i++) await Promise.resolve();
};
const raw = () => JSON.stringify(db.getAllSync('SELECT * FROM actions'));

beforeEach(() => {
  jest.useFakeTimers();
  db = memoryDatabase();
  store = new RunStore(() => db);
  sent = [];
  serial = 0;
  clock = Date.parse(at(0));
  status = 'READY_TO_DEPART';
  events = async (batch) => ({ results: APPLIED(batch) });
  command = async () => ride({ status: 'IN_PROGRESS' });
  onAnswered.mockClear();
  queue = newQueue();
  queue.open('u-1');
});
afterEach(() => {
  queue.clear();
  jest.useRealTimers();
});

describe('order', () => {
  it('sends events together and commands between them, as they were done', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    board('b');
    queue.command(RIDE, 'START');
    queue.record(RIDE, { type: 'ARRIVED_AT_STOP', stopSeq: 2 });
    queue.record(RIDE, { type: 'DEPARTED_STOP', stopSeq: 2 });
    await settle();
    sent = [];
    events = async (batch) => ({ results: APPLIED(batch) });

    await queue.sync();

    expect(sent.map((s) => (s.kind === 'events' ? s.events.map((e) => e.type) : s.kind))).toEqual([
      ['BOARDED', 'BOARDED'],
      'START',
      ['ARRIVED_AT_STOP', 'DEPARTED_STOP'],
    ]);
    expect(states().every((state) => state.endsWith(':sent'))).toBe(true);
  });

  it('puts at most 50 events in a batch', async () => {
    events = async () => Promise.reject(offline());
    for (let i = 0; i < 60; i++) queue.record(RIDE, { type: 'NO_SHOW', bookingId: `b-${i}` });
    await settle();
    sent = [];
    events = async (batch) => ({ results: APPLIED(batch) });
    await queue.sync();
    expect(sent.map((s) => s.kind === 'events' && s.events.length)).toEqual([50, 10]);
  });

  it('sends what was recorded while another batch was on its way', async () => {
    let release = () => {};
    events = (batch) => new Promise((resolve) => (release = () => resolve({ results: APPLIED(batch) })));
    board('a');
    await settle();
    board('b');
    release();
    await settle();
    release();
    await settle();
    expect(sent).toHaveLength(2);
    expect(states()).toEqual(['BOARDED:sent', 'BOARDED:sent']);
  });
});

describe('replay', () => {
  it('sends the same ids, times and content again when the answer was lost', async () => {
    const applied = new Set<string>();
    let lose = true;
    events = async (batch) => {
      const results = batch.map(({ eventId }): EventResult => ({ eventId, result: applied.has(eventId) ? 'DUPLICATE' : 'APPLIED' }));
      batch.forEach((e) => applied.add(e.eventId));
      if (lose) throw offline();
      return { results };
    };
    board('a');
    await settle();
    expect(states()).toEqual(['BOARDED:pending']);
    expect(store.offline()).toBe(true);

    lose = false;
    clock += 600_000;
    await jest.advanceTimersByTimeAsync(2_000);

    expect(sent).toHaveLength(2);
    expect(sent[1]).toEqual(sent[0]);
    expect(applied.size).toBe(1);
    expect(states()).toEqual(['BOARDED:sent']);
    expect(store.offline()).toBe(false);
  });

  it('goes on after the app was closed, with the same ids', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    await settle();
    const first = sent[0];

    store = new RunStore(() => db);
    queue = newQueue();
    events = async (batch) => ({ results: APPLIED(batch) });
    queue.open('u-1');
    await settle();

    expect(sent.at(-1)).toEqual(first);
    expect(states()).toEqual(['BOARDED:sent']);
  });

  it('keeps the key of a start whose answer was lost, and of a completion', async () => {
    for (const type of ['START', 'COMPLETE'] as const) {
      command = async () => Promise.reject(offline());
      queue.command(RIDE, type);
      await settle();
      command = async () => Promise.reject(new ApiError({ status: 409, code: 'REQUEST_IN_PROGRESS' }));
      await queue.sync();
      command = async () => ride({ status: 'IN_PROGRESS' });
      await queue.sync();
    }
    const keys = (type: CommandType) => sent.flatMap((s) => (s.kind === type ? [s.key] : []));
    expect(new Set(keys('START')).size).toBe(1);
    expect(keys('START')).toHaveLength(3);
    expect(new Set(keys('COMPLETE')).size).toBe(1);
    expect(keys('START')[0]).not.toBe(keys('COMPLETE')[0]);
  });

  it('marks as offline only what is recorded without a network, and never changes it later', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    await settle();
    board('b');
    await settle();
    events = async (batch) => ({ results: APPLIED(batch) });
    await queue.sync();
    const last = sent.at(-1);
    expect(last?.kind === 'events' && last.events.map((e) => e.offline)).toEqual([undefined, true]);
  });

  it('waits longer after each failure, and as long as the server asks', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    await settle();
    await jest.advanceTimersByTimeAsync(2_000);
    expect(sent).toHaveLength(2);
    await jest.advanceTimersByTimeAsync(3_900);
    expect(sent).toHaveLength(2);
    events = async () => Promise.reject(new ApiError({ status: 429, code: 'RATE_LIMITED', retryAfterSeconds: 60 }));
    await jest.advanceTimersByTimeAsync(100);
    expect(sent).toHaveLength(3);
    await jest.advanceTimersByTimeAsync(59_000);
    expect(sent).toHaveLength(3);
    await jest.advanceTimersByTimeAsync(1_000);
    expect(sent).toHaveLength(4);
  });

  it('treats an event missing from the answer as not received', async () => {
    events = async () => ({ results: [] });
    board('a');
    await settle();
    expect(states()).toEqual(['BOARDED:pending']);
  });
});

describe('refusals', () => {
  it('keeps the reason and goes on with the next events', async () => {
    events = async (batch) => ({
      results: batch.map((e) => (e.type === 'NO_SHOW' ? { eventId: e.eventId, result: 'REJECTED', code: 'GRACE_NOT_OVER' } : { eventId: e.eventId, result: 'APPLIED' })),
    });
    queue.record(RIDE, { type: 'NO_SHOW', bookingId: 'a' });
    board('b');
    await settle();
    expect(actions()).toMatchObject([{ state: 'rejected', code: 'GRACE_NOT_OVER' }, { state: 'sent' }]);
    queue.dismiss(RIDE, [actions()[0].id]);
    expect(states()).toEqual(['BOARDED:sent']);
  });

  it('knows a refusal again when its answer was lost', async () => {
    events = async (batch) => ({ results: batch.map((e) => ({ eventId: e.eventId, result: 'REJECTED', code: 'INVALID_STATE' })) });
    board('a');
    await settle();
    expect(actions()).toMatchObject([{ state: 'rejected', code: 'INVALID_STATE' }]);
  });

  it('does not take a flagged no-show for a refused one', async () => {
    events = async (batch) => ({ results: batch.map((e) => ({ eventId: e.eventId, result: 'APPLIED', flagged: true })) });
    queue.record(RIDE, { type: 'NO_SHOW', bookingId: 'a' });
    await settle();
    expect(states()).toEqual(['NO_SHOW:sent']);
  });

  it('finds the one event that makes the server refuse the whole batch', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    board('bad');
    board('c');
    await settle();
    events = async (batch) => {
      if (batch.some((e) => 'bookingId' in e && e.bookingId === 'bad')) throw new ApiError({ status: 400, code: 'VALIDATION_FAILED' });
      return { results: APPLIED(batch) };
    };
    await queue.sync();
    expect(actions().map((a) => a.state)).toEqual(['sent', 'rejected', 'sent']);
  });

  it('stops behind a refused start, sends what puts it right first, then starts with a new key', async () => {
    command = async () => Promise.reject(offline());
    queue.command(RIDE, 'START');
    queue.record(RIDE, { type: 'ARRIVED_AT_STOP', stopSeq: 2 });
    await settle();
    command = async () => Promise.reject(refusal('BOOKINGS_UNRESOLVED', { bookingIds: ['late'] }));
    await queue.sync();
    expect(states()).toEqual(['START:rejected', 'ARRIVED_AT_STOP:pending']);
    expect(actions()[0].bookingIds).toEqual(['late']);

    sent = [];
    queue.record(RIDE, { type: 'BOARDED', bookingId: 'late', method: 'MANUAL' });
    queue.record(RIDE, { type: 'BOARDED', bookingId: 'other', method: 'MANUAL' });
    await settle();
    expect(states()).toEqual(['BOARDED:sent', 'START:rejected', 'ARRIVED_AT_STOP:pending', 'BOARDED:pending']);

    command = async () => ride({ status: 'IN_PROGRESS' });
    const refusedKey = actions()[1].id;
    queue.retry(actions()[1]);
    await settle();
    expect(sent.map((s) => s.kind)).toEqual(['events', 'START', 'events']);
    expect(sent[1].kind === 'START' && sent[1].key).not.toBe(refusedKey);
    expect(states().every((state) => state.endsWith(':sent'))).toBe(true);
  });

  it('sends a drop-off only after a start that was refused at first', async () => {
    command = async () => Promise.reject(refusal('BOOKINGS_UNRESOLVED', { bookingIds: ['late'] }));
    queue.command(RIDE, 'START');
    await settle();
    queue.record(RIDE, { type: 'BOARDED', bookingId: 'late', method: 'MANUAL' });
    queue.record(RIDE, { type: 'CASH_COLLECTED', bookingId: 'late', amountMinor: 4500 });
    queue.record(RIDE, { type: 'DROPPED_OFF', bookingId: 'late' });
    await settle();
    expect(states()).toEqual(['BOARDED:sent', 'CASH_COLLECTED:sent', 'START:rejected', 'DROPPED_OFF:pending']);
  });

  it('does not send the same thing twice, but lets cash be corrected both ways', async () => {
    const cash = (paid: boolean) =>
      queue.record(RIDE, paid ? { type: 'CASH_COLLECTED', bookingId: 'a', amountMinor: 4500 } : { type: 'CASH_NOT_COLLECTED', bookingId: 'a' });
    board('a');
    board('a');
    board('b');
    [true, true, false, false, true].forEach(cash);
    await settle();
    expect(actions().map((a) => a.type)).toEqual(['BOARDED', 'BOARDED', 'CASH_COLLECTED', 'CASH_NOT_COLLECTED', 'CASH_COLLECTED']);
  });

  it('checks a rider in by hand, as a new event, after the code was refused', async () => {
    events = async (batch) => ({
      results: batch.map((e) => ({ eventId: e.eventId, ...(e.type === 'BOARDED' && e.method === 'PIN' ? { result: 'REJECTED', code: 'CODE_INVALID' } : { result: 'APPLIED' }) })),
    });
    board('a');
    await settle();
    queue.record(RIDE, { type: 'BOARDED', bookingId: 'a', method: 'MANUAL' });
    await settle();
    expect(states()).toEqual(['BOARDED:rejected', 'BOARDED:sent']);
    expect(actions()[0].id).not.toBe(actions()[1].id);
  });

  it('accepts that the system has already made the ride ready', async () => {
    command = async () => Promise.reject(refusal('INVALID_STATE'));
    queue.command(RIDE, 'READY');
    await settle();
    expect(states()).toEqual(['READY:sent']);
    queue.command(RIDE, 'START');
    await settle();
    expect(states()).toEqual(['READY:sent', 'START:rejected']);
  });

  it('gives up a trip that can no longer run', async () => {
    command = async () => Promise.reject(refusal('INVALID_STATE'));
    status = 'CANCELLED';
    queue.command(RIDE, 'START');
    board('a');
    await settle();
    queue.giveUp(RIDE);
    expect(actions()).toEqual([]);
    expect(raw()).toBe('[]');
  });
});

describe('what stays on the phone', () => {
  it('forgets the code of a rider with the answer, and keeps it until then', async () => {
    events = async () => Promise.reject(offline());
    board('a', '4821');
    await settle();
    expect(raw()).toContain('4821');
    events = async (batch) => ({ results: APPLIED(batch) });
    await queue.sync();
    expect(raw()).not.toContain('4821');
    expect(JSON.stringify(actions())).not.toContain('4821');
  });

  it('forgets the code of a refused check-in too', async () => {
    events = async (batch) => ({ results: batch.map((e) => ({ eventId: e.eventId, result: 'REJECTED', code: 'CODE_INVALID' })) });
    board('a', '4821');
    await settle();
    expect(states()).toEqual(['BOARDED:rejected']);
    expect(raw()).not.toContain('4821');
  });

  it('counts unsent actions and removes everything at sign-out', async () => {
    store.setSnapshot(RIDE, snapshot([rider('hana', 1, 4)]));
    events = async () => Promise.reject(offline());
    board('hana');
    queue.command(RIDE, 'START');
    await settle();
    expect(queue.unsent()).toBe(2);
    queue.clear();
    expect(raw()).toBe('[]');
    expect(db.getAllSync('SELECT * FROM runs')).toEqual([]);
    expect(queue.unsent()).toBe(0);
    sent = [];
    await jest.advanceTimersByTimeAsync(60_000);
    expect(sent).toEqual([]);
    expect(() => board('hana')).toThrow();
  });

  it('ignores an answer that arrives after the sign-out', async () => {
    let answer = () => {};
    events = (batch) => new Promise((resolve) => (answer = () => resolve({ results: APPLIED(batch) })));
    board('a');
    await settle();
    queue.clear();
    onAnswered.mockClear();
    answer();
    await settle();
    expect(raw()).toBe('[]');
    expect(onAnswered).not.toHaveBeenCalled();
  });

  it('keeps unsent actions, but no names, when the session ended by itself', async () => {
    store.setSnapshot(RIDE, snapshot([rider('hana', 1, 4)]));
    events = async () => Promise.reject(offline());
    board('booking-a');
    await settle();
    queue.close();
    expect(db.getAllSync('SELECT * FROM runs')).toEqual([]);
    events = async (batch) => ({ results: APPLIED(batch) });
    queue.open('u-1');
    await settle();
    expect(states()).toEqual(['BOARDED:sent']);
  });

  it('never sends the actions of one driver as another', async () => {
    events = async () => Promise.reject(offline());
    board('a');
    await settle();
    queue.close();
    sent = [];
    queue.open('u-2');
    await settle();
    expect(sent).toEqual([]);
    expect(raw()).toBe('[]');
  });

  it('drops answered actions once the trip was read again, and no riders of an ended trip', async () => {
    store.setSnapshot(RIDE, snapshot([rider('hana', 1, 4)]));
    board('hana');
    await settle();
    store.setSnapshot(RIDE, snapshot([], {}, { requestedAt: (actions()[0].answeredAt ?? 0) - 1 }));
    expect(states()).toEqual(['BOARDED:sent']);
    store.setSnapshot(RIDE, snapshot([rider('hana', 1, 4)], { status: 'COMPLETED' }, { requestedAt: actions()[0].answeredAt ?? 0 }));
    expect(actions()).toEqual([]);
    expect(JSON.stringify(db.getAllSync('SELECT * FROM runs'))).not.toContain('hana');
    expect(store.run(RIDE).snapshot?.ride.status).toBe('COMPLETED');
  });
});
