/** A real SQLite behind the few calls of expo-sqlite that the store uses, and a small trip to run. */
import type { SQLiteDatabase } from 'expo-sqlite';

import type { Manifest, ManifestPassenger, RunRide } from '@/api/run-types';

import type { Snapshot } from '../store';

type Value = string | number | null;
interface NodeDatabase {
  exec(sql: string): void;
  prepare(sql: string): { run(...params: Value[]): unknown; all(...params: Value[]): unknown[] };
}
const { DatabaseSync } = jest.requireActual<{ DatabaseSync: new (path: string) => NodeDatabase }>('node:sqlite');

export function memoryDatabase(): SQLiteDatabase {
  const db = new DatabaseSync(':memory:');
  return {
    execSync: (sql: string) => db.exec(sql),
    runSync: (sql: string, ...params: Value[]) => db.prepare(sql).run(...params),
    getAllSync: (sql: string, ...params: Value[]) => db.prepare(sql).all(...params),
    withTransactionSync(task: () => void) {
      db.exec('BEGIN');
      task();
      db.exec('COMMIT');
    },
  } as unknown as SQLiteDatabase;
}

export const RIDE = 'ride-1';
export const DEPARTURE = Date.parse('2026-12-28T04:30:00Z');
export const at = (minutes: number) => new Date(DEPARTURE + minutes * 60_000).toISOString();

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });

const STOPS = [
  { seq: 1, name: 'Ayat', minutes: 0, pickup: true, dropoff: false },
  { seq: 2, name: 'CMC', minutes: 10, pickup: true, dropoff: true },
  { seq: 3, name: 'Megenagna', minutes: 25, pickup: true, dropoff: true },
  { seq: 4, name: 'Meskel', minutes: 40, pickup: false, dropoff: true },
];

export function ride(extra: Partial<RunRide> = {}): RunRide {
  return {
    id: RIDE,
    status: 'READY_TO_DEPART',
    departureAt: at(0),
    arrivalAt: at(40),
    vehicle: { id: 'v', categoryCode: 'CAR', make: 'Toyota', model: 'Vitz', plate: '3 AA B1' },
    stops: STOPS.map((s) => ({
      seq: s.seq,
      placeId: `p-${s.seq}`,
      nameEn: s.name,
      nameAm: s.name,
      plannedArrivalAt: at(s.minutes),
      plannedDepartureAt: at(s.minutes),
      pickup: s.pickup,
      dropoff: s.dropoff,
    })),
    ...extra,
  } as RunRide;
}

export function rider(bookingId: string, pickupSeq: number, dropoffSeq: number, extra: Partial<ManifestPassenger> = {}): ManifestPassenger {
  return {
    bookingId,
    code: `CR-${bookingId}`,
    firstName: bookingId,
    seats: 1,
    status: 'CONFIRMED',
    participationType: 'ADVANCE',
    pickupSeq,
    dropoffSeq,
    payable: etb(4500),
    paymentMethod: 'CASH',
    cashCollectionStatus: 'PENDING',
    pickupAt: at(0),
    pickupSurcharge: etb(0),
    pinCheck: '',
    ...extra,
  };
}

export function snapshot(passengers: ManifestPassenger[], rideExtra: Partial<RunRide> = {}, extra: Partial<Snapshot> = {}): Snapshot {
  const r = ride(rideExtra);
  const manifest: Manifest = { rideId: RIDE, status: r.status, generatedAt: at(-20), publicKey: '', stops: [], passengers };
  return { requestedAt: 1, offsetMs: 0, ride: r, manifest, ...extra };
}
