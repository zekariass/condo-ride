/**
 * DEVELOPMENT ONLY. A small stand-in for search, fare quotes and bookings, to look at every state of the
 * passenger's screens. Reached only through src/dev, so it is not in production bundles.
 */
import type {
  BlockPickupOffer,
  Booking,
  BookingEnd,
  CancellationPreview,
  EnRoute,
  FareQuote,
  NewBooking,
  NewRating,
  NotBookableReason,
  OnlinePayment,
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
import type { SmartResult } from '@/api/alert-types';
import type { Route } from '@/api/ride-types';
import type { RideLive } from '@/api/run-types';
import { addDays, addisInstant } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

import { ACTIVE_STATUSES } from '@/riding/book';

import { ROAD, roadDeparture, roadLive, startRoad } from './follow-answers';
import { SAMPLE_PHOTO } from './sample-photos';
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
  /** The driver reached the limit of unpaid commission after the fare was read. */
  'paused',
  /** Bookings on rides that are running or have just ended (follow-answers.ts). */
  'road',
  /** The driver's answer to a request to join, some seconds after it: yes, no, none. */
  'accept',
  'decline',
  'silent',
  /** Joining is refused: asked before, or the vehicle is too close by now. */
  'asked',
  'toolate',
  /** The driver can no longer come to the block. */
  'noblock',
  /** The usual route has no departures, another one has. */
  'elsewhere',
  /**
   * Paid online, or in cash as well, and only online. A payment arrives 8 seconds after it was started, and the driver
   * accepts who asks. Bookings by link: held, accepted, unpaid, toolate, back, sentback.
   */
  'pay',
  'payonly',
  /** The first payment fails. */
  'payfails',
  /** The seat is held for 30 seconds, and no money comes, or 10 seconds too late. */
  'paynever',
  'paylate',
  /** The provider's page cannot be had. */
  'paydown',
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
  /** It has left and runs this many minutes later than planned. */
  underway?: number;
  /** Of a driver's repeating trip that is not repeated yet (repeat-answers.ts). */
  repeatable?: boolean;
}

type LatLng = Place['location'];

const MINUTE = 60_000;
const RESULTS_PER_PAGE = 4;

let scenario: Scenario | null = null;
let rides: Ride[] = [];
let bookings: Booking[] = [];
let quotes = new Map<string, { request: QuoteRequest; quote: FareQuote }>();
let answered = new Map<string, unknown>();
let previews = new Map<string, number>();
let payments = new Map<string, { booking: Booking; payment: OnlinePayment }>();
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

/** What the server says of a car that has not left; its driver collects people at their blocks. */
const OFFER: BlockPickupOffer = { surcharge: etb(1000), maxDistanceMetres: 500, minutesBefore: 4 };
const offerOf = (ride: Ride) => (ride.van || ride.underway !== undefined ? undefined : OFFER);

const end = (ride: Ride, placeId: string) => {
  const stop = ride.route.locations.find((location) => location.placeId === placeId);
  return stop && { stop, at: ride.departureAt + stop.typicalOffsetS * 1000 + (ride.underway ?? 0) * MINUTE };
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

/** As the server: from three minutes before the vehicle gets there nobody can ask any more. */
const reachable = (ride: Ride, placeId: string) => ride.underway === undefined || end(ride, placeId)!.at - Date.now() > 3 * MINUTE;

/** Along the road between the two stops it is between, as far as the time says. */
function positionOf(ride: Ride): LatLng {
  const line = ride.route.geometry!.coordinates;
  const stops = ride.route.locations;
  const nearest = ({ lat, lng }: LatLng) => line.reduce((best, [x, y], i) => (Math.hypot(x - lng, y - lat) < Math.hypot(line[best][0] - lng, line[best][1] - lat) ? i : best), 0);
  const i = Math.max(0, stops.findLastIndex((stop) => end(ride, stop.placeId)!.at <= Date.now()));
  const [from, to] = [stops[i], stops[Math.min(i + 1, stops.length - 1)]];
  const [left, due] = [end(ride, from.placeId)!.at, end(ride, to.placeId)!.at];
  const along = nearest(from.place.location) + (nearest(to.place.location) - nearest(from.place.location)) * Math.min(1, Math.max(0, (Date.now() - left) / (due - left || 1)));
  const [a, b] = [line[Math.floor(along)], line[Math.ceil(along)]];
  const part = along % 1;
  return { lat: a[1] + (b[1] - a[1]) * part, lng: a[0] + (b[0] - a[0]) * part };
}

function enRoute(ride: Ride, placeId: string): EnRoute {
  const { stop, at } = end(ride, placeId)!;
  const ahead = ride.route.locations.filter((one) => one.seq < stop.seq && end(ride, one.placeId)!.at > Date.now());
  return { estimatedPickupAt: iso(at), waitingTimeMinutes: Math.max(0, Math.floor((at - Date.now()) / MINUTE)), stopsAway: ahead.length };
}

const paysOnline = () => !!scenario?.startsWith('pay');

const fare = (from: number, to: number) => 900 + 900 * (to - from);
const CARS = [
  { categoryCode: 'CAR', make: 'Toyota', model: 'Vitz', colourEn: 'Silver', colourAm: 'ብርማ' },
  { categoryCode: 'CAR', make: 'Suzuki', model: 'Dzire', colourEn: 'White', colourAm: 'ነጭ' },
];
const second = (ride: Ride) => ride.id.length % 2 === 0;
const vehicleOf = (ride: Ride) => (ride.van ? { categoryCode: 'MINIBUS', make: 'Toyota', model: 'HiAce', colourEn: 'Blue and white', colourAm: 'ሰማያዊ እና ነጭ' } : CARS[Number(second(ride))]);
const driverOf = (ride: Ride) =>
  ride.van ? { firstName: 'Mulugeta', photoId: SAMPLE_PHOTO.mulugeta, verified: true, rating: 4.8, ratingCount: 126 } : second(ride) ? { firstName: 'Meron', verified: true, rating: 4.9, ratingCount: 23 } : { firstName: 'Abebe', photoId: SAMPLE_PHOTO.abebe, verified: true };
const seatsOf = (ride: Ride) => (ride.van ? 12 : 4);
const routeOf = ({ id: routeId, code, nameEn, nameAm, directionType }: Route) => ({ id: routeId, code, nameEn, nameAm, directionType });

function result(ride: Ride, from: string, to: string, seats: number, walkMeters?: number): RideResult {
  const pickup = sectionEnd(ride, from, walkMeters);
  const dropoff = sectionEnd(ride, to);
  const farePerSeat = etb(fare(pickup.seq, dropoff.seq));
  const underway = ride.underway !== undefined;
  const tabs: SearchTab[] = [underway ? 'ON_THE_WAY' : ride.departureAt - Date.now() < 60 * MINUTE ? 'DEPARTING_SOON' : 'SCHEDULED'];
  if (ride.isNew) tabs.push('NEW');
  return {
    candidateType: underway ? 'EN_ROUTE_RIDE' : 'PUBLISHED_RIDE',
    ...(underway && reachable(ride, from) ? { enRoute: enRoute(ride, from), position: positionOf(ride) } : {}),
    rideId: ride.id,
    route: routeOf(ride.route),
    pickup,
    dropoff,
    vehicle: { ...vehicleOf(ride), plateMasked: '3-AA••••3' },
    driver: driverOf(ride),
    seatsTotal: seatsOf(ride),
    seatsAvailable: ride.free,
    waitMinutes: ride.van ? 5 : 3,
    farePerSeat,
    total: etb(farePerSeat.amountMinor * seats),
    paymentMethods: paysOnline() ? (scenario === 'payonly' ? ['GATEWAY'] : ['CASH', 'GATEWAY']) : ['CASH'],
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
  const underway = ride.underway !== undefined;
  const asked = underway && (scenario === 'asked' || bookings.some((one) => one.ride.id === ride.id));
  const notBookable = ride.notBookable ?? (asked ? 'ALREADY_ASKED' : !reachable(ride, from) ? 'NOT_REACHABLE' : ride.free < seats ? 'FULL' : undefined);
  return {
    ...result(ride, from, to, seats),
    status: underway ? 'IN_PROGRESS' : 'PUBLISHED',
    needsDriverApproval: underway && !notBookable,
    ...(notBookable ? { enRoute: undefined } : {}),
    bookable: !notBookable,
    ...(notBookable ? { notBookableReason: notBookable } : {}),
    // As the server: without cash there is no way to pay yet.
    ...(notBookable === 'CASH_NOT_AVAILABLE' ? { paymentMethods: [] } : {}),
    bookingCutoffAt: iso(ride.departureAt - 10 * MINUTE),
    repeatable: ride.repeatable ?? false,
    blockPickup: offerOf(ride),
    stops,
    geometry: ride.route.geometry!,
    cancellationPolicy: { freeUntilMinutes: 60, feePercent: 50, cashFree: scenario !== 'payonly' },
  };
}

function boarding(bookingId: string, rideId: string, seats: number): Booking['boarding'] {
  const claims = btoa(JSON.stringify({ b: bookingId, r: rideId, s: seats, exp: 1_800_000_000 })).replace(/=+$/, '');
  // As long as a real one (an Ed25519 signature has 86 characters), and valid nowhere.
  return { pin: String(1000 + ((serial * 2731) % 9000)), qrPayload: `v1.${claims}.${'SAMPLE-ONLY_'.repeat(8).slice(0, 86)}` };
}

const PLATE = '3 AA B45123';
/** As on the server: no plate before the driver has accepted. */
const UNCONFIRMED: Booking['status'][] = ['PENDING_DRIVER_APPROVAL', 'REJECTED', 'EXPIRED'];

function bookingFor(ride: Ride, from: string, to: string, seats: number, extra: Partial<Booking> = {}): Booking {
  const bookingId = extra.id ?? id();
  const farePerSeat = etb(fare(end(ride, from)!.stop.seq, end(ride, to)!.stop.seq));
  const total = etb(farePerSeat.amountMinor * seats);
  const place = (placeId: string): BookingEnd => ({ ...sectionEnd(ride, placeId) });
  const surcharge = etb(extra.blockPickup ? OFFER.surcharge.amountMinor : 0);
  const early = extra.blockPickup ? OFFER.minutesBefore * MINUTE : 0;
  return {
    id: bookingId,
    code: `CR-7KQ${2 + (++serial % 8)}M`,
    status: 'CONFIRMED',
    ride: {
      id: ride.id,
      status: 'PUBLISHED',
      route: routeOf(ride.route),
      departureAt: iso(ride.departureAt),
      vehicle: { ...vehicleOf(ride), plate: extra.status && UNCONFIRMED.includes(extra.status) ? undefined : PLATE },
      driver: ride.van ? { firstName: 'Mulugeta', photoId: SAMPLE_PHOTO.mulugeta } : { firstName: 'Abebe', photoId: SAMPLE_PHOTO.abebe },
    },
    pickup: { ...place(from), at: iso(end(ride, from)!.at - early), instructionsEn: 'Beside the pharmacy, across from the gate', instructionsAm: 'ከፋርማሲው አጠገብ፣ ከበሩ ፊት ለፊት' },
    dropoff: place(to),
    seats,
    fare: { farePerSeat, total, platformDiscount: etb(0), tax: etb(0), pickupSurcharge: surcharge, payable: etb(total.amountMinor + surcharge.amountMinor) },
    paymentMethod: 'CASH',
    paymentStatus: 'NOT_REQUIRED',
    cashCollectionStatus: 'PENDING',
    participationType: 'ADVANCE',
    boarding: boarding(bookingId, ride.id, seats),
    cancellable: true,
    canRate: false,
    repeatable: false,
    walkMinutes: 10,
    createdAt: iso(Date.now() - 60 * MINUTE),
    ...extra,
  };
}

/** Seconds until the driver answers a request, and until its time is over. */
const ANSWER_IN = 9_000;
const ANSWER_TIME: Partial<Record<Scenario, number>> = { silent: 14_000 };

function askFor(ride: Ride, from: string, to: string, seats: number, extra: Partial<Booking> = {}): Booking {
  return bookingFor(ride, from, to, seats, {
    status: 'PENDING_DRIVER_APPROVAL',
    participationType: 'EN_ROUTE',
    createdAt: iso(Date.now()),
    driverResponseExpiresAt: iso(Date.now() + ((scenario && ANSWER_TIME[scenario]) ?? 120_000)),
    enRoute: enRoute(ride, from),
    boarding: undefined,
    ...extra,
  });
}

const PAID_AFTER = 8_000;
const HOLD: Partial<Record<Scenario, number>> = { paynever: 30_000, paylate: 30_000 };
const hold = (ms: number): Partial<Booking> => ({
  status: 'HELD',
  paymentMethod: 'GATEWAY',
  paymentStatus: 'PENDING',
  cashCollectionStatus: 'NOT_APPLICABLE',
  holdExpiresAt: iso(Date.now() + ((scenario && HOLD[scenario]) ?? ms)),
  boarding: undefined,
  cancellable: true,
});
const UNPAID: Partial<Booking> = { status: 'EXPIRED', paymentMethod: 'GATEWAY', paymentStatus: 'FAILED', cashCollectionStatus: 'NOT_APPLICABLE', boarding: undefined, cancellable: false };

/** What has become of the money, and with it of the seat, by now. */
function settlePayment(booking: Booking): void {
  const mine = [...payments.values()].filter((one) => one.booking === booking);
  const last = mine[mine.length - 1]?.payment;
  if (booking.status === 'HELD') {
    const comes = scenario !== 'paynever' && scenario !== 'paylate';
    if (last?.status === 'PENDING' && comes && Date.now() - Date.parse(last.createdAt) > PAID_AFTER) {
      if (scenario === 'payfails' && mine.length === 1) last.status = 'FAILED';
      else {
        last.status = 'SUCCEEDED';
        Object.assign(booking, { status: 'CONFIRMED', paymentStatus: 'PAID', holdExpiresAt: undefined, boarding: boarding(booking.id, booking.ride.id, booking.seats) });
        booking.ride.vehicle.plate = PLATE;
      }
    } else if (Date.parse(booking.holdExpiresAt!) + 6_000 < Date.now()) Object.assign(booking, UNPAID);
  } else if (scenario === 'paylate' && last && booking.status === 'EXPIRED' && !booking.refund && Date.parse(booking.holdExpiresAt!) + 16_000 < Date.now()) {
    last.status = 'SUCCEEDED';
    booking.refund = { amount: booking.fare.payable, sent: false };
  }
}

function startPayment(booking: Booking): Response | object {
  if (booking.status !== 'HELD') return problem(409, 'HOLD_EXPIRED');
  if (scenario === 'paydown') return problem(503, 'PROVIDER_UNAVAILABLE');
  const open = [...payments.values()].find((one) => one.booking === booking && one.payment.status === 'PENDING');
  if (open) return { ...open.payment };
  const payment: OnlinePayment = {
    id: id(), purpose: 'BOOKING', status: 'PENDING', amount: booking.fare.payable, createdAt: iso(Date.now()), expiresAt: booking.holdExpiresAt!,
    checkoutUrl: 'https://example.com/',
  };
  payments.set(payment.id, { booking, payment });
  return { ...payment };
}

/** What the driver or the clock has done to a request by now. */
function settle(booking: Booking): void {
  settlePayment(booking);
  if (booking.status !== 'PENDING_DRIVER_APPROVAL' || !booking.driverResponseExpiresAt) return;
  const answeredBy = Date.now() - Date.parse(booking.createdAt) > ANSWER_IN;
  const closed = { cancellable: false, driverResponseExpiresAt: undefined };
  if (paysOnline() && answeredBy && booking.paymentMethod === 'GATEWAY') {
    Object.assign(booking, closed, hold(120_000));
  } else if ((scenario === 'accept' || paysOnline()) && answeredBy) {
    Object.assign(booking, closed, { status: 'CONFIRMED', boarding: boarding(booking.id, booking.ride.id, booking.seats) });
    booking.ride.vehicle.plate = PLATE;
  } else if (scenario === 'decline' && answeredBy) Object.assign(booking, closed, { status: 'REJECTED' });
  else if (Date.parse(booking.driverResponseExpiresAt) < Date.now()) Object.assign(booking, closed, { status: 'EXPIRED' });
}

/** Where a joined ride is: between its stops by the clock. */
function liveOf(ride: Ride): RideLive {
  const stops = ride.route.locations.map((stop) => {
    const { at } = end(ride, stop.placeId)!;
    const passed = at < Date.now();
    return {
      seq: stop.seq, placeId: stop.placeId, nameEn: stop.place.nameEn, nameAm: stop.place.nameAm, location: stop.place.location,
      plannedAt: iso(at), approximate: false, passed, ...(passed ? { arrivedAt: iso(at), departedAt: iso(at) } : { eta: iso(at) }),
    };
  });
  const next = Math.max(1, stops.findIndex((stop) => !stop.passed));
  const [a, b] = [stops[next - 1].location, stops[next].location];
  return {
    rideId: ride.id, status: 'IN_PROGRESS', waitMinutes: 3, serverTime: iso(Date.now()), stops,
    position: { lat: (a.lat + b.lat) / 2, lng: (a.lng + b.lng) / 2, recordedAt: iso(Date.now() - 4_000), stale: false },
  };
}

function reset(name: Scenario): void {
  scenario = name;
  rides = [];
  bookings = [];
  quotes = new Map();
  answered = new Map();
  previews = new Map();
  payments = new Map();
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
  if (name === 'elsewhere') {
    rides = [ride('bole', other, tomorrow(1, '08:00')), ride('bole-late', other, tomorrow(1, '17:30'))];
    return;
  }
  startRoad();
  rides = [
    ride('joinable', out, Date.now() - 4 * MINUTE, { underway: 2, free: 2 }),
    ride('joinlate', out, Date.now() - 12 * MINUTE, { underway: 0, free: 1 }),
    ride('soon', out, soon + 35 * MINUTE),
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
    ride('nocash', out, soon + 200 * MINUTE, { notBookable: 'CASH_NOT_AVAILABLE' }),
    ride('nocashjoin', out, Date.now() - 4 * MINUTE, { underway: 2, notBookable: 'CASH_NOT_AVAILABLE' }),
    ride('nofare', out, soon + 200 * MINUTE, { notBookable: 'NOT_AVAILABLE' }),
    ride('gone', out, soon + 200 * MINUTE, { notBookable: 'NOT_AVAILABLE' }),
  ];
  if (name === 'fresh') return;
  if (paysOnline()) {
    const [next, joined] = [ride('tomorrow-car', out, tomorrow(1, '07:30')), ride('joined', out, Date.now() - 4 * MINUTE, { underway: 2, free: 2 })];
    const gone: Partial<Booking> = { ...UNPAID, status: 'CANCELLED', paymentStatus: 'REFUNDED', cancelledBy: 'DRIVER', cancelReason: 'DRIVER_CANCELLED', cancelledAt: iso(Date.now()) };
    const made = (name: string, extra: Partial<Booking>) => bookingFor(next, 'p-ayat', 'p-meskel', 1, { id: name, ...extra });
    bookings = [
      made('held', hold(10 * MINUTE)),
      askFor(joined, 'p-cmc', 'p-meskel', 1, { id: 'accepted', driverResponseExpiresAt: undefined, ...hold(2 * MINUTE) }),
      made('unpaid', UNPAID),
      made('toolate', { ...UNPAID, refund: { amount: etb(4500), sent: false } }),
      made('back', { ...gone, refund: { amount: etb(4500), sent: false } }),
      made('sentback', { ...gone, refund: { amount: etb(4500), sent: true } }),
    ];
    return;
  }
  if (name === 'road') {
    bookings = Object.entries(ROAD).map(([rideId, spec], i) => {
      const running = ride(rideId, out, roadDeparture(out, rideId), { van: i % 2 === 0 });
      const booking = bookingFor(running, 'p-ayat-sq', 'p-megenagna', 1, { id: rideId, cancellable: false, ...spec.booking });
      const [on, off] = [booking.pickup.at, booking.dropoff.at];
      return {
        ...booking,
        ride: { ...booking.ride, status: spec.ride },
        ...(['BOARDED', 'COMPLETED'].includes(booking.status) ? { boardedAt: on } : {}),
        ...(booking.status === 'COMPLETED' ? { droppedOffAt: off } : {}),
      };
    });
    bookings.push(askFor(rides[0], 'p-cmc', 'p-meskel', 1, { id: 'request' }));
    return;
  }

  const past = (days: number, extra: Partial<Booking>) =>
    bookingFor(ride(id(), out, tomorrow(-days, '07:30')), 'p-ayat', 'p-megenagna', 1, { boarding: undefined, cancellable: false, ...extra });
  bookings = [
    bookingFor(ride(id(), out, soon + 30 * MINUTE, { van: true }), 'p-ayat', 'p-megenagna', 1, { id: 'late' }),
    bookingFor(ride(id(), back, tomorrow(1, '17:45'), { van: true }), 'p-megenagna', 'p-ayat', 2, { id: 'next' }),
    bookingFor(ride(id(), other, tomorrow(2, '08:00')), 'p-summit', 'p-bole', 1, { id: 'terms' }),
    bookingFor(ride(id(), out, tomorrow(4, '07:30')), 'p-ayat', 'p-megenagna', 1, { id: 'block', blockPickup: { label: 'Site 2, Blk 14', location: { lat: 9.0249, lng: 38.8733 } } }),
    bookingFor(ride(id(), out, tomorrow(3, '07:30')), 'p-ayat', 'p-meskel', 1, { id: 'fee', paymentMethod: 'GATEWAY', paymentStatus: 'PAID' }),
    past(1, { id: 'past', status: 'COMPLETED' }),
    past(2, { id: 'cancelled', status: 'CANCELLED', cancelledBy: 'DRIVER', cancelReason: 'DRIVER_CANCELLED', cancelledAt: iso(Date.now()) }),
    past(3, { id: 'noshow', status: 'NO_SHOW' }),
    past(5, { id: 'rideoff', status: 'CANCELLED', cancelledBy: 'SYSTEM', cancelReason: 'RIDE_CANCELLED', cancelledAt: iso(Date.now()) }),
    past(4, { id: 'mine', status: 'CANCELLED', cancelledBy: 'PASSENGER', cancelledAt: iso(Date.now()) }),
  ];
}

function sorted(found: SmartResult[], sort: SearchRequest['sort']): SmartResult[] {
  const by: Partial<Record<NonNullable<SearchRequest['sort']>, (ride: SmartResult) => number>> = {
    EARLIEST: (ride) => Date.parse(ride.pickup.at),
    CHEAPEST: (ride) => ride.farePerSeat.amountMinor,
    TOP_RATED: (ride) => -(ride.driver.rating ?? 0),
    MOST_SEATS: (ride) => -ride.seatsAvailable,
  };
  const key = sort && by[sort];
  return key ? [...found].sort((a, b) => key(a) - key(b)) : found;
}

/** What the server would say about each of the rides found, compared with the others and with what was asked for. */
function ranked(found: RideResult[], wanted: number | null): SmartResult[] {
  const cheapest = Math.min(...found.map((ride) => ride.farePerSeat.amountMinor));
  const nearest = Math.min(...found.map((ride) => ride.pickup.walkMeters ?? 0));
  return found.map((ride, i) => {
    const walk = ride.pickup.walkMeters ?? 0;
    const later = wanted === null ? 0 : Math.round((Date.parse(ride.pickup.at) - wanted) / MINUTE);
    const more = ride.farePerSeat.amountMinor - cheapest;
    const far = walk >= 300 && walk > nearest;
    return {
      ...ride,
      score: Math.max(0, 1 - i / 10),
      reasons: [
        ...(i === 0 && found.length > 1 ? ['BEST_MATCH'] : []),
        'PICKUP_IN_WINDOW',
        ...(walk && !far ? [`WALK_${walk}M`] : []),
        ...(i === 1 ? ['CHEAPEST'] : []),
        ...(ride.driver.rating ? ['RELIABLE_DRIVER'] : []),
        ...(ride.conditionalDeparture?.minimumPassengers === 6 ? ['FILLS_MINIMUM'] : []),
        'SOMETHING_NEW',
      ],
      tradeOffs: [
        ...(ride.enRoute ? ['NEEDS_DRIVER_APPROVAL'] : []),
        ...(later >= 5 ? [`LEAVES_${later}_MIN_LATER`] : []),
        ...(far ? [`WALK_${walk}M`] : []),
        ...(more > 0 ? [`COSTS_${more}_MORE`] : []),
        ...(ride.conditionalDeparture?.minimumPassengers ? [`ONLY_WITH_${ride.conditionalDeparture.minimumPassengers}_RIDERS`] : []),
      ].slice(0, 3),
    };
  });
}

function search({ criteria, tab, sort, cursor }: SearchRequest, smart = false): Response {
  const placeOf = (point: SearchPoint) => point.placeId ?? '';
  const [from, to] = [placeOf(criteria.origin), placeOf(criteria.destination)];
  const window = criteria.window;
  const fits = rides.flatMap((ride) => {
    const [pickup, dropoff] = [end(ride, from), end(ride, to)];
    if (!pickup || !dropoff || pickup.stop.seq >= dropoff.stop.seq || ride.notBookable || ride.free < criteria.seats || !reachable(ride, from)) return [];
    if (ride.underway !== undefined && bookings.some((one) => one.ride.id === ride.id)) return [];
    const at = window?.semantics === 'ARRIVE_BY' ? dropoff.at : pickup.at;
    if (window && (at < Date.parse(window.start) || at > Date.parse(window.end))) return [];
    const found = result(ride, from, to, criteria.seats, ride.van ? 350 : undefined);
    return tab && !found.tabs.includes(tab) ? [] : [found];
  });
  // As the server: a cursor belongs to its criteria, tab and sort.
  const same = JSON.stringify([criteria, tab, sort]);
  const page: { same: string; start: number } = cursor ? JSON.parse(cursor) : { same, start: 0 };
  if (page.same !== same) return problem(400, 'VALIDATION_FAILED');
  const next = page.start + RESULTS_PER_PAGE;
  const length = window ? Date.parse(window.end) - Date.parse(window.start) : 0;
  const places = !!criteria.origin.placeId && !!criteria.destination.placeId;
  const actions = [...(places ? ['CREATE_ROUTE_ALERT'] : []), ...(length < 6 * 24 * 60 * MINUTE ? ['WIDEN_WINDOW'] : []), ...((criteria.maxWalkMeters ?? 500) < 2000 ? ['INCREASE_WALK'] : [])];
  return json({
    searchId: '44444444-4444-4444-8444-444444444444',
    rideCount: fits.length,
    items: sorted(smart ? ranked(fits, window ? Date.parse(window.start) : null) : fits, sort).slice(page.start, next),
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
  if (ride.underway !== undefined && scenario === 'asked') return problem(409, 'JOIN_REQUEST_CLOSED');
  if (!reachable(ride, request.pickupPlaceId)) return problem(409, 'PICKUP_NOT_REACHABLE');
  if (ride.notBookable) return problem(409, ride.notBookable === 'CUTOFF_PASSED' ? 'BOOKING_CUTOFF_PASSED' : ride.notBookable === 'CASH_NOT_AVAILABLE' ? 'CASH_NOT_AVAILABLE' : 'RIDE_NOT_BOOKABLE');
  const block = request.blockPickup;
  if (block && (scenario === 'noblock' || !offerOf(ride))) return problem(409, 'BLOCK_PICKUP_NOT_AVAILABLE');
  const surcharge = etb(block ? OFFER.surcharge.amountMinor : 0);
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
    pickupSurcharge: surcharge,
    pickupAt: iso(pickup.at - (block ? OFFER.minutesBefore * MINUTE : 0)),
    payable: etb(total.amountMinor + surcharge.amountMinor),
  };
  quotes.set(held.quoteId, { request, quote: held });
  return json(held, 201);
}

const REFUSALS: Partial<Record<Scenario, string>> = {
  duplicate: 'DUPLICATE_ACTIVE_BOOKING',
  overlap: 'OVERLAPPING_BOOKING',
  seats: 'SEATS_UNAVAILABLE',
  cutoff: 'BOOKING_CUTOFF_PASSED',
  paused: 'CASH_NOT_AVAILABLE',
  toolate: 'PICKUP_NOT_REACHABLE',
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

function book({ fareQuoteId, blockPickup, paymentMethod }: NewBooking): Response | object {
  const held = quotes.get(fareQuoteId);
  const refusal = scenario && REFUSALS[scenario];
  if (refusal) return problem(409, refusal);
  if (!held || Date.parse(held.quote.expiresAt) < Date.now()) return problem(409, 'QUOTE_EXPIRED');
  const { rideId, pickupPlaceId, dropoffPlaceId, seats } = held.request;
  const ride = rides.find((one) => one.id === rideId)!;
  if (ride.free < seats) return problem(409, 'SEATS_UNAVAILABLE');
  ride.free -= seats;
  const { farePerSeat, total, platformDiscount, tax, pickupSurcharge, payable } = held.quote;
  const make = ride.underway === undefined ? bookingFor : askFor;
  const online = paymentMethod === 'GATEWAY';
  const how: Partial<Booking> = !online ? {} : ride.underway === undefined ? hold(10 * MINUTE) : { paymentMethod, paymentStatus: 'PENDING', cashCollectionStatus: 'NOT_APPLICABLE' };
  const booking = make(ride, pickupPlaceId, dropoffPlaceId, seats, { blockPickup, ...how, fare: { farePerSeat, total, platformDiscount, tax, pickupSurcharge, payable } });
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

/** The ride of tomorrow, unless its time is booked already. */
function usualRide() {
  const ride = rides.find((one) => one.id === 'tomorrow');
  if (!ride || bookings.some((one) => one.ride.id === ride.id && ACTIVE_STATUSES.includes(one.status))) return {};
  const [first, last] = [ride.route.locations[0], ride.route.locations[ride.route.locations.length - 1]];
  return { offer: { ride: result(ride, first.placeId, last.placeId, 1), seats: 1, lastRodeAt: iso(ride.departureAt - 24 * 60 * MINUTE) } };
}

/** Going on for the first route; tomorrow, and with only a few people, for the others. */
function peak(routeId: string) {
  if (routeId === ROUTES[0].id) return { start: iso(Date.now() - 30 * MINUTE), end: iso(Date.now() + 65 * MINUTE), peopleLooking: 12 };
  const tomorrow = addDays(isoDateInAddis(new Date()), 1);
  return { start: addisInstant(tomorrow, '06:30').toISOString(), end: addisInstant(tomorrow, '09:00').toISOString() };
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerRiding(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname, searchParams } = new URL(request.url);
  const body = <T>() => request.clone().json() as Promise<T>;
  const timeline = /^\/v1\/routes\/([^/]+)\/timeline$/.exec(pathname);
  const peakOf = /^\/v1\/routes\/([^/]+)\/peak$/.exec(pathname)?.[1];
  const [, bookingId, action] = /^\/v1\/bookings\/([^/]+)(?:\/(cancel|cancellation-preview|rating|leave-reminder|payments))?$/.exec(pathname) ?? [];
  const paymentId = /^\/v1\/payments\/([^/]+)$/.exec(pathname)?.[1];
  const liveId = /^\/v1\/rides\/([^/]+)\/live$/.exec(pathname)?.[1];
  const rideId = /^\/v1\/rides\/([^/]+)$/.exec(pathname)?.[1];
  if (!timeline && !peakOf && !bookingId && !rideId && !liveId && !(paymentId && payments.has(paymentId)) && !['/v1/me/usual-ride', '/v1/places', '/v1/routes', '/v1/fare-quotes', '/v1/bookings'].includes(pathname)) return null;
  // Long enough to see the waiting states.
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');

  bookings.forEach(settle);
  if (paymentId) return json(payments.get(paymentId)!.payment);
  if (liveId) {
    const joined = rides.find((one) => one.id === liveId && one.underway !== undefined);
    const live = joined ? liveOf(joined) : roadLive(ROUTES[0], liveId);
    return live ? json(live) : problem(404, 'NOT_FOUND');
  }
  if (pathname === '/v1/routes') return json(ROUTES);
  if (pathname === '/v1/me/usual-ride') return json(usualRide());
  if (peakOf) return json({ next: peak(peakOf) });
  if (pathname === '/v1/places') {
    const wanted = (searchParams.get('query') ?? '').trim().toLowerCase();
    return json(PLACES.filter((place) => place.nameEn.toLowerCase().includes(wanted) || place.nameAm.includes(wanted)));
  }
  if (pathname === '/v1/rides/smart-search') return search(await body<SearchRequest>(), true);
  if (pathname === '/v1/rides/search') return search(await body<SearchRequest>());
  if (timeline) {
    const departures = rides.filter((ride) => ride.route.id === timeline[1] && !ride.notBookable && ride.departureAt < Date.now() + 2 * 24 * 60 * MINUTE);
    return json(
      departures.flatMap((ride) => {
        const stops = ride.route.locations;
        const pickup = stops.slice(0, -1).find((stop) => reachable(ride, stop.placeId));
        if (!pickup) return [];
        const { enRoute, ...shown } = result(ride, pickup.placeId, stops[stops.length - 1].placeId, 1);
        return {
          rideId: ride.id,
          departureAt: iso(ride.departureAt),
          pickup: shown.pickup,
          dropoff: shown.dropoff,
          vehicle: shown.vehicle,
          driver: shown.driver,
          seatsTotal: seatsOf(ride),
          seatsAvailable: ride.free,
          farePerSeat: shown.farePerSeat,
          departureCommitment: shown.departureCommitment,
          onTheWay: enRoute !== undefined,
          ...(enRoute ? { enRoute, position: positionOf(ride) } : {}),
        };
      }),
    );
  }
  if (rideId) {
    const ride = rides.find((one) => one.id === rideId);
    if (!ride) return problem(404, 'NOT_FOUND');
    const stops = ride.route.locations;
    // As the server: without a stop asked for, the first one where the ride can still be joined.
    const from = searchParams.get('pickupPlaceId') ?? (stops.slice(0, -1).find((stop) => reachable(ride, stop.placeId)) ?? stops[0]).placeId;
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
      .filter((booking) => ACTIVE_STATUSES.includes(booking.status) === ahead)
      .sort((a, b) => (Date.parse(a.pickup.at) - Date.parse(b.pickup.at)) * (ahead ? 1 : -1));
    return json({ items });
  }
  if (pathname === '/v1/bookings') {
    const sent = await body<NewBooking>();
    return once(request, 201, () => book(sent));
  }
  const booking = bookings.find((one) => one.id === bookingId);
  if (!booking) return problem(404, 'NOT_FOUND');
  if (action === 'leave-reminder') {
    const { walkMinutes } = await body<{ walkMinutes: number | null }>();
    if (booking.status !== 'CONFIRMED') return problem(409, 'INVALID_STATE');
    const { recurringBookingId } = booking;
    const later = bookings.filter((one) => recurringBookingId && one.recurringBookingId === recurringBookingId && one.pickup.at > booking.pickup.at);
    for (const one of [booking, ...later]) one.walkMinutes = walkMinutes;
    return json(booking);
  }
  if (action === 'cancellation-preview') return json(preview(booking));
  if (action === 'payments') return once(request, 201, () => startPayment(booking));
  if (action === 'rating') {
    const { stars, tags = [], comment } = await body<NewRating>();
    return once(request, 201, () => {
      if (!booking.canRate) return problem(409, 'INVALID_STATE');
      Object.assign(booking, { canRate: false, rating: { stars } });
      return { stars, tags, comment, createdAt: iso(Date.now()) };
    });
  }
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

/** For repeat-answers.ts: a ride and a booking more. Bookings made or cancelled there are the ones of these screens. */
export const sample = {
  scenario: () => scenario,
  rides: () => rides,
  bookings: () => bookings,
  bookingFor,
  end,
  fare,
  vehicleOf,
  routeOf,
};
export type SampleRide = Ride;

export function chooseRiding(name: string): boolean {
  if (name === 'off') scenario = null;
  // Offline keeps what was there, to see what the phone still shows.
  else if (name === 'down') scenario = 'down';
  else if ((SCENARIOS as readonly string[]).includes(name)) reset(name as Scenario);
  else return false;
  return true;
}
