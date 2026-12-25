/**
 * What the driver does during a trip, sent in order (technical design §17, API specification §3.7).
 *
 * Each action is written to the phone with its id and time, shown as done, and sent when there is a network. Until the
 * server has answered, the same ids and the same content are sent again, so a lost answer never counts twice. Events go
 * in batches; ready, start and complete are requests of their own between them. A refused event does not stop the ones
 * behind it. A refused command does: without a start, everything after it would be refused for good.
 */
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { Completion, EventResult, RunEvent, RunEventDetail, RunRide } from '@/api/run-types';

import type { CommandType, RunStore, StoredAction } from './store';

const MAX_BATCH = 50;
const FIRST_RETRY_MS = 2_000;
const MAX_RETRY_MS = 15_000;

export interface QueuePorts {
  newId(): string;
  /** The server's clock, as well as this phone knows it. */
  now(): number;
  /** Where the vehicle was a moment ago, if known. */
  location(): { lat: number; lng: number } | undefined;
  sendEvents(rideId: string, events: RunEvent[]): Promise<{ results: EventResult[] }>;
  sendCommand(rideId: string, type: CommandType, key: string, at: string): Promise<RunRide | Completion>;
  rideStatus(rideId: string): Promise<RunRide['status']>;
  /** Something of this ride was answered: read it again. */
  onAnswered(rideId: string): void;
}

export const isCommand = (type: StoredAction['type']): type is CommandType => type === 'READY' || type === 'START' || type === 'COMPLETE';

/** Commands whose effect the ride already shows, whoever caused it. */
const FULFILLED: Record<CommandType, readonly RunRide['status'][]> = {
  READY: ['READY_TO_DEPART', 'IN_PROGRESS', 'COMPLETED'],
  START: ['IN_PROGRESS', 'COMPLETED'],
  COMPLETE: ['COMPLETED'],
};

/** No answer about the actions themselves: send the same again later. */
function undecided(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  const { status } = error.problem;
  return error.code === NETWORK_ERROR || error.code === 'REQUEST_IN_PROGRESS' || status >= 500 || [401, 408, 425, 429].includes(status);
}

const CASH: readonly StoredAction['type'][] = ['CASH_COLLECTED', 'CASH_NOT_COLLECTED'];

/** Tapped twice: the second one would be refused, although all is well. Cash may go back and forth. */
function repeats(actions: StoredAction[], detail: RunEventDetail): boolean {
  const same = actions.filter(({ state, type, event }) => {
    if (state === 'rejected' || !event) return false;
    if ('bookingId' in detail) {
      return 'bookingId' in event && event.bookingId === detail.bookingId && (type === detail.type || (CASH.includes(type) && CASH.includes(detail.type)));
    }
    return type === detail.type && 'stopSeq' in event && event.stopSeq === detail.stopSeq;
  });
  return same.at(-1)?.type === detail.type;
}

export function blockedBy(actions: StoredAction[]): StoredAction | undefined {
  return actions.find((action) => action.state === 'rejected' && isCommand(action.type));
}

export class RunQueue {
  private running: Promise<void> | null = null;
  private again = false;
  private timer: ReturnType<typeof setTimeout> | null = null;
  private failures = 0;
  /** Changes at sign-in and sign-out: an answer that arrives later belongs to nobody. */
  private epoch = 0;

  constructor(private readonly store: RunStore, private readonly ports: QueuePorts) {}

  /** Another request got through, or did not: a better sign than waiting for the next try. */
  networkSeen(online: boolean): void {
    this.store.setOffline(!online);
    if (online && this.failures > 0) void this.sync();
  }

  open(userId: string): void {
    this.reset();
    this.store.open(userId);
    void this.sync();
  }

  close(): void {
    this.reset();
    this.store.close();
  }

  clear(): void {
    this.reset();
    this.store.clear();
  }

  private reset(): void {
    this.epoch++;
    this.running = null;
    this.again = false;
    this.failures = 0;
    this.store.setOffline(false);
    this.wait(null);
  }

  /** Not confirmed by the server, over all trips. */
  unsent(): number {
    return this.store.all().reduce((sum, [, run]) => sum + run.actions.filter((action) => action.state === 'pending').length, 0);
  }

  /** The content is fixed here, `offline` included: the same id with another content would be refused. */
  record(rideId: string, detail: RunEventDetail): void {
    if (repeats(this.store.run(rideId).actions, detail)) return;
    const id = this.ports.newId();
    const at = new Date(this.ports.now()).toISOString();
    const location = this.ports.location();
    const event: RunEvent = {
      eventId: id,
      deviceRecordedAt: at,
      ...(this.store.offline() ? { offline: true } : {}),
      ...(location ? { location } : {}),
      ...detail,
    };
    this.store.add({ id, rideId, type: detail.type, at, event }, this.placeFor(rideId, detail));
    void this.sync();
  }

  command(rideId: string, type: CommandType): void {
    const open = this.store.run(rideId).actions.some((action) => action.type === type && action.state !== 'sent');
    // Tapped twice.
    if (open) return;
    this.store.add({ id: this.ports.newId(), rideId, type, at: new Date(this.ports.now()).toISOString() });
    void this.sync();
  }

  /** What puts a refused command right has to reach the server before that command is tried again. */
  private placeFor(rideId: string, detail: RunEventDetail): StoredAction | undefined {
    const blocked = blockedBy(this.store.run(rideId).actions);
    if (!blocked) return undefined;
    if (blocked.type === 'COMPLETE') return blocked;
    // Nobody can get off before the trip has started.
    if (detail.type === 'DROPPED_OFF') return undefined;
    return 'bookingId' in detail && blocked.bookingIds?.includes(detail.bookingId) ? blocked : undefined;
  }

  retry(action: StoredAction): void {
    this.store.renew(action, this.ports.newId());
    void this.sync();
  }

  /** The driver has read why these were refused. */
  dismiss(rideId: string, ids: string[]): void {
    this.store.remove(rideId, (action) => action.state === 'rejected' && ids.includes(action.id));
  }

  /** The trip can no longer be run (cancelled, or closed by staff): its actions would never be accepted. */
  giveUp(rideId: string): void {
    this.store.remove(rideId, () => true);
    this.ports.onAnswered(rideId);
  }

  private wait(ms: number | null): void {
    if (this.timer) clearTimeout(this.timer);
    this.timer = ms === null ? null : setTimeout(() => void this.sync(), ms);
  }

  /** Sends what is waiting. Safe to call at any time: only one run at once, and a call during it is not lost. */
  sync(): Promise<void> {
    if (this.running) {
      this.again = true;
      return this.running;
    }
    if (!this.store.owner) return Promise.resolve();
    const epoch = this.epoch;
    this.wait(null);
    const run = this.drain(epoch).finally(() => {
      if (this.epoch !== epoch) return;
      this.running = null;
      if (this.again) {
        this.again = false;
        // A failure has its own timer; asking again at once would only fail again.
        if (this.failures === 0) void this.sync();
      }
    });
    this.running = run;
    return run;
  }

  private async drain(epoch: number): Promise<void> {
    for (const [rideId] of this.store.all()) {
      let single = false;
      for (;;) {
        const actions = this.store.run(rideId).actions;
        const batch = nextBatch(actions, single ? 1 : MAX_BATCH);
        if (batch.length === 0) break;
        try {
          await this.send(rideId, batch, epoch);
          if (this.epoch !== epoch) return;
          this.failures = 0;
          this.store.setOffline(false);
        } catch (error) {
          if (this.epoch !== epoch) return;
          if (undecided(error)) {
            this.fail(error);
            return;
          }
          if (batch.length > 1) {
            // The whole batch was refused because of one of them: find it, so that the others still count.
            single = true;
            continue;
          }
          const code = (error as ApiError).code;
          this.store.answered(rideId, [{ id: batch[0].id, code, rejected: true }], Date.now());
        }
        this.ports.onAnswered(rideId);
      }
    }
  }

  private fail(error: unknown): void {
    this.store.setOffline(!(error instanceof ApiError) || error.code === NETWORK_ERROR);
    const asked = error instanceof ApiError ? (error.problem.retryAfterSeconds ?? 0) * 1000 : 0;
    this.wait(Math.max(asked, Math.min(MAX_RETRY_MS, FIRST_RETRY_MS * 2 ** this.failures)));
    this.failures++;
  }

  private async send(rideId: string, batch: StoredAction[], epoch: number): Promise<void> {
    const [first] = batch;
    if (isCommand(first.type)) {
      await this.sendCommand(rideId, first.type, first, epoch);
      return;
    }
    const { results } = await this.ports.sendEvents(rideId, batch.flatMap((action) => (action.event ? [action.event] : [])));
    if (this.epoch !== epoch) return;
    const given = new Map(results.map((result) => [result.eventId, result]));
    const answers = batch.flatMap((action) => {
      const result = given.get(action.id);
      return result ? [{ id: action.id, code: result.code ?? undefined, rejected: result.result === 'REJECTED' }] : [];
    });
    this.store.answered(rideId, answers, Date.now());
    // Left out of the answer: treated as not received.
    if (answers.length < batch.length) throw new Error('incomplete answer');
  }

  private async sendCommand(rideId: string, type: CommandType, action: StoredAction, epoch: number): Promise<void> {
    try {
      const answer = await this.ports.sendCommand(rideId, type, action.id, action.at);
      if (this.epoch !== epoch) return;
      if ('earnings' in answer) this.store.setCompletion(rideId, answer);
    } catch (error) {
      if (!(error instanceof ApiError) || undecided(error)) throw error;
      // The system makes rides ready by itself, and an old key may be forgotten: then the ride already says so.
      const done = error.code === 'INVALID_STATE' && FULFILLED[type].includes(await this.ports.rideStatus(rideId));
      if (this.epoch !== epoch) return;
      if (!done) {
        const bookingIds = error.problem.bookingIds;
        this.store.answered(rideId, [{ id: action.id, code: error.code, bookingIds, rejected: true }], Date.now());
        return;
      }
    }
    this.store.answered(rideId, [{ id: action.id, rejected: false }], Date.now());
  }
}

/** The next events together, or the next command alone; nothing past a refused command. */
export function nextBatch(actions: StoredAction[], max: number): StoredAction[] {
  const batch: StoredAction[] = [];
  for (const action of actions) {
    if (action.state === 'rejected' && isCommand(action.type)) break;
    if (action.state !== 'pending') continue;
    if (isCommand(action.type)) return batch.length > 0 ? batch : [action];
    batch.push(action);
    if (batch.length === max) break;
  }
  return batch;
}
