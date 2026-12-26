/**
 * DEVELOPMENT ONLY. A small stand-in for repeating bookings, on top of the rides and bookings of riding-answers.ts. Reached
 * only through src/dev, so it is not in production bundles.
 *
 * `repeats=<scenario>` with a name from SCENARIOS on any `…/--/riding/…` link; `repeats=off` ends it (and `rides=off` the rest).
 *
 * - The form: `riding/repeat/new?rideId=evening-1&pickup=p-megenagna&dropoff=p-ayat&seats=1&repeats=none`, with `open=until|date|all`
 *   and `press=repeat` (`press=twice` also presses again after a lost answer or a new price).
 * - One of them: `riding/repeat/<id>?repeats=some`, with `open=pause|stop|edit|date` and
 *   `press=skip|undo|go` (`go`: the main button, or that of the open sheet; `edit` then keeps Mondays only). Ids: work (runs: booked, one too late to
 *   cancel, one by hand, full, skipped, soon), time, fare, both, mine, noshows (paused), driver, own, expired (ended), gone (not found).
 * - Entry points: `riding/ride/evening-1?pickup=p-megenagna&dropoff=p-ayat&repeats=none`, `riding/booking/next?repeats=none`
 *   (`booked=now` for the one right after booking), and a day of `work`: `riding/booking/work-1?repeats=some`.
 *   The reminder there: `press=walk|noleave`.
 * - My rides: `riding/ride/tomorrow?repeats=some&tab=rides`.
 */
import type { Booking } from '@/api/booking-types';
import type { MissedReason, NewRepeat, NewRepeatPreview, Repeat, RepeatDay, RepeatPatch, RepeatPreview } from '@/api/repeat-types';
import { daysOf } from '@/alerts/days';
import { addDays, addisInstant, minutesOf, toTime, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

import { answerRiding, chooseRiding, sample, type SampleRide } from './riding-answers';
import { ROUTES } from './trips-answers';

const SCENARIOS = [
  /** One for every state; nothing repeats the evening trips yet. */
  'some',
  /** Nothing repeats yet. */
  'none',
  /** The same, but the first day is full, one overlaps and one costs less. */
  'full',
  /** The first change arrives, but its answer is lost. */
  'lost',
  /** The first change never arrives. */
  'offline',
  /** Every change is refused. */
  'failed',
  /** Changed on another phone meanwhile: the first change is refused. */
  'changed',
  /** The driver changes the price while the form is open. */
  'quote',
  /** Repeated on another phone. */
  'already',
  /** Nothing can be read or sent; keeps what was there. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

interface Schedule {
  id: string;
  route: number;
  time: string;
  mask: number;
  until?: string;
}
interface Kept {
  repeat: Omit<Repeat, 'days'>;
  skipped: Set<string>;
}

const WEEKDAYS = 31;
const DAYS_AHEAD = 14;

let scenario: Scenario | null = null;
let kept: Kept[] = [];
let schedules: Schedule[] = [];
/** What keeps a day from being booked, and what is said about single days. */
let missed = new Map<string, MissedReason>();
let cheaper = new Set<string>();
let late = new Set<string>();
let answered = new Map<string, string>();
let once = false;
let dearer = 0;
let serial = 0;

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', Date: new Date().toUTCString() } });
const problem = (status: number, code: string, more: object = {}) => json({ status, code, ...more }, status);
const lost = () => new TypeError('Network request failed');

const rideOf = (schedule: Schedule, date: string) => sample.rides().find((ride) => ride.id.startsWith(`${schedule.id}-`) && isoDateInAddis(new Date(ride.departureAt)) === date);
const bookingOn = (ride: SampleRide | undefined) => sample.bookings().find((one) => one.ride.id === ride?.id && one.status === 'CONFIRMED');
const datesOf = ({ mask, until }: Schedule) => {
  const today = isoDateInAddis(new Date());
  return Array.from({ length: DAYS_AHEAD }, (_, i) => addDays(today, i + 1)).filter((date) => daysOf(mask).includes(weekdayOf(date)) && (!until || date <= until));
};

function stopsOf(schedule: Schedule, from: string, to: string) {
  const { locations } = ROUTES[schedule.route];
  const stopOf = (placeId: string) => {
    const stop = locations.find((one) => one.placeId === placeId);
    return stop && { seq: stop.seq, shown: { placeId, nameEn: stop.place.nameEn, nameAm: stop.place.nameAm, location: stop.place.location, time: later(schedule.time, stop.typicalOffsetS / 60) } };
  };
  const [pickup, dropoff] = [stopOf(from), stopOf(to)];
  return pickup && dropoff && pickup.seq < dropoff.seq ? { pickup: pickup.shown, dropoff: dropoff.shown, perSeat: sample.fare(pickup.seq, dropoff.seq) + dearer } : null;
}
const later = (time: string, minutes: number) => {
  const all = minutesOf(time) + minutes;
  return toTime(Math.floor(all / 60) % 24, all % 60);
};

function dayOf(schedule: Schedule, date: string, seats: number, perSeat: number): RepeatDay {
  const ride = rideOf(schedule, date);
  const booking = bookingOn(ride);
  const payable = etb((perSeat - (cheaper.has(date) ? 500 : 0)) * seats);
  if (ride && booking) {
    const byHand = !booking.recurringBookingId;
    return { date, rideId: ride.id, bookingId: booking.id, bookingCode: booking.code, freeToCancel: !late.has(ride.id), ...(byHand ? { byHand } : {}), state: 'BOOKED', payable: booking.fare.payable };
  }
  const reason = missed.get(`${schedule.id} ${date}`) ?? (ride && ride.free < seats ? 'FULL' : undefined);
  return { date, ...(ride ? { rideId: ride.id } : {}), state: reason ? 'MISSED' : 'OPEN', ...(reason ? { reason } : {}), payable };
}

const covers = ({ daysOfWeek, validUntil }: Pick<Repeat, 'daysOfWeek' | 'validUntil'>, date: string) => daysOf(daysOfWeek).includes(weekdayOf(date)) && (!validUntil || date <= validUntil);
const scheduleOf = ({ scheduleId }: { scheduleId: string }) => schedules.find((one) => one.id === scheduleId)!;

function whole({ repeat, skipped }: Kept): Repeat {
  const schedule = scheduleOf(repeat);
  const days = datesOf(schedule)
    .filter((date) => covers(repeat, date) || bookingOn(rideOf(schedule, date))?.recurringBookingId === repeat.id)
    .map((date) => {
      const day = dayOf(schedule, date, repeat.seats, repeat.agreedPayable.amountMinor / repeat.seats);
      return day.state !== 'BOOKED' && skipped.has(date) ? { date, rideId: day.rideId, state: 'SKIPPED' as const } : day;
    });
  return { ...repeat, days: repeat.status === 'ACTIVE' ? days : days.filter(({ state }) => state === 'BOOKED') };
}

/** Books the days that can be, and cancels for free those that no longer belong to it. */
function settle(one: Kept): void {
  const { repeat, skipped } = one;
  const schedule = scheduleOf(repeat);
  for (const date of datesOf(schedule)) {
    const ride = rideOf(schedule, date);
    if (!ride) continue;
    const booking = bookingOn(ride);
    const wanted = repeat.status === 'ACTIVE' && covers(repeat, date) && !skipped.has(date);
    if (booking && booking.recurringBookingId === repeat.id && !wanted && !late.has(ride.id)) cancel(booking);
    if (!booking && wanted && dayOf(schedule, date, repeat.seats, 0).state === 'OPEN') bookDay(ride, repeat);
  }
}

function cancel(booking: Booking): void {
  Object.assign(booking, { status: 'CANCELLED', cancelledBy: 'PASSENGER', cancelledAt: new Date().toISOString(), cancellable: false, boarding: undefined });
}

function bookDay(ride: SampleRide, { id, pickup, dropoff, seats, agreedPayable }: Omit<Repeat, 'days'>, byHand = false): void {
  // The first booking of a ride has the id of the ride, for links.
  const taken = sample.bookings().some((one) => one.id === ride.id);
  const booking = sample.bookingFor(ride, pickup.placeId, dropoff.placeId, seats, { ...(taken ? {} : { id: ride.id }), ...(byHand ? {} : { recurringBookingId: id }) });
  sample.bookings().push({ ...booking, fare: { ...booking.fare, total: agreedPayable, payable: agreedPayable } });
}

function shownOf(schedule: Schedule, seats: number, stops: NonNullable<ReturnType<typeof stopsOf>>) {
  const { plate: _plate, ...vehicle } = { plate: '', ...sample.vehicleOf({ van: true } as SampleRide) };
  return {
    scheduleId: schedule.id, scheduleDays: schedule.mask, departureTime: schedule.time, route: sample.routeOf(ROUTES[schedule.route]),
    pickup: stops.pickup, dropoff: stops.dropoff, vehicle, driver: { firstName: 'Dawit' }, seats,
  };
}

function made(id: string, schedule: Schedule, from: string, to: string, more: Partial<Repeat> = {}): Kept {
  const seats = more.seats ?? 1;
  const stops = stopsOf(schedule, from, to)!;
  return {
    repeat: {
      id, status: 'ACTIVE', daysOfWeek: schedule.mask, validFrom: isoDateInAddis(new Date()), validUntil: null, paymentMethod: 'CASH',
      ...shownOf(schedule, seats, stops), agreedPayable: etb(stops.perSeat * seats), createdAt: new Date().toISOString(), version: 0, ...more,
    },
    skipped: new Set(),
  };
}

function reset(name: Scenario): void {
  scenario = name;
  kept = [];
  missed = new Map();
  cheaper = new Set();
  late = new Set();
  answered = new Map();
  once = false;
  dearer = 0;
  const today = isoDateInAddis(new Date());
  const morning = (id: string): Schedule => ({ id, route: 0, time: '07:30', mask: WEEKDAYS });
  const evening: Schedule = { id: 'evening', route: 1, time: '17:30', mask: WEEKDAYS };
  const work = morning('work');
  schedules = [evening, work];
  const publish = (schedule: Schedule, count: number, repeatable = false) =>
    sample.rides().push(
      ...datesOf(schedule).slice(0, count).map((date, i): SampleRide => ({
        id: `${schedule.id}-${i + 1}`, route: ROUTES[schedule.route], departureAt: addisInstant(date, schedule.time).getTime(), van: true, free: 6, isNew: false, repeatable,
      })),
    );
  publish(evening, 10, name !== 'already');
  const next = sample.bookings().find(({ id }) => id === 'next');
  if (next) next.repeatable = true;
  const [first, second, third] = datesOf(evening);
  if (name === 'full') {
    missed.set(`evening ${first}`, 'FULL');
    missed.set(`evening ${second}`, 'OVERLAPPING_BOOKING');
    cheaper.add(third);
  }
  if (name === 'none' || name === 'full' || name === 'already') {
    if (name === 'already') kept = [made('elsewhere', evening, 'p-megenagna', 'p-ayat')];
    return;
  }

  publish(work, 9);
  const running = made('work', work, 'p-ayat', 'p-meskel');
  const days = datesOf(work);
  late.add('work-1');
  running.skipped.add(days[2]);
  missed.set(`work ${days[3]}`, 'FULL');
  missed.set(`work ${days[4]}`, 'OTHER_TIME');
  bookDay(rideOf(work, days[1])!, running.repeat, true);
  kept = [running];
  settle(running);

  const other = (id: string, more: Partial<Repeat>, booked = 0) => {
    const schedule = morning(id);
    schedules.push(schedule);
    const one = made(id, schedule, 'p-ayat', 'p-meskel', more);
    publish(schedule, booked);
    if (booked) {
      late.add(`${id}-1`);
      bookDay(rideOf(schedule, days[0])!, one.repeat);
    }
    kept.push(one);
  };
  const now = (time: string, minor: number) => ({ departureTime: time, pickupTime: time, dropoffTime: later(time, 50), payablePerDay: etb(minor) });
  other('time', { status: 'PAUSED', pauseReason: 'TIME_CHANGED', proposal: now('07:15', 4500) }, 1);
  other('fare', { status: 'PAUSED', pauseReason: 'FARE_CHANGED', proposal: now('07:30', 5000) });
  other('both', { status: 'PAUSED', pauseReason: 'TIME_CHANGED', proposal: now('07:15', 10000), seats: 2 });
  other('mine', { status: 'PAUSED', pauseReason: 'PASSENGER', validUntil: addDays(today, 60) });
  other('noshows', { status: 'PAUSED', pauseReason: 'NO_SHOWS' });
  other('driver', { status: 'ENDED', endReason: 'DRIVER' }, 1);
  other('own', { status: 'ENDED', endReason: 'PASSENGER' });
  other('expired', { status: 'ENDED', endReason: 'EXPIRED', validUntil: today });
}

function preview({ rideId, pickupPlaceId, dropoffPlaceId, seats, daysOfWeek }: NewRepeatPreview): Response | RepeatPreview {
  // The booking `next` was made for an evening trip.
  const nextRide = sample.bookings().find(({ id }) => id === 'next')?.ride.id;
  const schedule = schedules.find(({ id }) => rideId.startsWith(`${id}-`)) ?? (rideId === nextRide ? schedules[0] : undefined);
  if (!schedule) return problem(409, 'INVALID_STATE');
  const existing = kept.find(({ repeat }) => repeat.scheduleId === schedule.id && repeat.status !== 'ENDED');
  // `already`: it happens while the form is open.
  if (existing && !(scenario === 'already' && !once)) return problem(409, 'ALREADY_REPEATED', { recurringBookingId: existing.repeat.id });
  const stops = stopsOf(schedule, pickupPlaceId, dropoffPlaceId);
  if (!stops) return problem(409, 'INVALID_STOPS');
  const mask = (daysOfWeek ?? schedule.mask) & schedule.mask;
  if (!mask) return problem(400, 'VALIDATION_FAILED');
  const days = datesOf(schedule).map((date) => dayOf(schedule, date, seats, stops.perSeat));
  const prices = days.filter(({ date }) => daysOf(mask).includes(weekdayOf(date))).map(({ payable }) => payable?.amountMinor ?? 0);
  return { ...shownOf(schedule, seats, stops), daysOfWeek: mask, validUntil: schedule.until ?? null, payablePerDay: etb(Math.max(...prices, 0)), days };
}

function create(body: NewRepeat): Response | Kept {
  if (scenario === 'quote' && !once) {
    once = true;
    dearer = 500;
  }
  const schedule = scheduleOf(body);
  const existing = kept.find(({ repeat }) => repeat.scheduleId === body.scheduleId && repeat.status !== 'ENDED');
  if (existing) return problem(409, 'ALREADY_REPEATED', { recurringBookingId: existing.repeat.id });
  const stops = stopsOf(schedule, body.pickupPlaceId, body.dropoffPlaceId);
  if (!stops) return problem(409, 'INVALID_STOPS');
  if (body.agreedDepartureTime !== schedule.time || body.agreedPayable.amountMinor < stops.perSeat * body.seats) return problem(409, 'QUOTE_CHANGED');
  const one = made(`repeat-${++serial}`, schedule, body.pickupPlaceId, body.dropoffPlaceId, { seats: body.seats, daysOfWeek: body.daysOfWeek, validUntil: body.validUntil ?? null, agreedPayable: body.agreedPayable });
  kept.push(one);
  for (const ride of sample.rides()) if (ride.id.startsWith(`${schedule.id}-`)) ride.repeatable = false;
  for (const booking of sample.bookings()) if (booking.id === 'next') booking.repeatable = false;
  settle(one);
  return one;
}

function change(one: Kept, body: RepeatPatch): Response | null {
  const { repeat } = one;
  const { proposal } = repeat;
  if (repeat.status === 'ENDED') return problem(409, 'INVALID_STATE');
  if (body.status === 'ACTIVE' && proposal) {
    if (body.agreedDepartureTime !== proposal.departureTime || body.agreedPayable?.amountMinor !== proposal.payablePerDay.amountMinor) return problem(409, 'QUOTE_CHANGED');
    Object.assign(repeat, {
      departureTime: proposal.departureTime, agreedPayable: proposal.payablePerDay, proposal: null,
      pickup: { ...repeat.pickup, time: proposal.pickupTime }, dropoff: { ...repeat.dropoff, time: proposal.dropoffTime },
    });
  }
  if (body.status) Object.assign(repeat, { status: body.status, pauseReason: body.status === 'PAUSED' ? 'PASSENGER' : null, endReason: body.status === 'ENDED' ? 'PASSENGER' : null });
  if (body.status === 'ENDED') repeat.proposal = null;
  if (body.daysOfWeek) repeat.daysOfWeek = body.daysOfWeek;
  if (body.validUntil !== undefined) repeat.validUntil = body.validUntil;
  repeat.version += 1;
  settle(one);
  return null;
}

function skip(one: Kept, date: string, off: boolean): Response | null {
  const ride = rideOf(scheduleOf(one.repeat), date);
  const booking = bookingOn(ride);
  if (off && ride && booking && late.has(ride.id)) return problem(409, 'INVALID_STATE');
  if (off) one.skipped.add(date);
  else one.skipped.delete(date);
  if (off && booking) cancel(booking);
  settle(one);
  return null;
}

/** The first of these requests in the scenarios where something goes wrong. */
function first(name: Scenario): boolean {
  if (scenario !== name || once) return false;
  once = true;
  return true;
}

async function answerRepeats(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname } = new URL(request.url);
  if (scenario === 'down' && /^\/v1\/(recurring-seat-bookings|bookings)/.test(pathname)) throw lost();
  const [, id, date] = /^\/v1\/recurring-seat-bookings(?:\/([^/]+))?(?:\/skips\/([^/]+))?$/.exec(pathname) ?? [];
  if (!pathname.startsWith('/v1/recurring-seat-bookings')) {
    if (scenario === 'failed' && pathname.endsWith('/leave-reminder')) return problem(500, 'INTERNAL_ERROR');
    return null;
  }
  const body = <T>() => request.clone().json() as Promise<T>;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (id === 'preview') {
    const found = preview(await body<NewRepeatPreview>());
    return found instanceof Response ? found : json(found);
  }
  if (request.method === 'GET') {
    if (!id) return json(kept.filter(({ repeat }) => repeat.status !== 'ENDED').map(whole));
    const one = kept.find(({ repeat }) => repeat.id === id);
    return one ? json(whole(one)) : problem(404, 'NOT_FOUND');
  }

  if (first('offline')) throw lost();
  if (scenario === 'failed') return problem(500, 'INTERNAL_ERROR');
  if (!id) {
    // Honours the key like the server.
    const key = request.headers.get('Idempotency-Key');
    if (!key) return problem(400, 'IDEMPOTENCY_KEY_REQUIRED');
    const before = kept.find(({ repeat }) => repeat.id === answered.get(key));
    const one = before ?? create(await body<NewRepeat>());
    if (scenario === 'already') once = true;
    if (one instanceof Response) return one;
    answered.set(key, one.repeat.id);
    if (first('lost')) throw lost();
    return json(whole(one), 201);
  }
  const one = kept.find(({ repeat }) => repeat.id === id);
  if (!one) return problem(404, 'NOT_FOUND');
  let refused: Response | null;
  if (date) refused = skip(one, date, request.method === 'PUT');
  else {
    if (first('changed')) one.repeat.version += 1;
    if (request.headers.get('If-Match') !== `"${one.repeat.version}"`) return problem(412, 'PRECONDITION_FAILED');
    refused = change(one, await body<RepeatPatch>());
  }
  if (refused) return refused;
  if (first('lost')) throw lost();
  return json(whole(one));
}

/** Everything of the passenger's screens. */
export const answerPassenger = async (request: Request) => (await answerRepeats(request)) ?? answerRiding(request);

export function chooseRepeats(name: string): boolean {
  if (name === 'off') scenario = null;
  else if (name === 'down') scenario = 'down';
  else if ((SCENARIOS as readonly string[]).includes(name)) {
    // Starts from the beginning, also for the rides and bookings.
    const riding = sample.scenario();
    chooseRiding(riding && riding !== 'down' ? riding : 'busy');
    reset(name as Scenario);
  } else return false;
  return true;
}
