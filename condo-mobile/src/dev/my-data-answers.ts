/**
 * DEVELOPMENT ONLY. A small stand-in for "Your data". Reached only through src/dev, so it is not in production bundles.
 */
import type { AccountDeletion } from '@/api/my-data';

const SCENARIOS = [
  'free',
  /** Ride credit is lost. */
  'credit',
  /** Everything that can be in the way. */
  'open',
  /** Free when looked at, but something is booked when the button is used. */
  'late',
  'full',
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const DAY = 86_400_000;
let scenario: Scenario | null = null;
let refused = false;

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const COPY = '<!doctype html><html lang="en"><meta charset="utf-8"><title>Your data at Condo Ride</title><h1>Your data at Condo Ride</h1><p>A sample page.</p></html>';

function deletion(): AccountDeletion {
  const open: AccountDeletion['open'] =
    scenario === 'open' ? ['CALL_FOR_HELP', 'BOOKED_RIDES', 'PLANNED_RIDES', 'COMMISSION_OWED', 'MONEY_HELD'] : refused ? ['BOOKED_RIDES'] : [];
  return { open, creditLost: { amountMinor: scenario === 'credit' ? 4_000 : 0, currency: 'ETB' }, daysToChangeMind: 14 };
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerMyData(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname } = new URL(request.url);
  if (pathname !== '/v1/me/deletion-request' && pathname !== '/v1/me/data-export') return null;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');
  if (request.method === 'GET') return json(deletion());
  if (scenario === 'full') return json({ status: 429, code: 'RATE_LIMITED', retryAfterSeconds: 7200 }, 429);
  if (pathname === '/v1/me/data-export') return new Response(COPY, { headers: { 'Content-Type': 'text/html;charset=UTF-8' } });
  if (scenario === 'late') refused = true;
  const { open } = deletion();
  if (open.length > 0) return json({ status: 409, code: 'ACCOUNT_IN_USE', open }, 409);
  return json({ eraseAfter: new Date(Date.now() + 14 * DAY).toISOString() });
}

export function chooseMyData(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) scenario = name as Scenario;
  else return false;
  refused = false;
  return true;
}
