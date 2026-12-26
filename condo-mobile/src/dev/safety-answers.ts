/**
 * DEVELOPMENT ONLY. A small stand-in for trusted contacts, trip links and calls for help. Reached only through src/dev, so it
 * is not in production bundles.
 */
import type { Sos, TrustedContact } from '@/api/safety';

const SCENARIOS = [
  /** Two contacts. */
  'some',
  'none',
  /** Three, one of whom the SMS does not reach. */
  'full',
  /** The desk never looks. */
  'unseen',
  /** The first three calls for help do not get through. */
  'offline',
  /** The server refuses the call for help, and every change. */
  'refused',
  /** Nothing can be read or sent. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const PEOPLE: TrustedContact[] = [
  { id: 'c1', name: 'Mother', phone: '+251911234421' },
  { id: 'c2', name: 'ዮናስ', phone: '+251722451008' },
  { id: 'c3', name: 'Selamawit from Block 14', phone: '+251911987660' },
];
const MAX = 3;

let scenario: Scenario | null = null;
let contacts: TrustedContact[] = [];
let links = 0;
let call: { id: string; rideId: string; at: number; safeAt?: number; told: string[] } | null = null;
let failures = 0;
let serial = 0;

const iso = (ms: number) => new Date(ms).toISOString();
const json = (body: unknown, status = 200) =>
  new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', Date: new Date().toUTCString() } });
const problem = (status: number, code: string, detail?: string) => json({ status, code, ...(detail ? { detail } : {}) }, status);

/** The first SMS is out after two seconds, the others later; the desk looks after eight. */
function view(): Sos | null {
  if (!call) return null;
  const { id, rideId, at, safeAt, told } = call;
  const passed = Date.now() - at;
  return {
    id,
    rideId,
    raisedAt: iso(at),
    closed: false,
    contacts: told.map((name, i) => ({ name, status: scenario === 'full' && i === 2 && passed > 6_000 ? 'FAILED' : passed > 2_000 + i * 8_000 ? 'SENT' : 'PENDING' })),
    ...(scenario !== 'unseen' && passed > 8_000 ? { seenAt: iso(at + 8_000) } : {}),
    ...(safeAt ? { safeAt: iso(safeAt) } : {}),
  };
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerSafety(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname } = new URL(request.url);
  const { method } = request;
  const contact = /^\/v1\/me\/trusted-contacts(?:\/([^/]+))?$/.exec(pathname);
  const sharing = /^\/v1\/bookings\/[^/]+\/share-links$/.test(pathname);
  const sos = /^\/v1\/sos(?:\/[^/]+\/(location|safe))?$/.exec(pathname);
  if (!contact && !sharing && !sos) return null;
  const body = <T>() => request.clone().json() as Promise<T>;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');
  if (scenario === 'refused' && method !== 'GET') return problem(404, 'NOT_FOUND');

  if (contact) {
    if (method === 'GET') return json(contacts);
    if (method === 'DELETE') {
      contacts = contacts.filter((one) => one.id !== contact[1]);
      return json(null, 204);
    }
    const { name, phone } = await body<{ name: string; phone: string }>();
    if (contacts.length >= MAX) return problem(409, 'INVALID_STATE', 'You can have 3 trusted contacts. Remove one first.');
    const added = { id: `n${++serial}`, name, phone };
    contacts = [...contacts, added];
    return json(added, 201);
  }
  if (sharing) {
    if (method === 'GET') return json({ activeLinks: links });
    if (method === 'DELETE') {
      links = 0;
      return json(null, 204);
    }
    links++;
    return json({ id: `l${++serial}`, url: 'http://localhost:3101/t/sample', expiresAt: iso(Date.now() + 3_600_000) }, 201);
  }
  if (method === 'GET') return json({ sos: view() });
  if (sos?.[1] === 'safe' && call) call.safeAt = Date.now();
  if (!sos?.[1]) {
    if (scenario === 'offline' && failures++ < 3) throw new TypeError('Network request failed');
    const { rideId } = await body<{ rideId: string }>();
    if (!call || call.safeAt) call = { id: `s${++serial}`, rideId, at: Date.now(), told: contacts.map((one) => one.name) };
  }
  const answer = view();
  return answer ? json(answer) : problem(404, 'NOT_FOUND');
}

export function chooseSafety(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) {
    scenario = name as Scenario;
    contacts = name === 'none' ? [] : PEOPLE.slice(0, name === 'full' ? 3 : 2);
    links = name === 'full' ? 2 : 0;
    call = null;
    failures = 0;
  } else return false;
  return true;
}
