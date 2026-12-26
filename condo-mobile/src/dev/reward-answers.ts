/**
 * DEVELOPMENT ONLY. A small stand-in for driver rewards and ride credit, to look at every state. Reached only through src/dev,
 * so it is not in production bundles.
 */
import type { CreditEntry, DriverRewards, RewardGoal, RideCredit } from '@/api/rewards';
import { addDays, weekdayOf } from '@/lib/addis-time';
import { isoDateInAddis } from '@/lib/format';

const DRIVER = [
  /** Two journeys left, two goals, one of them reached, and what was received. */
  'some',
  /** Journeys of two programmes, limits on what counts, a reward that waits for budget, every kind of ending. */
  'many',
  'none',
  'down',
] as const;
const PASSENGER = [
  /** Credit, an invitation to send, and every kind of entry. */
  'some',
  /** New here: a code can be entered. CONDO-7KQ2M works, CONDO-22222 is unknown, CONDO-33333 is one's own. */
  'new',
  'entered',
  /** Money back only. */
  'cashback',
  'none',
  'down',
] as const;

let driver: (typeof DRIVER)[number] | null = null;
let passenger: (typeof PASSENGER)[number] | null = null;

const DAY = 24 * 3_600_000;
const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const iso = (days: number) => new Date(Date.now() + days * DAY).toISOString();
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string, detail?: string) => json({ status, code, detail }, status);

const COMMUTER = { nameEn: 'Weekly commuter', nameAm: 'የሳምንቱ ተጓዥ' };
const ON_TIME = { nameEn: 'On time in December', nameAm: 'በታኅሣሥ በሰዓቱ' };
const PEAK = { nameEn: 'Full cars in peak hours', nameAm: 'በከፍተኛ ፍላጎት ሰዓት ሙሉ መኪና' };

function goal(id: string, name: typeof COMMUTER, extra: Partial<RewardGoal>): RewardGoal {
  const today = isoDateInAddis(new Date());
  return {
    id, ...name, metric: 'COMPLETED_RIDES', threshold: 20, value: 14, period: 'WEEKLY', periodEndsOn: addDays(today, 7 - weekdayOf(today)), reached: false,
    waiting: false, minRiders: 1, peakOnly: false, routes: [], vehicleCategories: [], reward: { amount: etb(30_000) }, ...extra,
  };
}

function driverRewards(): DriverRewards {
  if (driver === 'none') return { freeJourneys: [], programmes: [], awards: [] };
  const journeys = { freeJourneys: 5, maxPerJourney: etb(6_000), validDays: 30 };
  const some: DriverRewards = {
    freeJourneys: [{ awardId: 'a1', ...ON_TIME, left: 2, granted: 5, maxPerJourney: etb(6_000), expiresAt: iso(30) }],
    programmes: [goal('p1', COMMUTER, {}), goal('p2', ON_TIME, { metric: 'ON_TIME_RIDES', threshold: 30, value: 33, period: 'MONTHLY', reached: true, reward: journeys })],
    awards: [
      { id: 'a1', ...ON_TIME, freeJourneys: 5, status: 'ACTIVE', at: iso(0) },
      { id: 'a2', ...COMMUTER, amount: etb(30_000), status: 'PAID', at: iso(-6) },
    ],
  };
  if (driver === 'some') return some;
  return {
    freeJourneys: [{ awardId: 'a5', ...PEAK, left: 1, granted: 1, maxPerJourney: etb(4_000), expiresAt: iso(5) }, ...some.freeJourneys],
    programmes: [
      goal('p1', COMMUTER, { waiting: true, reached: true, value: 21, periodEndsOn: null }),
      goal('p1', COMMUTER, { value: 0 }),
      goal('p3', PEAK, {
        metric: 'OCCUPIED_SEATS', threshold: 100, value: 61, period: 'WHOLE', periodEndsOn: null, minRiders: 2, peakOnly: true, reward: { ...journeys, freeJourneys: 1 },
        routes: [{ id: 'r1', code: 'R-12', nameEn: 'Ayat → Meskel Square', nameAm: 'አያት → መስቀል አደባባይ' }, { id: 'r2', code: 'R-14', nameEn: 'Summit → Bole', nameAm: 'ሰሚት → ቦሌ' }],
      }),
    ],
    awards: [
      ...some.awards,
      { id: 'a3', ...ON_TIME, freeJourneys: 5, status: 'USED', at: iso(-1) },
      { id: 'a4', ...ON_TIME, freeJourneys: 1, status: 'EXPIRED', at: iso(-40) },
      { id: 'a6', ...COMMUTER, amount: etb(30_000), status: 'TAKEN_BACK', at: iso(-41) },
    ],
  };
}

const INVITATION = { code: 'CONDO-7KQ2M', amount: etb(3_000), friendAmount: etb(2_000), rides: 3, invited: 0, rewarded: 0 };

function rideCredit(): RideCredit {
  const empty: RideCredit = { balance: etb(0), usable: false, offers: [], canEnterCode: false, history: [] };
  switch (passenger) {
    case 'new':
      return { ...empty, invitation: INVITATION, canEnterCode: true };
    case 'entered':
      return { ...empty, invitation: INVITATION, enteredCode: { amount: etb(2_000), rides: 3, ridesMade: 1, rewarded: false } };
    case 'cashback':
      return { ...empty, offers: OFFERS };
    case 'some': {
      const entry = (id: string, type: CreditEntry['type'], amount: number, days: number, expires?: number): CreditEntry => ({ id, type, amount: etb(amount), at: iso(days), ...(expires ? { expiresAt: iso(expires) } : {}) });
      return {
        ...empty,
        balance: etb(6_550),
        offers: OFFERS.slice(0, 1),
        invitation: { ...INVITATION, invited: 2, rewarded: 1 },
        history: [
          entry('c1', 'INVITED_SOMEBODY', 3_000, 0, 90),
          entry('c2', 'CASHBACK', 1_550, -1, 89),
          entry('c3', 'EXPIRED', 500, -6),
          entry('c4', 'USED', 1_000, -8),
          entry('c5', 'TAKEN_BACK', 500, -9),
          entry('c6', 'WAS_INVITED', 2_000, -30),
          entry('c3', 'CASHBACK', 500, -96, -6),
        ],
      };
    }
    default:
      return empty;
  }
}

const OFFERS: RideCredit['offers'] = [
  { id: 'o1', nameEn: 'Back to work', nameAm: 'ወደ ሥራ', percent: 10, maxAmount: etb(1_500), peakOnly: true, routes: [], endsOn: addDays(isoDateInAddis(new Date()), 20) },
  { id: 'o2', nameEn: 'New route', nameAm: 'አዲስ መስመር', amount: etb(1_000), peakOnly: false, routes: [{ id: 'r1', code: 'R-12', nameEn: 'Ayat → Meskel Square', nameAm: 'አያት → መስቀል አደባባይ' }], endsOn: null },
];

/** Null: not about rewards, or no scenario chosen. */
export async function answerRewards(request: Request): Promise<Response | null> {
  const { pathname } = new URL(request.url);
  const mine = pathname === '/v1/driver/rewards' ? driver : pathname === '/v1/wallet' || pathname === '/v1/referrals' ? passenger : null;
  if (!mine) return null;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (mine === 'down') throw new TypeError('Network request failed');
  if (pathname === '/v1/driver/rewards') return json(driverRewards());
  if (pathname === '/v1/referrals') {
    const { code } = (await request.clone().json()) as { code: string };
    if (code === 'CONDO-22222') return problem(404, 'NOT_FOUND');
    if (code === 'CONDO-33333') return problem(409, 'INVALID_STATE', 'This is your own code. Send it to somebody else.');
    passenger = 'entered';
  }
  return json(rideCredit());
}

export function chooseDriverRewards(name: string): boolean {
  if (name !== 'off' && !(DRIVER as readonly string[]).includes(name)) return false;
  driver = name === 'off' ? null : (name as typeof driver);
  return true;
}

export function chooseRideCredit(name: string): boolean {
  if (name !== 'off' && !(PASSENGER as readonly string[]).includes(name)) return false;
  passenger = name === 'off' ? null : (name as typeof passenger);
  return true;
}
