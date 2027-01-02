/**
 * DEVELOPMENT ONLY. A small stand-in for the ride endpoints (M3a contract, "Rides"), with sample routes and fares, to
 * look at every state of the driver's trips. Reached only through src/dev, so it is not in production bundles.
 */
import type {
  DriverRide,
  EarningsEstimate,
  NewRide,
  NewSchedule,
  RideDraft,
  Route,
  Schedule,
  SchedulePatch,
} from '@/api/ride-types';
import { addDays, addisInstant, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

const SCENARIOS = [
  /** Trips today and later, past ones, repeating ones. */
  'busy',
  'none',
  /** Publishing is refused. */
  'conflict',
  'ineligible',
  'seats',
  'nofare',
  'changed',
  /** The first request never arrives; the next one does. */
  'offline',
  /** The first request arrives, but its answer is lost. */
  'lost',
  'noroutes',
  /** Nothing can be read. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const BUFFER_MS = 15 * 60_000;
const FARE = 4500;
const COMMISSION_BPS = 1000;

/** What the platform has switched on. */
const WAYS = {
  both: { online: true, cash: true },
  online: { online: true, cash: false },
  cash: { online: false, cash: true },
  none: { online: false, cash: false },
};
let ways = WAYS.both;

/** `pay=both|online|cash|none` in a link. */
export function choosePay(name: string): void {
  ways = WAYS[name as keyof typeof WAYS] ?? WAYS.both;
}

let scenario: Scenario | null = null;
let rides: DriverRide[] = [];
let schedules: Schedule[] = [];
let answered = new Map<string, unknown>();
let lostOne = false;
let serial = 0;
/** Kept while the app runs, as on the server. */
let online = true;

const uuid = () => `22222222-2222-4222-8222-${String(++serial).padStart(12, '0')}`;
const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });

type Place = [id: string, en: string, am: string, lat: number, lng: number];
const PLACES: Record<string, Place> = {
  ayat: ['p-ayat', 'Ayat Gate 2', 'አያት በር 2', 9.0206, 38.8786],
  ayatSq: ['p-ayat-sq', 'Ayat Square', 'አያት አደባባይ', 9.0214, 38.864],
  cmc: ['p-cmc', 'CMC', 'ሲኤምሲ', 9.0218, 38.8412],
  megenagna: ['p-megenagna', 'Megenagna', 'መገናኛ', 9.0199, 38.8019],
  meskel: ['p-meskel', 'Meskel Square', 'መስቀል አደባባይ', 9.011, 38.7613],
  summit: ['p-summit', 'Summit', 'ሰሚት', 8.9983, 38.8557],
  bole: ['p-bole', 'Bole Medhanialem', 'ቦሌ መድኃኔዓለም', 8.9958, 38.787],
};

/** Along the roads, simplified. */
const LINES: Record<string, number[][]> = {
  'r-12': [[38.8786,9.0206],[38.8793,9.0206],[38.8793,9.0216],[38.864,9.0214],[38.8596,9.0207],[38.8534,9.021],[38.8522,9.0216],[38.8512,9.0211],[38.8412,9.0218],[38.8312,9.0219],[38.8264,9.0203],[38.8267,9.0259],[38.8182,9.024],[38.8134,9.0214],[38.8102,9.0215],[38.8079,9.0206],[38.8019,9.0199],[38.7896,9.0215],[38.7811,9.0236],[38.7765,9.0236],[38.7707,9.0202],[38.7693,9.0104],[38.7592,9.0116],[38.7613,9.011]],
  'r-12b': [[38.7613,9.011],[38.7729,9.0101],[38.7813,9.0142],[38.8017,9.0192],[38.8019,9.0199],[38.8083,9.0204],[38.8224,9.0188],[38.8308,9.0217],[38.8412,9.0218],[38.851,9.0208],[38.8523,9.0202],[38.8535,9.0207],[38.864,9.0214],[38.8758,9.0208],[38.8792,9.0213],[38.8786,9.0206]],
  'r-07': [[38.8557,8.9983],[38.856,9.0011],[38.8588,9.0022],[38.8602,9.003],[38.86,9.0033],[38.8575,9.0019],[38.8554,9.0014],[38.8448,9.0022],[38.8408,9.0017],[38.8379,9.0005],[38.8335,8.9976],[38.8313,8.9949],[38.8298,8.9911],[38.8165,9.004],[38.8142,9.0036],[38.8122,9.004],[38.8122,9.0126],[38.8032,9.017],[38.8019,9.0189],[38.8019,9.0199],[38.7988,9.0207],[38.7948,9.0211],[38.7954,9.0145],[38.7971,9.0117],[38.7937,9.0051],[38.7893,9.0056],[38.7892,9.004],[38.787,8.9984],[38.7881,8.9963],[38.787,8.9958]],
};

function route(id: string, code: string, stops: [keyof typeof PLACES, number][], reverseRouteId?: string, extra: Partial<Route> = {}): Route {
  const [first, last] = [PLACES[stops[0][0]], PLACES[stops[stops.length - 1][0]]];
  return {
    id,
    code,
    nameEn: `${first[1]} → ${last[1]}`,
    nameAm: `${first[2]} → ${last[2]}`,
    directionType: 'OUTBOUND',
    status: 'ACTIVE',
    stopCount: stops.length,
    reverseRouteId,
    serviceWindows: [],
    geometry: { type: 'LineString', coordinates: LINES[id] },
    currentVersion: {
      id: `${id}-v1`,
      version: 1,
      distanceM: 17_000,
      effectiveFrom: '2026-12-01T00:00:00Z',
      routingSource: 'OSRM',
      typicalDurationS: stops[stops.length - 1][1] * 60,
    },
    locations: stops.map(([key, minutes], i) => ({
      placeId: PLACES[key][0],
      seq: i + 1,
      offsetM: i * 4000,
      typicalOffsetS: minutes * 60,
      pickupAllowed: i < stops.length - 1,
      dropoffAllowed: i > 0,
      place: { nameEn: PLACES[key][1], nameAm: PLACES[key][2], type: i === 0 ? 'HUB' : 'STOP', location: { lat: PLACES[key][3], lng: PLACES[key][4] } },
    })),
    ...extra,
  } as Route;
}

const weekdays = [1, 2, 3, 4, 5, 6].map((weekday) => ({ weekday, start: '05:30', end: '21:00' }));
export const ROUTES: Route[] = [
  route('r-12', 'R-12', [['ayat', 0], ['ayatSq', 8], ['cmc', 17], ['megenagna', 32], ['meskel', 50]], 'r-12b'),
  route('r-12b', 'R-12B', [['meskel', 0], ['megenagna', 18], ['cmc', 35], ['ayatSq', 46], ['ayat', 55]], 'r-12', { directionType: 'RETURN' }),
  route('r-07', 'R-07', [['summit', 0], ['megenagna', 20], ['bole', 35]], undefined, { serviceWindows: weekdays }),
];

const VEHICLE = { id: '11111111-1111-4111-8111-111111111111', categoryCode: 'CAR', make: 'Toyota', model: 'Vitz', plate: '3 AA B45123' };

const routeOf = (versionId: string) => ROUTES.find((r) => r.currentVersion?.id === versionId) ?? ROUTES[0];
const summary = ({ id, code, nameEn, nameAm, directionType }: Route) => ({ id, code, nameEn, nameAm, directionType });

function estimate(draft: RideDraft): EarningsEstimate {
  const r = routeOf(draft.routeVersionId);
  const at = (seconds: number) => new Date(Date.parse(draft.departureAt) + seconds * 1000).toISOString();
  const fares = FARE * draft.seatsOffered;
  const commission = (fares * COMMISSION_BPS) / 10_000;
  return {
    stops: r.locations.map((l) => {
      const chosen = draft.serviceLocations?.find((s) => s.placeId === l.placeId);
      return {
        seq: l.seq,
        placeId: l.placeId,
        nameEn: l.place.nameEn,
        nameAm: l.place.nameAm,
        plannedArrivalAt: at(l.typicalOffsetS),
        plannedDepartureAt: at(l.typicalOffsetS),
        pickup: draft.serviceLocations ? !!chosen?.pickup : l.pickupAllowed,
        dropoff: draft.serviceLocations ? !!chosen?.dropoff : l.dropoffAllowed,
      };
    }),
    arrivalAt: at(r.currentVersion?.typicalDurationS ?? 0),
    farePerSeatFullRoute: etb(FARE),
    sections: [],
    fullOccupancy: { passengerFares: etb(fares), commission: etb(commission), driverNet: etb(fares - commission) },
  };
}

function rideFrom(body: NewRide, reserved: number[] = [], extra: Partial<DriverRide> = {}): DriverRide {
  const r = routeOf(body.routeVersionId);
  const { stops, arrivalAt, farePerSeatFullRoute } = estimate(body);
  const segments = stops.slice(1).map((stop, i) => ({
    seq: i + 1,
    startSeq: stops[i].seq,
    endSeq: stop.seq,
    capacitySeats: body.seatsOffered,
    seatsReserved: reserved[i] ?? 0,
  }));
  return {
    id: uuid(),
    status: 'PUBLISHED',
    route: summary(r),
    routeVersionId: body.routeVersionId,
    vehicle: VEHICLE,
    departureAt: body.departureAt,
    arrivalAt,
    bookingCutoffAt: new Date(Date.parse(body.departureAt) - 600_000).toISOString(),
    seatsTotal: body.seatsOffered,
    seatsBooked: Math.max(0, ...segments.map((s) => s.seatsReserved)),
    stops,
    segments,
    paymentMethods: body.paymentMethods,
    enRouteBookingEnabled: body.enRouteBookingEnabled ?? true,
    blockPickupEnabled: body.blockPickupEnabled ?? false,
    departureCommitment: 'GUARANTEED',
    farePerSeatFullRoute,
    publishedAt: new Date().toISOString(),
    canReady: false,
    canStart: false,
    ...extra,
  };
}

const sample = (routeId: string, departure: Date, reserved: number[], extra: Partial<DriverRide> = {}) =>
  rideFrom({ vehicleId: VEHICLE.id, routeVersionId: `${routeId}-v1`, departureAt: departure.toISOString(), seatsOffered: 4, paymentMethods: ['CASH'] }, reserved, extra);

function scheduleFrom(body: NewSchedule, extra: Partial<Schedule> = {}): Schedule {
  return {
    id: uuid(),
    status: 'ACTIVE',
    route: summary(routeOf(body.routeVersionId)),
    routeVersionId: body.routeVersionId,
    vehicle: VEHICLE,
    daysOfWeek: body.daysOfWeek,
    departureTime: body.departureTime,
    seatsOffered: body.seatsOffered,
    paymentMethods: body.paymentMethods,
    enRouteBookingEnabled: body.enRouteBookingEnabled ?? true,
    blockPickupEnabled: body.blockPickupEnabled ?? false,
    bookingCutoffMinutes: 10,
    validFrom: body.validFrom ?? isoDateInAddis(new Date()),
    nextRides: [],
    ...extra,
  };
}

/** The hourly job, run at once. */
function generate(schedule: Schedule): void {
  const today = isoDateInAddis(new Date());
  for (let i = 0; i <= 14; i++) {
    const day = addDays(today, i);
    const departure = addisInstant(day, schedule.departureTime);
    if (day < schedule.validFrom || !schedule.daysOfWeek.includes(weekdayOf(day)) || departure.getTime() < Date.now()) continue;
    const ride = sample(schedule.route.id, departure, [], { scheduleId: schedule.id, occurrenceDate: day, seatsTotal: schedule.seatsOffered });
    rides.push(ride);
  }
}

function reset(name: Scenario): void {
  scenario = name;
  rides = [];
  schedules = [];
  answered = new Map();
  lostOne = false;
  serial = 0;
  if (name === 'none' || name === 'noroutes' || name === 'down') return;

  const today = isoDateInAddis(new Date());
  const soon = new Date(Math.ceil(Date.now() / 300_000) * 300_000 + 25 * 60_000);
  const outTerms = { vehicleId: VEHICLE.id, routeVersionId: 'r-12-v1', seatsOffered: 4, paymentMethods: ['CASH' as const] };
  const out = scheduleFrom({ ...outTerms, daysOfWeek: [1, 2, 3, 4, 5], departureTime: '07:30', validFrom: addDays(today, 1) });
  const back = scheduleFrom({ ...outTerms, routeVersionId: 'r-12b-v1', daysOfWeek: [1, 2, 3, 4, 5], departureTime: '17:45' }, { status: 'PAUSED', pairedScheduleId: out.id });
  out.pairedScheduleId = back.id;
  const saturday = scheduleFrom({ ...outTerms, routeVersionId: 'r-07-v1', seatsOffered: 3, daysOfWeek: [6], departureTime: '09:00' }, { lastSkipReason: 'JOURNEY_CONFLICT' });
  schedules = [out, back, saturday];
  rides = [
    sample('r-12', soon, [2, 3, 3, 1], { id: 'next' }),
    sample('r-12b', new Date(soon.getTime() + 4 * 3_600_000), [1, 1, 0, 0]),
  ];
  generate(out);
  rides.push(
    sample('r-12', addisInstant(addDays(today, -1), '07:30'), [2, 4, 4, 3], { id: 'past', status: 'COMPLETED' }),
    sample('r-12b', addisInstant(addDays(today, -1), '17:45'), [2, 2, 1, 0], { id: 'cancelled', status: 'CANCELLED', cancelReason: 'VEHICLE_PROBLEM' }),
    sample('r-12', addisInstant(addDays(today, -2), '07:30'), [1, 1, 1, 1], { status: 'NOT_OPERATED' }),
    sample('r-12', addisInstant(addDays(today, -3), '07:30'), [1, 1, 1, 1], { status: 'CANCELLED', cancelReason: 'DRIVER_SUSPENDED' }),
  );
}

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string, detail?: string) => json({ status, code, detail }, status);

const REFUSALS: Partial<Record<Scenario, () => Response>> = {
  conflict: () => problem(409, 'JOURNEY_CONFLICT'),
  ineligible: () => problem(403, 'DRIVER_NOT_ELIGIBLE'),
  seats: () => problem(422, 'SEATS_EXCEED_CAPACITY'),
  nofare: () => problem(409, 'FARE_NOT_AVAILABLE'),
  changed: () => problem(409, 'ROUTE_INCOMPATIBLE'),
};

/** Honours the key like the server: the same one gives the same answer and creates nothing. */
function once(request: Request, create: () => unknown): Response {
  const key = request.headers.get('Idempotency-Key');
  if (!key) return problem(400, 'IDEMPOTENCY_KEY_REQUIRED');
  if (scenario === 'offline' && !lostOne) {
    lostOne = true;
    throw new TypeError('Network request failed');
  }
  if (!answered.has(key)) answered.set(key, create());
  if (scenario === 'lost' && !lostOne) {
    lostOne = true;
    throw new TypeError('Network request failed');
  }
  return json(answered.get(key), 201);
}

const withNext = (schedule: Schedule): Schedule => ({
  ...schedule,
  nextRides: rides
    .filter((r) => r.scheduleId === schedule.id)
    .slice(0, 14)
    .map((r) => ({ rideId: r.id, departureAt: r.departureAt, status: r.status })),
});

function isAhead(ride: DriverRide): boolean {
  return ['PUBLISHED', 'READY_TO_DEPART', 'IN_PROGRESS'].includes(ride.status);
}

/** Tomorrow morning on the first route. */
function demand() {
  const { id, code, nameEn, nameAm, directionType } = ROUTES[0];
  const tomorrow = addDays(isoDateInAddis(new Date()), 1);
  const at = (time: string) => addisInstant(tomorrow, time).toISOString();
  return {
    route: { id, code, nameEn, nameAm, directionType },
    start: at('06:30'),
    end: at('09:00'),
    peopleWaiting: 21,
    seatsShort: 17,
    suggestedDepartureAt: at('06:30'),
    estimate: { riders: 4, driverNet: etb(4 * FARE - (4 * FARE * COMMISSION_BPS) / 10_000) },
  };
}

/** Null: not a request about trips, or no scenario chosen. */
export async function answerTrips(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname, searchParams } = new URL(request.url);
  const body = <T>() => request.clone().json() as Promise<T>;
  const [, resource, id, action] = /^\/v1\/driver\/(rides|recurring-schedules)(?:\/([^/]+))?(?:\/(cancel))?$/.exec(pathname) ?? [];
  if (!resource && pathname !== '/v1/routes' && pathname !== '/v1/driver/earnings/estimate' && pathname !== '/v1/driver/demand' && pathname !== '/v1/driver/block-pickup' && pathname !== '/v1/driver/payment-ways' && pathname !== '/v1/driver/availability') return null;
  // Long enough to see the waiting states.
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');

  if (pathname === '/v1/routes') return json(scenario === 'noroutes' ? [] : ROUTES);
  if (pathname === '/v1/driver/earnings/estimate') {
    if (scenario === 'nofare') return problem(409, 'FARE_NOT_AVAILABLE');
    return json(estimate(await body<RideDraft>()));
  }

  if (pathname === '/v1/driver/availability') {
    if (request.method === 'PUT') {
      if (scenario === 'offline') throw new TypeError('Network request failed');
      online = (await body<{ online: boolean }>()).online;
    }
    return json({ online });
  }

  if (pathname === '/v1/driver/payment-ways') return json(ways);
  if (pathname === '/v1/driver/block-pickup') return json({ allowed: true, surcharge: etb(1000), maxDistanceMetres: 500, minutesBefore: 4, maxPerRide: 2 });
  if (pathname === '/v1/driver/demand') return json(scenario === 'busy' || scenario === 'none' ? [demand()] : []);

  if (resource === 'rides') {
    if (!id && request.method === 'GET') {
      const ahead = searchParams.get('scope') === 'upcoming';
      const items = rides.filter((r) => isAhead(r) === ahead).sort((a, b) => (Date.parse(a.departureAt) - Date.parse(b.departureAt)) * (ahead ? 1 : -1));
      return json({ items });
    }
    if (!id) {
      const refusal = REFUSALS[scenario];
      const next = rideFrom(await body<NewRide>());
      const clash = rides.some(
        (r) => isAhead(r) && Date.parse(r.departureAt) < Date.parse(next.arrivalAt) + BUFFER_MS && Date.parse(next.departureAt) < Date.parse(r.arrivalAt) + BUFFER_MS,
      );
      if (refusal) return refusal();
      if (clash && !answered.has(request.headers.get('Idempotency-Key') ?? '')) return problem(409, 'JOURNEY_CONFLICT');
      return once(request, () => {
        rides.push(next);
        return next;
      });
    }
    const ride = rides.find((r) => r.id === id);
    if (!ride) return problem(404, 'NOT_FOUND');
    if (action === 'cancel') {
      const { reason } = await body<{ reason: string }>();
      if (scenario === 'offline') throw new TypeError('Network request failed');
      Object.assign(ride, { status: 'CANCELLED', cancelReason: reason });
    }
    return json(ride);
  }

  if (!id && request.method === 'GET') return json(schedules.map(withNext));
  if (!id) {
    const refusal = REFUSALS[scenario];
    if (refusal) return refusal();
    const sent = await body<NewSchedule>();
    return once(request, () => {
      const schedule = scheduleFrom(sent);
      schedules.push(schedule);
      generate(schedule);
      if (!sent.returnTrip) return { schedule: withNext(schedule) };
      const returnSchedule = scheduleFrom({ ...sent, ...sent.returnTrip }, { pairedScheduleId: schedule.id });
      schedule.pairedScheduleId = returnSchedule.id;
      schedules.push(returnSchedule);
      generate(returnSchedule);
      return { schedule: withNext(schedule), returnSchedule: withNext(returnSchedule) };
    });
  }
  const schedule = schedules.find((s) => s.id === id || (id === 'first' && s === schedules[0]) || (id === 'paused' && s.status === 'PAUSED'));
  if (!schedule) return problem(404, 'NOT_FOUND');
  if (request.method === 'PATCH') Object.assign(schedule, await body<SchedulePatch>());
  return json(withNext(schedule));
}

export function chooseScenario(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) reset(name as Scenario);
  else return false;
  return true;
}
