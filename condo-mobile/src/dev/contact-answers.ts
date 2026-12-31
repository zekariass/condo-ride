/**
 * DEVELOPMENT ONLY. A small stand-in for calls and chat. Reached only through src/dev, so it is not in production bundles.
 */
import type { Chat, ChatMessage, Contact } from '@/api/contacts';

import { ridersOn } from './run-answers';

const SCENARIOS = [
  /** Around the ride: two new messages, and calling works. */
  'some',
  /** Too early to call. */
  'early',
  /** Nothing written yet, and calling works. */
  'none',
  /** More than an hour after the ride. */
  'over',
  /** Arrives, but the first answer is lost. */
  'lost',
  /** Everything written is answered after six seconds. */
  'quick',
  /** Nothing can be read or sent; the numbers of `some` stay on the phone. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const MINUTE = 60_000;
/** A number nobody has: the block 0911 00 00 00 is only for this. */
const PHONE = '+251911000000';

let scenario: Scenario | null = null;
let said = new Map<string, ChatMessage[]>();
let seen = new Set<string>();
let byKey = new Map<string, ChatMessage>();
let lost = false;
let serial = 0;

const iso = (ago: number) => new Date(Date.now() - ago).toISOString();
const json = (body: unknown, status = 200) => new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string) => json({ status, code }, status);
const message = (mine: boolean, ago: number, text: string, read = true): ChatMessage => ({ id: `m${++serial}`, mine, text, at: iso(ago), read: mine && read });

/** Of a passenger; the driver's list has one with messages, one answered and the rest without. */
function samples(id: string, index: number, driver: boolean): ChatMessage[] {
  if (scenario === 'none' || index > 1) return [];
  if (driver && index === 1) return [message(false, 14 * MINUTE, 'Will you be on time?'), message(true, 10 * MINUTE, '5 minutes late')];
  return driver
    ? [message(true, 9 * MINUTE, 'I leave now.'), message(false, 6 * MINUTE, 'I am at the stop, in front of the pharmacy.'), message(false, 5 * MINUTE, 'I have a red bag.')]
    : [message(true, 6 * MINUTE, 'I am at the stop, in front of the pharmacy.'), message(false, 5 * MINUTE, 'Good. I am there in 3 minutes, a silver Vitz.'), message(false, 4 * MINUTE, 'እየመጣሁ ነው።')];
}

function contactOf(id: string, firstName: string | null, index: number, driver: boolean): Contact {
  if (!said.has(id)) said.set(id, samples(id, index, driver));
  const messages = said.get(id) as ChatMessage[];
  let unread = 0;
  for (let i = messages.length - 1; i >= 0 && !messages[i].mine && !seen.has(messages[i].id); i--) unread++;
  const over = scenario === 'over';
  const early = scenario === 'early';
  return {
    bookingId: id,
    rideId: 'run',
    role: driver ? 'PASSENGER' : 'DRIVER',
    firstName,
    canWrite: !over,
    callFrom: iso(early ? -9 * 60 * MINUTE : 20 * MINUTE),
    phone: over || early ? null : PHONE,
    unread,
    last: messages[messages.length - 1] ?? null,
  };
}

function find(id: string): Contact {
  const riders = ridersOn();
  const index = riders.findIndex((rider) => rider.bookingId === id);
  return index < 0 ? contactOf(id, 'Abebe', 0, false) : contactOf(id, riders[index].firstName, index, true);
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerContacts(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname } = new URL(request.url);
  const match = /^\/v1\/contacts\/([^/]+)(\/messages|\/read)?$/.exec(pathname);
  const list = /^\/v1\/driver\/rides\/[^/]+\/contacts$/.test(pathname);
  if (!match && !list) return null;
  await new Promise((resolve) => setTimeout(resolve, 300));
  if (scenario === 'down') throw new TypeError('Network request failed');
  if (list || !match) return json(ridersOn().map(({ bookingId, firstName }, i) => contactOf(bookingId, firstName, i, true)));
  const [, id, what] = match;
  if (id === 'gone') return problem(404, 'NOT_FOUND');
  const contact = find(id);
  const messages = said.get(id) as ChatMessage[];
  if (what === '/read') {
    messages.forEach((one) => seen.add(one.id));
    return json(null, 204);
  }
  if (request.method === 'GET') {
    const chat: Chat = { contact, messages, trip: { fromEn: 'Ayat Gate 2', fromAm: 'አያት በር 2', toEn: 'Meskel Square', toAm: 'መስቀል አደባባይ', pickupAt: iso(scenario === 'early' ? -9.5 * 60 * MINUTE : -3 * MINUTE) } };
    return json(what ? chat : contact);
  }
  if (!contact.canWrite) return problem(409, 'INVALID_STATE');
  const key = request.headers.get('Idempotency-Key') ?? '';
  const known = byKey.get(key);
  if (known) return json(known, 201);
  const { text } = (await request.clone().json()) as { text: string };
  const written = message(true, 0, text, false);
  said.set(id, [...messages, written]);
  byKey.set(key, written);
  if (scenario === 'quick') {
    setTimeout(() => said.set(id, [...(said.get(id) ?? []).map((one) => ({ ...one, read: one.mine })), message(false, 0, 'One minute.')]), 6_000);
  }
  if (scenario === 'lost' && !lost) {
    lost = true;
    throw new TypeError('Network request failed');
  }
  return json(written, 201);
}

export function chooseContacts(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) {
    scenario = name as Scenario;
    said = new Map();
    seen = new Set();
    byKey = new Map();
    lost = false;
  } else return false;
  return true;
}
