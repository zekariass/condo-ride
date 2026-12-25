/**
 * DEVELOPMENT ONLY. A small stand-in for search, fare quotes and bookings, to look at every state of the
 * passenger's screens. Reached only through src/dev, so it is not in production bundles.
 */
import type {
  Booking,
  BookingEnd,
  CancellationPreview,
  FareQuote,
  NewBooking,
  NotBookableReason,
  PassengerRideStop,
  Place,
  QuoteRequest,
  RideDetails,
  RideResult,
  SearchPoint,
  SearchRequest,
  SearchTab,
  SectionEnd,
} from '@/api/booking-types';
import type { Route } from '@/api/ride-types';
import { addDays, addisInstant } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

import { ROUTES } from './trips-answers';

const SCENARIOS = [
  /** Rides to book, bookings of every kind. */
  'busy',
  /** No rides and no bookings. */
  'none',
  /** Rides, but no bookings yet. */
  'fresh',
  /** The fare is another one than the ride's screen showed. */
  'dearer',
  'cheaper',
  /** Fares are held for 12 seconds only: for the same amount, and for a higher one the next time. */
  'short',
  'runout',
  /** The first booking or cancellation never arrives; the next one does. */
  'offline',
  /** The first booking or cancellation arrives, but its answer is lost. */
  'lost',
  /** Booking is refused. */
  'duplicate',
  'overlap',
  'seats',
  'cutoff',
  /** Nothing can be read or sent. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

interface Ride {
  id: string;
  route: Route;
  departureAt: number;
  van: boolean;
  free: number;
  isNew: boolean;
  conditional?: { minimumPassengers?: number; minimumRevenue?: number };
  notBookable?: NotBookableReason;
}

const MINUTE = 60_000;
const RESULTS_PER_PAGE = 4;

let scenario: Scenario | null = null;
let rides: Ride[] = [];
let bookings: Booking[] = [];
let quotes = new Map<string, { request: QuoteRequest; quote: FareQuote }>();
let answered = new Map<string, unknown>();
let previews = new Map<string, number>();
let lostOne = false;
let serial = 0;

const id = () => `33333333-3333-4333-8333-${String(++serial).padStart(12, '0')}`;
const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const iso = (ms: number) => new Date(ms).toISOString();

/** The clock of a server answer, as real ones carry it. */
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', Date: new Date().toUTCString() } });
const problem = (status: number, code: string) => json({ status, code }, status);

const PLACES: Place[] = [...new Map(ROUTES.flatMap((route) => route.locations.map((stop) => [stop.placeId, stop] as const))).values()].map((stop) => ({
  id: stop.placeId,
  nameEn: stop.place.nameEn,
  nameAm: stop.place.nameAm,
  type: stop.place.type,
  location: stop.place.location,
  aliases: [],
  pickupAllowed: true,
  dropoffAllowed: true,
}));

const end = (ride: Ride, placeId: string) => {
  const stop = ride.route.locations.find((location) => location.placeId === placeId);
  return stop && { stop, at: ride.departureAt + stop.typicalOffsetS * 1000 };
};

function sectionEnd(ride: Ride, placeId: string, walkMeters?: number): SectionEnd {
  const { stop, at } = end(ride, placeId)!;
  return {
    seq: stop.seq,
    placeId,
    nameEn: stop.place.nameEn,
    nameAm: stop.place.nameAm,
    location: stop.place.location,
    ...(walkMeters ? { walkMeters } : {}),
    at: iso(at),
  };
}

const fare = (from: number, to: number) => 900 + 900 * (to - from);
const vehicleOf = (ride: Ride) =>
  ride.van
    ? { categoryCode: 'MINIBUS', make: 'Toyota', model: 'HiAce', colourEn: 'Blue and white', colourAm: 'ሰማያዊ እና ነጭ' }
    : { categoryCode: 'CAR', make: 'Toyota', model: 'Vitz', colourEn: 'White', colourAm: 'ነጭ' };
const routeOf = ({ id: routeId, code, nameEn, nameAm, directionType }: Route) => ({ id: routeId, code, nameEn, nameAm, directionType });

function result(ride: Ride, from: string, to: string, seats: number, walkMeters?: number): RideResult {
  const pickup = sectionEnd(ride, from, walkMeters);
  const dropoff = sectionEnd(ride, to);
  const farePerSeat = etb(fare(pickup.seq, dropoff.seq));
  const tabs: SearchTab[] = [ride.departureAt - Date.now() < 60 * MINUTE ? 'DEPARTING_SOON' : 'SCHEDULED'];
  if (ride.isNew) tabs.push('NEW');
  return {
    candidateType: 'PUBLISHED_RIDE',
    rideId: ride.id,
    route: routeOf(ride.route),
    pickup,
    dropoff,
    vehicle: { ...vehicleOf(ride), plateMasked: '3-AA••••3' },
    driver: { firstName: ride.van ? 'Mulugeta' : 'Abebe', verified: true },
    seatsAvailable: ride.free,
    farePerSeat,
    total: etb(farePerSeat.amountMinor * seats),
    paymentMethods: ['CASH'],
    departureCommitment: ride.conditional ? 'CONDITIONAL' : 'GUARANTEED',
    ...(ride.conditional
      ? {
          conditionalDeparture: {
            ...(ride.conditional.minimumPassengers ? { minimumPassengers: ride.conditional.minimumPassengers } : {}),
            ...(ride.conditional.minimumRevenue ? { minimumJourneyRevenue: etb(ride.conditional.minimumRevenue) } : {}),
            decisionDeadlineAt: iso(ride.departureAt - 30 * MINUTE),
            confirmedPassengers: 2,
            committedRevenue: etb(9000),
          },
        }
      : {}),
    tabs,
    reasons: [],
  };
}

function details(ride: Ride, from: string, to: string, seats: number): RideDetails {
  const stops: PassengerRideStop[] = ride.route.locations.map((stop, i, all) => ({
    ...sectionEnd(ride, stop.placeId),
    ...(i === 0 ? { instructionsEn: 'Beside the pharmacy, across from the gate', instructionsAm: 'ከፋርማሲው አጠገብ፣ ከበሩ ፊት ለፊት' } : {}),
    plannedArrivalAt: iso(ride.departureAt + stop.typicalOffsetS * 1000),
    plannedDepartureAt: iso(ride.departureAt + stop.typicalOffsetS * 1000),
    pickup: stop.pickupAllowed,
    dropoff: stop.dropoffAllowed,
    ...(i < all.length - 1 ? { seatsFreeFromHere: ride.free + (i % 2) } : {}),
  }));
  const notBookable = ride.notBookable ?? (ride.free < seats ? 'FULL' : undefined);
  return {
    ...result(ride, from, to, seats),
    status: 'PUBLISHED',
    bookable: !notBookable,
    ...(notBookable ? { notBookableReason: notBookable } : {}),
    bookingCutoffAt: iso(ride.departureAt - 10 * MINUTE),
    stops,
    geometry: { type: 'LineString', coordinates: [[38.8, 9.02], [38.76, 9.01]] },
    cancellationPolicy: { freeUntilMinutes: 60, feePercent: 50, cashFree: true },
  };
}

function boarding(bookingId: string, rideId: string, seats: number): Booking['boarding'] {
  const claims = btoa(JSON.stringify({ b: bookingId, r: rideId, s: seats, exp: 1_800_000_000 })).replace(/=+$/, '');
  // As long as a real one (an Ed25519 signature has 86 characters), and valid nowhere.
  return { pin: String(1000 + ((serial * 2731) % 9000)), qrPayload: `v1.${claims}.${'SAMPLE-ONLY_'.repeat(8).slice(0, 86)}` };
}

function bookingFor(ride: Ride, from: string, to: string, seats: number, extra: Partial<Booking> = {}): Booking {
  const bookingId = extra.id ?? id();
  const farePerSeat = etb(fare(end(ride, from)!.stop.seq, end(ride, to)!.stop.seq));
  const total = etb(farePerSeat.amountMinor * seats);
  const place = (placeId: string): BookingEnd => ({ ...sectionEnd(ride, placeId) });
  return {
    id: bookingId,
    code: `CR-7KQ${2 + (++serial % 8)}M`,
    status: 'CONFIRMED',
    ride: {
      id: ride.id,
      status: 'PUBLISHED',
      route: routeOf(ride.route),
      departureAt: iso(ride.departureAt),
      vehicle: { ...vehicleOf(ride), plate: '3 AA B45123' },
      driver: { firstName: ride.van ? 'Mulugeta' : 'Abebe' },
    },
    pickup: { ...place(from), instructionsEn: 'Beside the pharmacy, across from the gate', instructionsAm: 'ከፋርማሲው አጠገብ፣ ከበሩ ፊት ለፊት' },
    dropoff: place(to),
    seats,
    fare: { farePerSeat, total, platformDiscount: etb(0), tax: etb(0), payable: total },
    paymentMethod: 'CASH',
    paymentStatus: 'NOT_REQUIRED',
    cashCollectionStatus: 'PENDING',
    participationType: 'ADVANCE',
    boarding: boarding(bookingId, ride.id, seats),
    cancellable: true,
    createdAt: iso(Date.now() - 60 * MINUTE),
    ...extra,
  };
}

function reset(name: Scenario): void {
  scenario = name;
  rides = [];
  bookings = [];
  quotes = new Map();
  answered = new Map();
  previews = new Map();
  lostOne = false;
  if (name === 'none') return;

  const today = isoDateInAddis(new Date());
  const soon = Math.ceil(Date.now() / (5 * MINUTE)) * 5 * MINUTE;
  const [out, back, other] = ROUTES;
  const ride = (rideId: string, route: Route, departureAt: number, extra: Partial<Ride> = {}): Ride => ({
    id: rideId,
    route,
    departureAt,
    van: false,
    free: 3,
    isNew: false,
    ...extra,
  });
  const tomorrow = (day: number, time: string) => addisInstant(addDays(today, day), time).getTime();
  rides = [
    ride('soon', out, soon + 35 * MINUTE, { van: true, free: 5 }),
    ride('conditional', out, soon + 100 * MINUTE, { van: true, free: 9, isNew: true, conditional: { minimumPassengers: 6 } }),
    ride('revenue', out, soon + 125 * MINUTE, { van: true, free: 8, conditional: { minimumRevenue: 30000 } }),
    ride('car', out, soon + 150 * MINUTE, { free: 1 }),
    ride('tomorrow', out, tomorrow(1, '07:00'), { van: true, free: 7 }),
    ride('tomorrow-car', out, tomorrow(1, '07:30'), { isNew: true }),
    ride('later', out, tomorrow(2, '07:00'), { van: true, free: 11 }),
    ride('back', back, tomorrow(1, '17:45'), { van: true, free: 6 }),
    ride('bole', other, tomorrow(1, '08:00')),
    // Only by link: search never shows them.
    ride('full', out, soon + 90 * MINUTE, { free: 0, notBookable: 'FULL' }),
    ride('closed', out, soon + 8 * MINUTE, { notBookable: 'CUTOFF_PASSED' }),
    ride('own', out, soon + 200 * MINUTE, { notBookable: 'OWN_RIDE' }),
    ride('nofare', out, soon + 200 * MINUTE, { notBookable: 'NOT_AVAILABLE' }),
    ride('gone', out, soon + 200 * MINUTE, { notBookable: 'NOT_AVAILABLE' }),
  ];
  if (name === 'fresh') return;

  const past = (days: number, extra: Partial<Booking>) =>
    bookingFor(ride(id(), out, tomorrow(-days, '07:30')), 'p-ayat', 'p-megenagna', 1, { boarding: undefined, cancellable: false, ...extra });
  bookings = [
    bookingFor(ride(id(), out, soon + 30 * MINUTE, { van: true }), 'p-ayat', 'p-megenagna', 1, { id: 'late' }),
    bookingFor(ride(id(), back, tomorrow(1, '17:45'), { van: true }), 'p-megenagna', 'p-ayat', 2, { id: 'next' }),
    bookingFor(ride(id(), other, tomorrow(2, '08:00')), 'p-summit', 'p-bole', 1, { id: 'terms' }),
    bookingFor(ride(id(), out, tomorrow(3, '07:30')), 'p-ayat', 'p-meskel', 1, { id: 'fee', paymentMethod: 'GATEWAY', paymentStatus: 'PAID' }),
    past(1, { id: 'past', status: 'COMPLETED' }),
    past(2, { id: 'cancelled', status: 'CANCELLED', cancelledBy: 'DRIVER', cancelReason: 'DRIVER_CANCELLED', cancelledAt: iso(Date.now()) }),
    past(3, { id: 'noshow', status: 'NO_SHOW' }),
    past(5, { id: 'rideoff', status: 'CANCELLED', cancelledBy: 'SYSTEM', cancelReason: 'RIDE_CANCELLED', cancelledAt: iso(Date.now()) }),
    past(4, { id: 'mine', status: 'CANCELLED', cancelledBy: 'PASSENGER', cancelledAt: iso(Date.now()) }),
  ];
}

function search({ criteria, tab, cursor }: SearchRequest): Response {
  const placeOf = (point: SearchPoint) => point.placeId ?? '';
  const [from, to] = [placeOf(criteria.origin), placeOf(criteria.destination)];
  const window = criteria.window;
  const fits = rides.flatMap((ride) => {
    const [pickup, dropoff] = [end(ride, from), end(ride, to)];
    if (!pickup || !dropoff || pickup.stop.seq >= dropoff.stop.seq || ride.notBookable || ride.free < criteria.seats) return [];
    const at = window?.semantics === 'ARRIVE_BY' ? dropoff.at : pickup.at;
    if (window && (at < Date.parse(window.start) || at > Date.parse(window.end))) return [];
    const found = result(ride, from, to, criteria.seats, ride.van ? 350 : undefined);
    return tab && !found.tabs.includes(tab) ? [] : [found];
  });
  // As the server: a cursor belongs to its criteria and tab.
  const same = JSON.stringify([criteria, tab]);
  const page: { same: string; start: number } = cursor ? JSON.parse(cursor) : { same, start: 0 };
  if (page.same !== same) return problem(400, 'VALIDATION_FAILED');
  const next = page.start + RESULTS_PER_PAGE;
  const length = window ? Date.parse(window.end) - Date.parse(window.start) : 0;
  const actions = [...(length < 6 * 24 * 60 * MINUTE ? ['WIDEN_WINDOW'] : []), ...((criteria.maxWalkMeters ?? 500) < 2000 ? ['INCREASE_WALK'] : [])];
  return json({
    searchId: '44444444-4444-4444-8444-444444444444',
    items: fits.slice(page.start, next),
    ...(fits.length <= page.start ? { emptyState: { code: 'NO_MATCH', actions } } : {}),
    // A full page may be followed by an empty one, which also says so in `emptyState`.
    ...(next <= fits.length ? { nextCursor: JSON.stringify({ same, start: next }) } : {}),
  });
}

function quote(request: QuoteRequest): Response {
  const ride = rides.find((one) => one.id === request.rideId);
  const [pickup, dropoff] = ride ? [end(ride, request.pickupPlaceId), end(ride, request.dropoffPlaceId)] : [];
  if (!ride || !pickup || !dropoff) return problem(404, 'NOT_FOUND');
  // The server refuses these already here; `cutoff` and `seats` stand for what changes after the quote.
  if (scenario === 'duplicate' || scenario === 'overlap') return problem(409, REFUSALS[scenario]!);
  if (ride.notBookable) return problem(409, ride.notBookable === 'CUTOFF_PASSED' ? 'BOOKING_CUTOFF_PASSED' : 'RIDE_NOT_BOOKABLE');
  const nth = [...quotes.values()].filter((held) => held.request.rideId === ride.id).length;
  const change = scenario === 'dearer' ? 500 : scenario === 'cheaper' ? -500 : scenario === 'runout' ? nth * 500 : 0;
  const perSeat = fare(pickup.stop.seq, dropoff.stop.seq) + change;
  const total = etb(perSeat * request.seats);
  const seconds = scenario === 'short' || scenario === 'runout' ? 12 : 300;
  const held: FareQuote = {
    quoteId: id(),
    expiresAt: iso(Date.now() + seconds * 1000),
    farePerSeat: etb(perSeat),
    lines: [
      { code: 'BASE', amount: etb(900) },
      { code: 'DISTANCE', amount: etb(perSeat - 900) },
    ],
    total,
    platformDiscount: etb(0),
    tax: etb(0),
    payable: total,
  };
  quotes.set(held.quoteId, { request, quote: held });
  return json(held, 201);
}

const REFUSALS: Partial<Record<Scenario, string>> = {
  duplicate: 'DUPLICATE_ACTIVE_BOOKING',
  overlap: 'OVERLAPPING_BOOKING',
  seats: 'SEATS_UNAVAILABLE',
  cutoff: 'BOOKING_CUTOFF_PASSED',
};

/** Honours the key like the server: the same one gives the same answer and changes nothing. */
function once(request: Request, status: number, change: () => Response | object): Response {
  const key = request.headers.get('Idempotency-Key');
  if (!key) return problem(400, 'IDEMPOTENCY_KEY_REQUIRED');
  if (scenario === 'offline' && !lostOne) {
    lostOne = true;
    throw new TypeError('Network request failed');
  }
  if (!answered.has(key)) {
    const made = change();
    if (made instanceof Response) return made;
    answered.set(key, made);
  }
  if (scenario === 'lost' && !lostOne) {
    lostOne = true;
    throw new TypeError('Network request failed');
  }
  return json(answered.get(key), status);
}

function book({ fareQuoteId }: NewBooking): Response | object {
  const held = quotes.get(fareQuoteId);
  const refusal = scenario && REFUSALS[scenario];
  if (refusal) return problem(409, refusal);
  if (!held || Date.parse(held.quote.expiresAt) < Date.now()) return problem(409, 'QUOTE_EXPIRED');
  const { rideId, pickupPlaceId, dropoffPlaceId, seats } = held.request;
  const ride = rides.find((one) => one.id === rideId)!;
  if (ride.free < seats) return problem(409, 'SEATS_UNAVAILABLE');
  ride.free -= seats;
  const { farePerSeat, total, platformDiscount, tax, payable } = held.quote;
  const booking = bookingFor(ride, pickupPlaceId, dropoffPlaceId, seats, { fare: { farePerSeat, total, platformDiscount, tax, payable } });
  bookings.push(booking);
  return booking;
}

/** `late`: too late to be free. `terms`: free at first, too late from the second time on. `fee`: paid, half is kept. */
function preview(booking: Booking): CancellationPreview {
  const nth = (previews.get(booking.id) ?? 0) + 1;
  previews.set(booking.id, nth);
  const late = booking.id === 'late' || booking.id === 'fee' || (booking.id === 'terms' && nth > 1);
  const paid = booking.paymentStatus === 'PAID' ? booking.fare.payable.amountMinor : 0;
  const fee = late ? paid / 2 : 0;
  return {
    previewToken: `${booking.id}:${late}`,
    expiresAt: iso(Date.now() + 5 * MINUTE),
    fee: etb(fee),
    refund: etb(paid - fee),
    freeUntil: iso(Date.parse(booking.pickup.at) - 60 * MINUTE),
    countsAgainstPassenger: late,
  };
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerRiding(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname, searchParams } = new URL(request.url);
  const body = <T>() => request.clone().json() as Promise<T>;
  const timeline = /^\/v1\/routes\/([^/]+)\/timeline$/.exec(pathname);
  const [, bookingId, action] = /^\/v1\/bookings\/([^/]+)(?:\/(cancel|cancellation-preview))?$/.exec(pathname) ?? [];
  const rideId = /^\/v1\/rides\/([^/]+)$/.exec(pathname)?.[1];
  if (!timeline && !bookingId && !rideId && !['/v1/places', '/v1/routes', '/v1/fare-quotes', '/v1/bookings'].includes(pathname)) return null;
  // Long enough to see the waiting states.
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');

  if (pathname === '/v1/routes') return json(ROUTES);
  if (pathname === '/v1/places') {
    const wanted = (searchParams.get('query') ?? '').trim().toLowerCase();
    return json(PLACES.filter((place) => place.nameEn.toLowerCase().includes(wanted) || place.nameAm.includes(wanted)));
  }
  if (pathname === '/v1/rides/search') return search(await body<SearchRequest>());
  if (timeline) {
    const departures = rides.filter((ride) => ride.route.id === timeline[1] && !ride.notBookable && ride.departureAt < Date.now() + 2 * 24 * 60 * MINUTE);
    return json(
      departures.map((ride) => ({
        rideId: ride.id,
        departureAt: iso(ride.departureAt),
        vehicleCategoryCode: vehicleOf(ride).categoryCode,
        seatsAvailable: ride.free,
        farePerSeatFullRoute: etb(fare(1, ride.route.locations.length)),
        departureCommitment: ride.conditional ? 'CONDITIONAL' : 'GUARANTEED',
      })),
    );
  }
  if (rideId) {
    const ride = rides.find((one) => one.id === rideId);
    if (!ride) return problem(404, 'NOT_FOUND');
    const stops = ride.route.locations;
    const from = searchParams.get('pickupPlaceId') ?? stops[0].placeId;
    const to = searchParams.get('dropoffPlaceId') ?? stops[stops.length - 1].placeId;
    const [pickup, dropoff] = [end(ride, from), end(ride, to)];
    if (!pickup || !dropoff || pickup.stop.seq >= dropoff.stop.seq) return problem(400, 'VALIDATION_FAILED');
    if (rideId === 'nofare') return problem(409, 'FARE_NOT_AVAILABLE');
    return json(details(ride, from, to, Number(searchParams.get('seats') ?? 1)));
  }
  if (pathname === '/v1/fare-quotes') return quote(await body<QuoteRequest>());

  if (pathname === '/v1/bookings' && request.method === 'GET') {
    const ahead = searchParams.get('scope') === 'upcoming';
    const items = bookings
      .filter((booking) => (booking.status === 'CONFIRMED') === ahead)
      .sort((a, b) => (Date.parse(a.pickup.at) - Date.parse(b.pickup.at)) * (ahead ? 1 : -1));
    return json({ items });
  }
  if (pathname === '/v1/bookings') {
    const sent = await body<NewBooking>();
    return once(request, 201, () => book(sent));
  }
  const booking = bookings.find((one) => one.id === bookingId);
  if (!booking) return problem(404, 'NOT_FOUND');
  if (action === 'cancellation-preview') return json(preview(booking));
  if (action === 'cancel') {
    const { previewToken } = await body<{ previewToken: string }>();
    return once(request, 200, () => {
      // `terms`: the free time ends while the passenger reads.
      if (booking.id === 'terms' && previewToken === 'terms:false') return problem(409, 'QUOTE_CHANGED');
      Object.assign(booking, { status: 'CANCELLED', cancelledBy: 'PASSENGER', cancelledAt: iso(Date.now()), cancellable: false, boarding: undefined });
      return { ...booking };
    });
  }
  return json(booking);
}

export function chooseRiding(name: string): boolean {
  if (name === 'off') scenario = null;
  // Offline keeps what was there, to see what the phone still shows.
  else if (name === 'down') scenario = 'down';
  else if ((SCENARIOS as readonly string[]).includes(name)) reset(name as Scenario);
  else return false;
  return true;
}
