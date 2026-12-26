/**
 * The driver's running trips on this phone (technical design §17): what was done and not confirmed yet, in order, and
 * the last ride and manifest read, so that a whole trip works without a network. SQLite, because an action must
 * survive the app being closed the moment it is shown as done.
 *
 * A boarding code is kept only inside its unsent action and is wiped with the answer; `secure_delete` overwrites it in
 * the file. Everything belongs to one person: signing out removes it, and so does anybody else signing in.
 */
import { openDatabaseSync, type SQLiteDatabase } from 'expo-sqlite';

import type { Completion, LiveStop, Manifest, RunEvent, RunRide } from '@/api/run-types';

export type CommandType = 'READY' | 'START' | 'COMPLETE';

export interface StoredAction {
  /** eventId, or the idempotency key of a command. Never changes while the outcome is unknown. */
  id: string;
  rideId: string;
  position: number;
  type: CommandType | RunEvent['type'];
  /** Device time, corrected by the server's clock when that is known. */
  at: string;
  /** Exactly what is sent; absent for commands. */
  event?: RunEvent;
  state: 'pending' | 'sent' | 'rejected';
  code?: string;
  /** Bookings that keep a command from working. */
  bookingIds?: string[];
  answeredAt?: number;
}

export interface Snapshot {
  /** When it was asked for, by this phone: answers given to actions before that are contained in it. */
  requestedAt: number;
  /** Server clock minus this phone's. */
  offsetMs: number;
  ride: RunRide;
  manifest: Manifest;
  /** From `live`: places and expected times. The vehicle's position is not kept. */
  liveStops?: LiveStop[];
  /** How long to wait for missing riders at a stop, as staff have set it. */
  waitMinutes?: number;
}

export interface LocalRun {
  snapshot: Snapshot | null;
  actions: StoredAction[];
  completion: Completion | null;
}

interface ActionRow {
  id: string;
  ride_id: string;
  position: number;
  type: string;
  at: string;
  event: string | null;
  state: string;
  code: string | null;
  booking_ids: string | null;
  answered_at: number | null;
}

const SCHEMA = `
PRAGMA secure_delete = ON;
CREATE TABLE IF NOT EXISTS actions (
  id TEXT PRIMARY KEY, user_id TEXT NOT NULL, ride_id TEXT NOT NULL, position REAL NOT NULL, type TEXT NOT NULL,
  at TEXT NOT NULL, event TEXT, state TEXT NOT NULL, code TEXT, booking_ids TEXT, answered_at INTEGER);
CREATE TABLE IF NOT EXISTS runs (
  ride_id TEXT PRIMARY KEY, user_id TEXT NOT NULL, snapshot TEXT, completion TEXT);
`;

const ENDED: readonly RunRide['status'][] = ['COMPLETED', 'CANCELLED', 'NOT_OPERATED'];
export const hasEnded = (ride: Pick<RunRide, 'status'>) => ENDED.includes(ride.status);

const EMPTY: LocalRun = { snapshot: null, actions: [], completion: null };

function toAction(row: ActionRow): StoredAction {
  return {
    id: row.id,
    rideId: row.ride_id,
    position: row.position,
    type: row.type as StoredAction['type'],
    at: row.at,
    state: row.state as StoredAction['state'],
    ...(row.event ? { event: JSON.parse(row.event) as RunEvent } : {}),
    ...(row.code ? { code: row.code } : {}),
    ...(row.booking_ids ? { bookingIds: JSON.parse(row.booking_ids) as string[] } : {}),
    ...(row.answered_at ? { answeredAt: row.answered_at } : {}),
  };
}

function withoutSecret(event: RunEvent): RunEvent {
  if (event.type !== 'BOARDED') return event;
  const { code: _secret, ...rest } = event;
  return rest;
}

export class RunStore {
  private db: SQLiteDatabase | null = null;
  private userId: string | null = null;
  private runs = new Map<string, LocalRun>();
  private listeners = new Set<() => void>();
  private noNetwork = false;

  constructor(private readonly connect: () => SQLiteDatabase = () => openDatabaseSync('runs.db')) {}

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  private changed(): void {
    this.listeners.forEach((listener) => listener());
  }

  /** The last request about a trip did not get through. */
  offline = (): boolean => this.noNetwork;

  setOffline(offline: boolean): void {
    if (this.noNetwork === offline) return;
    this.noNetwork = offline;
    this.changed();
  }

  private database(): SQLiteDatabase {
    if (!this.db) {
      this.db = this.connect();
      this.db.execSync(SCHEMA);
    }
    return this.db;
  }

  get owner(): string | null {
    return this.userId;
  }

  /** Someone is signed in: what another person left goes. */
  open(userId: string): void {
    const db = this.database();
    db.withTransactionSync(() => {
      db.runSync('DELETE FROM actions WHERE user_id <> ?', userId);
      db.runSync('DELETE FROM runs WHERE user_id <> ?', userId);
    });
    this.userId = userId;
    this.runs.clear();
    for (const row of db.getAllSync<{ ride_id: string; snapshot: string | null; completion: string | null }>('SELECT * FROM runs')) {
      this.runs.set(row.ride_id, {
        snapshot: row.snapshot ? (JSON.parse(row.snapshot) as Snapshot) : null,
        completion: row.completion ? (JSON.parse(row.completion) as Completion) : null,
        actions: [],
      });
    }
    for (const row of db.getAllSync<ActionRow>('SELECT * FROM actions ORDER BY position')) {
      const run = this.run(row.ride_id);
      this.runs.set(row.ride_id, { ...run, actions: [...run.actions, toAction(row)] });
    }
    this.changed();
  }

  /**
   * The session ended without the person asking for it. Riders' names go; unsent actions (ids and codes only) wait for
   * the same person to sign in again, because nobody could be warned.
   */
  close(): void {
    this.userId = null;
    this.runs.clear();
    const db = this.database();
    db.withTransactionSync(() => {
      db.runSync('DELETE FROM runs');
      db.runSync("DELETE FROM actions WHERE state = 'sent'");
    });
    this.changed();
  }

  /** Signed out: nothing stays. */
  clear(): void {
    this.userId = null;
    this.runs.clear();
    const db = this.database();
    db.withTransactionSync(() => {
      db.runSync('DELETE FROM runs');
      db.runSync('DELETE FROM actions');
    });
    this.changed();
  }

  /** The same object until something about this ride changes. */
  run(rideId: string): LocalRun {
    return this.runs.get(rideId) ?? EMPTY;
  }

  all(): [rideId: string, run: LocalRun][] {
    return [...this.runs.entries()];
  }

  private update(rideId: string, patch: Partial<LocalRun>): void {
    this.runs.set(rideId, { ...this.run(rideId), ...patch });
    this.changed();
  }

  /** Written before it is shown. Throws when the phone cannot keep it. */
  add(action: Omit<StoredAction, 'position' | 'state'>, before?: StoredAction): void {
    if (!this.userId) throw new Error('nobody is signed in');
    const { actions } = this.run(action.rideId);
    const next = before ? actions.findIndex((a) => a.id === before.id) : -1;
    const previous = next < 0 ? actions[actions.length - 1] : actions[next - 1];
    const position = next < 0 ? (previous?.position ?? 0) + 1 : ((previous?.position ?? actions[next].position - 1) + actions[next].position) / 2;
    const stored: StoredAction = { ...action, position, state: 'pending' };
    this.database().runSync(
      'INSERT INTO actions (id, user_id, ride_id, position, type, at, event, state) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
      stored.id, this.userId, stored.rideId, position, stored.type, stored.at, stored.event ? JSON.stringify(stored.event) : null, stored.state,
    );
    this.update(action.rideId, { actions: [...actions, stored].sort((a, b) => a.position - b.position) });
  }

  /** The server has answered. The code has done its work and goes. */
  answered(rideId: string, answers: { id: string; code?: string; bookingIds?: string[]; rejected: boolean }[], now: number): void {
    const byId = new Map(answers.map((answer) => [answer.id, answer]));
    const { actions } = this.run(rideId);
    const next = actions.map((action): StoredAction => {
      const answer = byId.get(action.id);
      if (!answer) return action;
      return {
        ...action,
        ...(action.event ? { event: withoutSecret(action.event) } : {}),
        state: answer.rejected ? 'rejected' : 'sent',
        code: answer.code,
        bookingIds: answer.bookingIds,
        answeredAt: now,
      };
    });
    const db = this.database();
    db.withTransactionSync(() => {
      for (const action of next.filter((a) => byId.has(a.id))) {
        db.runSync(
          'UPDATE actions SET event = ?, state = ?, code = ?, booking_ids = ?, answered_at = ? WHERE id = ?',
          action.event ? JSON.stringify(action.event) : null, action.state, action.code ?? null,
          action.bookingIds ? JSON.stringify(action.bookingIds) : null, now, action.id,
        );
      }
    });
    this.update(rideId, { actions: next });
  }

  /** A refused command is tried again in its place, as a new request: the server repeats a refusal for the old key. */
  renew(action: StoredAction, id: string): void {
    this.database().runSync(
      "UPDATE actions SET id = ?, state = 'pending', code = NULL, booking_ids = NULL, answered_at = NULL WHERE id = ?",
      id, action.id,
    );
    const { actions } = this.run(action.rideId);
    this.update(action.rideId, {
      actions: actions.map((a) => (a.id === action.id ? { ...a, id, state: 'pending' as const, code: undefined, bookingIds: undefined, answeredAt: undefined } : a)),
    });
  }

  remove(rideId: string, gone: (action: StoredAction) => boolean): void {
    const { actions } = this.run(rideId);
    const removed = actions.filter(gone);
    if (removed.length === 0) return;
    const db = this.database();
    db.withTransactionSync(() => removed.forEach((action) => db.runSync('DELETE FROM actions WHERE id = ?', action.id)));
    this.update(rideId, { actions: actions.filter((action) => !removed.includes(action)) });
  }

  /** Of an ended trip only what is in memory stays, to show it: riders' names have no reason to be on the phone. */
  setSnapshot(rideId: string, snapshot: Snapshot): void {
    if (!this.userId) return;
    // Two reads can overlap; the older one knows less.
    if ((this.run(rideId).snapshot?.requestedAt ?? 0) > snapshot.requestedAt) return;
    this.save(rideId, 'snapshot', hasEnded(snapshot.ride) ? null : snapshot);
    this.update(rideId, { snapshot });
    this.remove(rideId, (action) => action.state === 'sent' && (action.answeredAt ?? Infinity) <= snapshot.requestedAt);
  }

  setCompletion(rideId: string, completion: Completion): void {
    if (!this.userId) return;
    this.save(rideId, 'completion', completion);
    this.update(rideId, { completion });
  }

  private save(rideId: string, column: 'snapshot' | 'completion', value: unknown): void {
    this.database().runSync(
      `INSERT INTO runs (ride_id, user_id, ${column}) VALUES (?, ?, ?) ON CONFLICT (ride_id) DO UPDATE SET ${column} = excluded.${column}`,
      rideId, this.userId, value ? JSON.stringify(value) : null,
    );
  }

  /** Trips of another day with nothing left to send. */
  forgetBefore(departure: number): void {
    for (const [rideId, run] of this.all()) {
      const departureAt = run.snapshot?.ride.departureAt ?? run.completion?.completedAt;
      if (run.actions.length > 0 || (departureAt && Date.parse(departureAt) >= departure)) continue;
      this.database().runSync('DELETE FROM runs WHERE ride_id = ?', rideId);
      this.runs.delete(rideId);
    }
  }
}
