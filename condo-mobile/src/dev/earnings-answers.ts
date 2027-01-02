/**
 * DEVELOPMENT ONLY. A small stand-in for the driver's earnings and commission (M4 contract, Core items 3, 6 and 8), with
 * sample amounts and a sample account. Completing the trip of run-answers.ts adds to it. Reached only through src/dev.
 */
import type {
  CashEligibility,
  CommissionStatus,
  DriverEarnings,
  DriverWallet,
  EarningsPeriod,
  Liability,
  PayToAccount,
  WalletTransaction,
} from '@/api/earnings-types';
import { oldestDate, rangeOf } from '@/earnings/period';
import { addDays, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

const SCENARIOS = [
  /** Six unpaid trips, well below both limits. */
  'fine',
  /** Eight unpaid trips, the oldest partly paid. */
  'near',
  /** Over the amount. */
  'paused',
  /** Ten trips. */
  'trips',
  /** Over the amount, but staff allowed cash for two days. */
  'allowed',
  /** Nothing owed, some paid ahead. */
  'prepaid',
  /** Money from rewards, less than the commission owed. */
  'rewards',
  /** Every kind of change, and more than one page of trips. */
  'long',
  /** No trip driven yet. */
  'none',
  /** No account configured / two accounts. */
  'noaccount',
  'accounts',
  /** Nothing can be read. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const MAX_AMOUNT = 100_000;
const WARNING_PERCENT = 80;
const DAY = 24 * 3_600_000;

const SAMPLE: PayToAccount[] = [{ bankEn: 'Sample Bank', bankAm: 'የናሙና ባንክ', accountName: 'Condo Ride (sample)', accountNumber: '0000 0000 0000' }];
const SECOND: PayToAccount = { bankEn: 'Second Sample Bank', bankAm: 'ሁለተኛ የናሙና ባንክ', accountName: 'Condo Ride (sample)', accountNumber: '1111 1111 1111' };
const OUT = { code: 'R-12', nameEn: 'Ayat → Meskel Square', nameAm: 'አያት → መስቀል አደባባይ' };
const BACK = { code: 'R-12B', nameEn: 'Meskel Square → Ayat', nameAm: 'መስቀል አደባባይ → አያት' };

let scenario: Scenario | null = null;
let maxRides = 10;
let earned = 0;
let unpaid: Liability[] = [];
let changes: WalletTransaction[] = [];
let prepaid = 0;
let extraNet = 0;
let serial = 0;

const id = () => `55555555-5555-4555-8555-${String(++serial).padStart(12, '0')}`;
const now = () => new Date().toISOString();

function change(type: WalletTransaction['type'], amount: number, at: string, routeCode?: string): void {
  changes.unshift({ id: id(), at, type, amount: etb(amount), ...(routeCode ? { rideId: id(), routeCode } : {}) });
}

function owe(amounts: number[], paidOfFirst = 0): void {
  amounts.forEach((amount, i) => {
    const route = i % 2 ? BACK : OUT;
    const completedAt = new Date(Date.now() - Math.ceil((amounts.length - i) / 2) * DAY - (i % 2 ? 0 : 9 * 3_600_000)).toISOString();
    unpaid.push({
      id: id(), rideId: id(), route, completedAt, cashFares: etb(Math.round(amount / 0.15)), amount: etb(amount),
      outstanding: etb(i === 0 ? amount - paidOfFirst : amount), status: i === 0 && paidOfFirst ? 'PARTIALLY_SETTLED' : 'OPEN',
    });
    change('COMMISSION', amount, completedAt, route.code);
    if (i === 0 && paidOfFirst) change('PAYMENT', paidOfFirst, new Date(Date.parse(completedAt) + 3_600_000).toISOString());
  });
}

const owed = () => unpaid.reduce((sum, { outstanding }) => sum + outstanding.amountMinor, 0);

function eligibility(): CashEligibility {
  const outstanding = owed();
  const [rides, amount] = [unpaid.length >= maxRides, outstanding >= MAX_AMOUNT];
  const allowed = scenario === 'allowed';
  const eligible = allowed || !(rides || amount);
  return {
    eligible,
    warning: unpaid.length * 100 >= maxRides * WARNING_PERCENT || outstanding * 100 >= MAX_AMOUNT * WARNING_PERCENT,
    unsettledRides: unpaid.length,
    maxRides,
    outstanding: etb(outstanding),
    maxOutstanding: etb(MAX_AMOUNT),
    warningAtPercent: WARNING_PERCENT,
    ...(allowed ? { overrideUntil: new Date(Math.ceil(Date.now() / DAY) * DAY + DAY + 15 * 3_600_000).toISOString() } : {}),
    ...(eligible ? {} : { reason: rides && amount ? ('BOTH' as const) : rides ? ('MAX_RIDES' as const) : ('MAX_AMOUNT' as const) }),
  };
}

function reset(name: Scenario): void {
  scenario = name;
  maxRides = 10;
  unpaid = [];
  changes = [];
  prepaid = 0;
  earned = 0;
  extraNet = 0;
  serial = 0;
  if (name === 'none' || name === 'down') return;
  if (name === 'prepaid') {
    change('COMMISSION', 12_400, new Date(Date.now() - 3 * DAY).toISOString(), 'R-12');
    change('PAYMENT', 40_000, new Date(Date.now() - 2 * DAY).toISOString());
    change('TO_PREPAID', 27_600, new Date(Date.now() - 2 * DAY).toISOString());
    change('COMMISSION', 11_600, new Date(Date.now() - DAY).toISOString(), 'R-12B');
    change('FROM_PREPAID', 11_600, new Date(Date.now() - DAY).toISOString());
    prepaid = 16_000;
    return;
  }
  if (name === 'rewards') {
    owe([10_800, 11_200, 10_800, 11_200, 10_800, 11_200, 10_800, 5_200]);
    earned = 30_000;
    change('REWARD', earned, now());
    return;
  }
  if (name === 'trips') return owe(Array(10).fill(6_200));
  if (name === 'long') {
    maxRides = 40;
    change('CORRECTION', 5_400, new Date(Date.now() - 30 * DAY).toISOString(), 'R-12');
    change('WRITE_OFF', 3_050, new Date(Date.now() - 29 * DAY).toISOString(), 'R-12B');
    return owe(Array.from({ length: 27 }, (_, i) => 2_000 + i * 50));
  }
  if (name === 'near') return owe([10_800, 11_200, 10_800, 11_200, 10_800, 11_200, 10_800, 12_400], 7_200);
  if (name === 'paused' || name === 'allowed') return owe([10_800, 11_200, 12_400, 10_800, 11_200, 12_400, 11_600, 11_200, 12_400]);
  owe([7_200, 7_400, 7_000, 7_600, 6_900, 7_400]);
}

/** The same amount for the same day every time; nothing on Sundays, after today and before the first trip. */
function dayOf(date: string, today: string) {
  const seed = [...date].reduce((sum, char) => (sum * 31 + char.charCodeAt(0)) % 9973, 7);
  const trips = scenario === 'none' || date > today || weekdayOf(date) === 7 ? 0 : 1 + (seed % 3);
  const fares = trips * (12_000 + (seed % 40) * 100);
  const mine = date === today ? extraNet : 0;
  return { date, fares: fares + mine, trips: trips + (mine ? 1 : 0), riders: trips * 3 + (mine ? 3 : 0) };
}

function earnings(period: EarningsPeriod, date: string, today: string): DriverEarnings {
  const sum = (from: string, to: string) => {
    const days = [];
    for (let day = from; day <= to; day = addDays(day, 1)) {
      const of = dayOf(day, today);
      const commission = Math.round(of.fares * 0.15);
      days.push({ ...of, commission, net: of.fares - commission });
    }
    return days;
  };
  const { from, to } = rangeOf(period, date);
  const days = sum(from, to);
  const before = rangeOf(period, addDays(from, -1));
  const total = (key: 'fares' | 'commission' | 'net' | 'trips' | 'riders', of = days) => of.reduce((all, day) => all + day[key], 0);
  const seats = total('trips') * 4;
  return {
    period, from, to,
    net: etb(total('net')), previousNet: etb(total('net', sum(before.from, before.to))),
    fares: etb(total('fares')), cashFares: etb(total('fares')), digitalFares: etb(0), commission: etb(total('commission')), pickupSurcharges: etb(0),
    trips: total('trips'), riders: total('riders'),
    ...(seats ? { seatFillPercent: Math.min(100, Math.round((total('riders') / seats) * 100)) } : {}),
    days: days.map((day) => ({ date: day.date, net: etb(day.net), trips: day.trips })),
  };
}

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

function pageOf<T>(items: T[], params: URLSearchParams): Response {
  const start = Number(params.get('cursor') ?? 0);
  const end = start + Number(params.get('limit') ?? 20);
  return json({ items: items.slice(start, end), ...(end < items.length ? { nextCursor: String(end) } : {}) });
}

/** Null: not about money, or no scenario chosen. */
export async function answerEarnings(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname, searchParams } = new URL(request.url);
  if (!['/v1/driver/wallet', '/v1/driver/wallet/transactions', '/v1/driver/wallet/pay-from-earnings', '/v1/driver/liabilities', '/v1/driver/earnings'].includes(pathname)) return null;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');
  if (pathname === '/v1/driver/liabilities') return pageOf(searchParams.get('status') === 'CLOSED' ? [] : unpaid, searchParams);
  if (pathname === '/v1/driver/wallet/transactions') return pageOf([...changes].sort((a, b) => Date.parse(b.at) - Date.parse(a.at)), searchParams);
  if (pathname === '/v1/driver/earnings') {
    const today = isoDateInAddis(new Date());
    const date = searchParams.get('date') ?? today;
    if (date > today || date < oldestDate(today)) return json({ status: 400, code: 'VALIDATION_FAILED' }, 400);
    return json(earnings((searchParams.get('period') ?? 'DAY') as EarningsPeriod, date, today));
  }
  if (pathname === '/v1/driver/wallet/pay-from-earnings') {
    let rest = Math.min(earned, owed());
    earned -= rest;
    change('FROM_EARNINGS', rest, now());
    while (rest > 0) {
      const paid = Math.min(rest, unpaid[0].outstanding.amountMinor);
      rest -= paid;
      if (paid === unpaid[0].outstanding.amountMinor) unpaid.shift();
      else unpaid[0] = { ...unpaid[0], outstanding: etb(unpaid[0].outstanding.amountMinor - paid), status: 'PARTIALLY_SETTLED' };
    }
  }
  const wallet: DriverWallet = {
    commissionOwed: etb(owed()),
    prepaidBalance: etb(prepaid),
    earningsBalance: etb(earned),
    cashEligibility: eligibility(),
    payTo: scenario === 'noaccount' ? [] : scenario === 'accounts' ? [...SAMPLE, SECOND] : SAMPLE,
    ...(unpaid[0] ? { oldestOwedSince: unpaid[0].completedAt } : {}),
  };
  return json(wallet);
}

/** The commission of a trip just completed, as the server settles it. Undefined: no scenario, like a server before M4. */
export function settleTrip(fares: number, charged: number): CommissionStatus | undefined {
  if (!scenario || scenario === 'down') return undefined;
  // With rewards there is a free journey, up to ETB 20.
  const waived = scenario === 'rewards' ? Math.min(charged, 2000) : 0;
  const commission = charged - waived;
  const fromPrepaid = Math.min(prepaid, commission);
  const rest = commission - fromPrepaid;
  prepaid -= fromPrepaid;
  extraNet += fares;
  if (commission > 0) change('COMMISSION', commission, now(), OUT.code);
  if (fromPrepaid > 0) change('FROM_PREPAID', fromPrepaid, now());
  if (rest > 0) {
    unpaid.push({ id: id(), rideId: id(), route: OUT, completedAt: now(), cashFares: etb(fares), amount: etb(commission), outstanding: etb(rest), status: fromPrepaid ? 'PARTIALLY_SETTLED' : 'OPEN' });
  }
  return { waived: etb(waived), owedForThisRide: etb(rest), paidFromPrepaid: etb(fromPrepaid), paidFromEarnings: etb(0), totalOwed: etb(owed()), cashEligibility: eligibility() };
}

export function chooseEarnings(name: string): boolean {
  if (name === 'off') scenario = null;
  // Keeps what was there, to see what the phone still shows.
  else if (name === 'down') scenario = 'down';
  else if ((SCENARIOS as readonly string[]).includes(name)) reset(name as Scenario);
  else return false;
  return true;
}
