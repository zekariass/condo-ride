/**
 * DEVELOPMENT ONLY. A small stand-in for the endpoints that run a ride (M3c contract), one trip at a time. It keeps the
 * state a server would, so that the real queue, checks and screens can be followed from a link. Reached only through
 * src/dev. The key pair is the public test vector of RFC 8032, so the QR codes are genuine for this stand-in only.
 */
import { ed25519 } from '@noble/curves/ed25519.js';
import { hexToBytes, utf8ToBytes } from '@noble/hashes/utils.js';

import type { DriverRide } from '@/api/ride-types';
import type { EventResult, JoinRequest, ManifestPassenger, RunEvent, RunRide } from '@/api/run-types';
import { pinCheckOf } from '@/running/boarding';

import { settleTrip } from './earnings-answers';

const RUN_SCENARIOS = [
  /** Published, an hour or less to go. */
  'ahead',
  /** Too early to set off. */
  'early',
  /** On the way to the first stop. */
  'ready',
  /** At the first stop: waiting, nobody checked in / waiting time over, one checked in. */
  'boarding',
  'waited',
  /** On the way to the second stop. */
  'driving',
  /** Two riders ask to join. */
  'request',
  /** A request whose stop is too close by the time the driver accepts. */
  'gone',
  /** Halfway: one gets on, one gets off. */
  'stop',
  /** At the last stop: cash still open / all done. */
  'last',
  'done',
  'conditional',
  'cancelled',
] as const;
type Name = (typeof RUN_SCENARIOS)[number];

/** `noCash`: accepting is refused for now. `offline`: nothing gets through. `lost`: actions arrive, answers do not. `refuse`: check-ins are refused. */
type Trouble = 'offline' | 'lost' | 'refuse' | 'unresolved' | 'noCash' | null;

const SECRET = hexToBytes('9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60');
const MINUTE = 60_000;
const GRACE = 3 * MINUTE;
const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });

const PLACES: [id: string, en: string, am: string, minutes: number, lat: number, lng: number][] = [
  ['p-ayat', 'Ayat Gate 2', 'አያት በር 2', 0, 9.0227, 38.8745],
  ['p-ayat-sq', 'Ayat Square', 'አያት አደባባይ', 6, 9.0209, 38.8621],
  ['p-cmc', 'CMC Michael', 'ሲኤምሲ ሚካኤል', 16, 9.0206, 38.8433],
  ['p-megenagna', 'Megenagna', 'መገናኛ', 26, 9.0203, 38.8019],
  ['p-meskel', 'Meskel Square', 'መስቀል አደባባይ', 40, 9.0105, 38.7612],
];

interface Rider extends ManifestPassenger {
  pin: string;
}

let name: Name | null = null;
let trouble: Trouble = null;
let ride: RunRide;
let riders: Rider[] = [];
let requests: JoinRequest[] = [];
let results = new Map<string, EventResult>();
let departs = 0;
let live: Map<number, { arrivedAt?: string; departedAt?: string }>;

const iso = (at: number) => new Date(at).toISOString();
export const runIsOn = () => name !== null;

function base64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Who is on the trip that is on. */
export const ridersOn = () => (name === null ? [] : riders.map(({ bookingId, firstName }) => ({ bookingId, firstName: firstName ?? null })));

/** What the rider's phone would show. */
export function passOf(firstName: string): { bookingId: string; pin: string; qr: string } | null {
  const rider = riders.find((r) => r.firstName === firstName);
  if (!rider) return null;
  const pass = { b: rider.bookingId, r: ride.id, s: rider.seats, exp: Math.round(Date.parse(ride.arrivalAt) / 1000) + 3 * 3600 };
  const text = `v1.${base64Url(utf8ToBytes(JSON.stringify(pass)))}`;
  return { bookingId: rider.bookingId, pin: rider.pin, qr: `${text}.${base64Url(ed25519.sign(utf8ToBytes(text), SECRET))}` };
}

function rider(n: number, firstName: string, pin: string, pickupSeq: number, dropoffSeq: number, extra: Partial<Rider> = {}): Rider {
  const bookingId = `44444444-4444-4444-8444-00000000000${n}`;
  return {
    bookingId,
    code: `CR-7KQ${n}M`,
    firstName,
    seats: 1,
    status: 'CONFIRMED',
    participationType: 'ADVANCE',
    pickupSeq,
    dropoffSeq,
    payable: etb(4500),
    paymentMethod: 'CASH',
    cashCollectionStatus: 'PENDING',
    pickupAt: iso(departs + PLACES[pickupSeq - 1][3] * MINUTE - (extra.blockPickup ? 4 * MINUTE : 0)),
    pickupSurcharge: etb(0),
    pin,
    pinCheck: pinCheckOf(bookingId, pin),
    ...extra,
  };
}

/** Minutes from now to the planned departure. */
const DEPARTS_IN: Record<Name, number> = {
  ahead: 25, early: 180, ready: 12, boarding: 1, waited: -5, driving: -4, request: -4, gone: -4, stop: -28, last: -42, done: -42, conditional: 150, cancelled: 25,
};
const STATUS: Partial<Record<Name, RunRide['status']>> = {
  ready: 'READY_TO_DEPART', boarding: 'READY_TO_DEPART', waited: 'READY_TO_DEPART', driving: 'IN_PROGRESS', request: 'IN_PROGRESS', gone: 'IN_PROGRESS',
  stop: 'IN_PROGRESS', last: 'IN_PROGRESS', done: 'IN_PROGRESS', cancelled: 'CANCELLED',
};
/** Stops left behind, and the one the vehicle stands at. */
const POSITION: Partial<Record<Name, [behind: number, at: number | null]>> = {
  boarding: [0, 1], waited: [0, 1], driving: [1, null], request: [1, null], gone: [1, null], stop: [3, 4], last: [4, 5], done: [4, 5],
};

function reset(next: Name): void {
  name = next;
  results = new Map();
  const now = Date.now();
  const departure = now + DEPARTS_IN[next] * MINUTE;
  departs = departure;
  const [behind, at] = POSITION[next] ?? [0, null];
  live = new Map();
  PLACES.forEach(([, , , minutes], i) => {
    const seq = i + 1;
    const planned = departure + minutes * MINUTE;
    if (seq <= behind) live.set(seq, { arrivedAt: iso(planned - MINUTE), departedAt: iso(planned + MINUTE) });
    if (seq === at) live.set(seq, { arrivedAt: iso(next === 'waited' ? now - 6 * MINUTE : now - MINUTE) });
  });
  const boarded = (minutes: number, cash: ManifestPassenger['cashCollectionStatus'] = 'COLLECTED'): Partial<Rider> => ({
    status: 'BOARDED',
    boardedAt: iso(departure + minutes * MINUTE),
    cashCollectionStatus: cash,
  });
  const moving = behind > 0;
  riders = [
    rider(1, 'Hana', '7312', 1, 5, next === 'waited' ? boarded(-1, 'PENDING') : moving ? boarded(-1, next === 'last' ? 'PENDING' : 'COLLECTED') : {}),
    rider(2, 'Samuel', '4821', 1, 5, { blockPickup: { label: 'Site 2, Blk 14', location: { lat: 9.0249, lng: 38.8733 } }, payable: etb(5500), pickupSurcharge: etb(1000), ...(moving ? boarded(0) : {}) }),
    rider(3, 'Yonas', '9034', 2, 4, { payable: etb(3500), ...(behind > 1 ? boarded(7, next === 'stop' ? 'PENDING' : 'COLLECTED') : {}), ...(behind > 3 ? { status: 'COMPLETED', droppedOffAt: iso(now - 10 * MINUTE) } : {}) }),
    ...(next === 'stop' ? [rider(4, 'Meron', '5560', 4, 5, { payable: etb(2500), participationType: 'EN_ROUTE' })] : []),
  ];
  const stop = (i: number) => ({ seq: i + 1, placeId: PLACES[i][0], nameEn: PLACES[i][1], nameAm: PLACES[i][2] });
  requests =
    next === 'request' || next === 'gone'
      ? [
          { bookingId: '44444444-4444-4444-8444-000000000008', firstName: 'Meron', seats: 1, pickup: stop(2), dropoff: stop(4), payable: etb(3500), paymentMethod: 'CASH', stopsAway: 2, estimatedPickupAt: iso(now + 8 * MINUTE), expiresAt: iso(now + 102_000) },
          { bookingId: '44444444-4444-4444-8444-000000000009', firstName: 'Dawit', seats: 2, pickup: stop(3), dropoff: stop(4), payable: etb(5000), paymentMethod: 'CASH', stopsAway: 3, estimatedPickupAt: iso(now + 18 * MINUTE), expiresAt: iso(now + 118_000) },
        ]
      : [];
  ride = {
    id: 'run',
    status: STATUS[next] ?? 'PUBLISHED',
    route: { id: 'r-12', code: 'R-12', nameEn: 'Ayat → Meskel Square', nameAm: 'አያት → መስቀል አደባባይ', directionType: 'OUTBOUND' },
    routeVersionId: 'r-12-v1',
    vehicle: { id: '11111111-1111-4111-8111-111111111111', categoryCode: 'CAR', make: 'Toyota', model: 'Vitz', plate: '3 AA B45123' },
    departureAt: iso(departure),
    arrivalAt: iso(departure + 40 * MINUTE),
    bookingCutoffAt: iso(departure - 10 * MINUTE),
    seatsTotal: 4,
    seatsBooked: 3,
    stops: [],
    segments: PLACES.slice(1).map((_, i) => ({ seq: i + 1, startSeq: i + 1, endSeq: i + 2, capacitySeats: 4, seatsReserved: [2, 3, 3, 2][i] })),
    paymentMethods: ['CASH'],
    enRouteBookingEnabled: true,
    blockPickupEnabled: true,
    departureCommitment: next === 'conditional' ? 'CONDITIONAL' : 'GUARANTEED',
    ...(next === 'conditional' ? { minimumPassengers: 4, conditionalDeadlineAt: iso(departure - 60 * MINUTE) } : {}),
    farePerSeatFullRoute: etb(4500),
    publishedAt: iso(now - 24 * 60 * MINUTE),
    canReady: false,
    canStart: false,
  };
}

function rideNow(): RunRide {
  const toGo = Date.parse(ride.departureAt) - Date.now();
  return {
    ...ride,
    canReady: ride.status === 'PUBLISHED' && toGo <= 60 * MINUTE,
    canStart: ride.status === 'READY_TO_DEPART' && toGo <= 10 * MINUTE,
    stops: PLACES.map(([placeId, nameEn, nameAm, minutes], i) => {
      const planned = iso(Date.parse(ride.departureAt) + minutes * MINUTE);
      return { seq: i + 1, placeId, nameEn, nameAm, plannedArrivalAt: planned, plannedDepartureAt: planned, pickup: i < PLACES.length - 1, dropoff: i > 0, ...live.get(i + 1) };
    }),
  };
}

function apply(event: RunEvent): EventResult {
  const applied: EventResult = { eventId: event.eventId, result: 'APPLIED' };
  const refuse = (code: NonNullable<EventResult['code']>): EventResult => ({ eventId: event.eventId, result: 'REJECTED', code });
  if (event.type === 'ARRIVED_AT_STOP') {
    live.set(event.stopSeq, { arrivedAt: event.deviceRecordedAt, ...live.get(event.stopSeq) });
    return applied;
  }
  if ((event.type === 'DEPARTED_STOP' || event.type === 'DROPPED_OFF') && ride.status !== 'IN_PROGRESS') return refuse('INVALID_STATE');
  if (event.type === 'DEPARTED_STOP') {
    for (let seq = 1; seq <= event.stopSeq; seq++) live.set(seq, { departedAt: event.deviceRecordedAt, ...live.get(seq) });
    return applied;
  }
  const found = riders.find((r) => r.bookingId === event.bookingId);
  if (!found) return refuse('NOT_FOUND');
  switch (event.type) {
    case 'BOARDED':
      if (trouble === 'refuse' && event.method !== 'MANUAL') return refuse('CODE_INVALID');
      if (found.status !== 'CONFIRMED') return refuse('INVALID_STATE');
      Object.assign(found, { status: 'BOARDED', boardedAt: event.deviceRecordedAt });
      return applied;
    case 'NO_SHOW':
      if (found.status !== 'CONFIRMED') return refuse('INVALID_STATE');
      found.status = 'NO_SHOW';
      return applied;
    case 'DROPPED_OFF':
      if (found.cashCollectionStatus === 'PENDING') return refuse('CASH_NOT_RECORDED');
      Object.assign(found, { status: 'COMPLETED', droppedOffAt: event.deviceRecordedAt });
      return applied;
    case 'CASH_COLLECTED':
    case 'CASH_NOT_COLLECTED':
      if (found.status !== 'BOARDED' && found.status !== 'COMPLETED') return refuse('INVALID_STATE');
      if (found.cashCollectionStatus === (event.type === 'CASH_COLLECTED' ? 'COLLECTED' : 'NOT_COLLECTED')) return refuse('INVALID_STATE');
      found.cashCollectionStatus = event.type === 'CASH_COLLECTED' ? 'COLLECTED' : 'NOT_COLLECTED';
      return applied;
  }
}

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string, extra = {}) => json({ status, code, ...extra }, status);

function command(action: string): Response {
  if (action === 'ready') ride.status = 'READY_TO_DEPART';
  if (action === 'operate-anyway') ride.operateAnyway = true;
  if (action === 'start') {
    const open = trouble === 'unresolved' ? riders.slice(1, 2) : riders.filter((r) => r.status === 'CONFIRMED' && r.pickupSeq === 1);
    if (open.length > 0) {
      open.forEach((r) => (r.status = 'CONFIRMED'));
      trouble = null;
      return problem(409, 'BOOKINGS_UNRESOLVED', { bookingIds: open.map((r) => r.bookingId) });
    }
    ride.status = 'IN_PROGRESS';
    live.set(1, { arrivedAt: iso(Date.now()), ...live.get(1), departedAt: iso(Date.now()) });
  }
  if (action !== 'complete') return json(rideNow());
  ride.status = 'COMPLETED';
  const paid = riders.filter((r) => r.cashCollectionStatus === 'COLLECTED').reduce((sum, r) => sum + r.payable.amountMinor, 0);
  // Of coming to the block nothing is taken.
  const surcharges = riders.filter((r) => r.cashCollectionStatus === 'COLLECTED').reduce((sum, r) => sum + (r.pickupSurcharge?.amountMinor ?? 0), 0);
  const charged = (paid - surcharges) / 10;
  const settled = settleTrip(paid, charged);
  const commission = charged - (settled?.waived.amountMinor ?? 0);
  const seats = (...of: string[]) => riders.filter((r) => of.includes(r.status)).reduce((sum, r) => sum + r.seats, 0);
  return json({
    rideId: ride.id, status: 'COMPLETED', completedAt: iso(Date.now()), passengers: seats('BOARDED', 'COMPLETED'), noShows: seats('NO_SHOW'),
    earnings: { cashFares: etb(paid), digitalFares: etb(0), commission: etb(commission), pickupSurcharges: etb(surcharges), net: etb(paid - commission) },
    commissionStatus: settled,
  });
}

/** Null: not a request about the running trip, or no scenario chosen. */
export async function answerRun(request: Request): Promise<Response | null> {
  if (!name) return null;
  const { pathname, searchParams } = new URL(request.url);
  const [, action = ''] = /^\/v1\/driver\/rides\/run(?:\/([a-z-]+))?$/.exec(pathname) ?? [];
  // Chats have answers of their own (contact-answers.ts).
  if (pathname.endsWith('/contacts')) return null;
  const mine = pathname.startsWith('/v1/driver/rides/run') || pathname === '/v1/rides/run/live' || pathname === '/v1/driver/locations' || pathname.startsWith('/v1/driver/bookings/');
  const list = pathname === '/v1/driver/rides' && request.method === 'GET';
  if (!mine && !list) return null;
  await new Promise((resolve) => setTimeout(resolve, 300));
  if (trouble === 'offline') throw new TypeError('Network request failed');

  if (list) {
    const ahead = !['COMPLETED', 'CANCELLED', 'NOT_OPERATED'].includes(ride.status);
    return json({ items: (searchParams.get('scope') === 'upcoming') === ahead ? [rideNow() as DriverRide] : [] });
  }
  if (pathname === '/v1/driver/locations') {
    const { points } = (await request.clone().json()) as { points: unknown[] };
    console.info(`run fixture: ${points.length} position(s) received`);
    return new Response(null, { status: 204 });
  }
  if (pathname === '/v1/rides/run/live') {
    const stops = rideNow().stops;
    const next = stops.find((s) => !s.departedAt && !s.arrivedAt);
    // Two minutes to the next stop, then as planned.
    const late = next ? Date.now() + 2 * MINUTE - Date.parse(next.plannedArrivalAt) : 0;
    const running = ride.status === 'IN_PROGRESS' || ride.status === 'READY_TO_DEPART';
    return json({
      rideId: ride.id,
      status: ride.status,
      waitMinutes: GRACE / MINUTE,
      serverTime: iso(Date.now()),
      stops: stops.map((s, i) => ({
        seq: s.seq, placeId: s.placeId, nameEn: s.nameEn, nameAm: s.nameAm, plannedAt: s.plannedDepartureAt, location: { lat: PLACES[i][4], lng: PLACES[i][5] },
        approximate: false, passed: !!s.departedAt, ...live.get(s.seq),
        ...(running && !s.arrivedAt && !s.departedAt ? { eta: iso(Date.parse(s.plannedArrivalAt) + Math.max(0, late)) } : {}),
        ...(s.arrivedAt && !s.departedAt ? { waitsUntil: iso(Math.max(Date.parse(s.arrivedAt), Date.parse(s.plannedDepartureAt)) + GRACE) } : {}),
      })),
    });
  }
  const [, bookingId, answer] = /^\/v1\/driver\/bookings\/([^/]+)\/(accept|reject)$/.exec(pathname) ?? [];
  if (bookingId) {
    const asked = requests.find((r) => r.bookingId === bookingId);
    if (asked && answer === 'accept' && trouble === 'noCash') return problem(409, 'CASH_NOT_AVAILABLE');
    requests = requests.filter((r) => r !== asked);
    if (!asked) return problem(409, 'INVALID_STATE');
    if (answer === 'reject') return json({ bookingId, status: 'REJECTED' });
    if (name === 'gone') return problem(409, 'PICKUP_NOT_REACHABLE');
    riders.push({ ...rider(8, asked.firstName ?? '', '1111', asked.pickup.seq, asked.dropoff.seq), bookingId, seats: asked.seats, payable: asked.payable, participationType: 'EN_ROUTE' });
    ride.seatsBooked = Math.min(4, ride.seatsBooked + asked.seats);
    return json({ bookingId, status: 'CONFIRMED' });
  }

  if (request.method === 'GET') {
    if (action === 'requests') return json({ serverTime: iso(Date.now()), items: requests.filter((r) => Date.parse(r.expiresAt) > Date.now()) });
    if (action === 'manifest') {
      return json({
        rideId: ride.id, status: ride.status, generatedAt: iso(Date.now()), publicKey: base64Url(ed25519.getPublicKey(SECRET)),
        stops: rideNow().stops.map((s) => ({ seq: s.seq, placeId: s.placeId, nameEn: s.nameEn, nameAm: s.nameAm, plannedAt: s.plannedDepartureAt, pickup: s.pickup, dropoff: s.dropoff })),
        passengers: riders.map(({ pin: _pin, ...shown }) => shown),
      });
    }
    return json(rideNow());
  }
  if (action === 'events') {
    const { events } = (await request.clone().json()) as { events: RunEvent[] };
    const answers = events.map((event) => {
      const known = results.get(event.eventId);
      if (known) return { ...known, result: known.result === 'REJECTED' ? 'REJECTED' : 'DUPLICATE' };
      const result = apply(event);
      results.set(event.eventId, result);
      return result;
    });
    if (trouble === 'lost') throw new TypeError('Network request failed');
    return json({ results: answers });
  }
  if (action === 'cancel') {
    ride.status = 'CANCELLED';
    return json(rideNow());
  }
  return command(action);
}

export function chooseRun(next: string): boolean {
  if (next === 'off') name = null;
  else if ((RUN_SCENARIOS as readonly string[]).includes(next)) reset(next as Name);
  else return false;
  return true;
}

export function chooseTrouble(next: string): void {
  trouble = next === 'none' ? null : (next as Trouble);
}
