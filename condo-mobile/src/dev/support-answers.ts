/**
 * DEVELOPMENT ONLY. A small stand-in for requests for help. Reached only through src/dev, so it is not in production bundles.
 */
import type { NewSupportCase, SupportCase, SupportConversation } from '@/api/support';

const SCENARIOS = [
  /** One answered, one waiting, two closed: `answered`, `waiting`, `closed` (one may still write), `over`. */
  'some',
  'none',
  /** Everything written is answered after four seconds. */
  'quick',
  /** Too many are open. */
  'full',
  /** Arrives, but the first answer is lost. */
  'lost',
  /** Nothing can be read or sent. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const MINUTE = 60_000;
const DAY = 24 * 60 * MINUTE;
const TRIP = { fromEn: 'Ayat Gate 2', fromAm: 'አያት በር 2', toEn: 'Meskel Square', toAm: 'መስቀል አደባባይ' };

let scenario: Scenario | null = null;
let all: SupportConversation[] = [];
let byKey = new Map<string, SupportConversation>();
let lost = false;
let serial = 0;

const iso = (ago: number) => new Date(Date.now() - ago).toISOString();
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string, detail?: string) => json({ status, code, detail }, status);

function sample(id: string, code: string, topic: SupportCase['topic'], status: SupportCase['status'], said: [mine: boolean, ago: number, text: string][], extra: Partial<SupportCase> = {}): SupportConversation {
  return {
    supportCase: { id, code, topic, status, createdAt: iso(said[0][1]), lastMessageAt: iso(said[said.length - 1][1]), canReply: true, ...extra },
    messages: said.map(([mine, ago, text], i) => ({ id: `${id}-${i}`, mine, text, at: iso(ago) })),
  };
}

const samples = (): SupportConversation[] => [
  sample('answered', 'SC-7KQ2M', 'LOST_ITEM', 'ANSWERED', [
    [true, 95 * MINUTE, 'I left my black umbrella on the back seat.'],
    [false, 80 * MINUTE, 'The driver has your umbrella and can bring it to Ayat Gate 2 tomorrow at 7:10.'],
    [true, 78 * MINUTE, 'Thank you, I will be there.'],
    [false, 12 * MINUTE, 'Good. The driver knows that you are coming.'],
  ], { trip: { ...TRIP, bookingId: 'gone', rideId: 'gone', code: 'CR-7KQ2M', departureAt: iso(3 * 60 * MINUTE) } }),
  sample('waiting', 'SC-9TR4H', 'ACCOUNT', 'OPEN', [[true, 25 * MINUTE, 'ስልክ ቁጥሬን ቀይሬያለሁ። በአዲሱ ቁጥር እንዴት ልግባ?']]),
  sample('closed', 'SC-M4W9T', 'PAYMENT', 'CLOSED', [[true, 5 * DAY, 'I paid 60 birr but the receipt says 50.'], [false, 5 * DAY - 40 * MINUTE, 'We have checked it with the driver, who gives you 10 birr back on your next ride.']]),
  sample('over', 'SC-B2C3D', 'TRIP', 'CLOSED', [[true, 40 * DAY, 'The driver did not stop at my stop.'], [false, 39 * DAY, 'We are sorry. We have talked to the driver.']], { canReply: false }),
];

function write(conversation: SupportConversation, text: string, mine: boolean): SupportConversation {
  const at = iso(0);
  const next: SupportConversation = {
    supportCase: { ...conversation.supportCase, status: mine ? 'OPEN' : 'ANSWERED', lastMessageAt: at },
    messages: [...conversation.messages, { id: `n${++serial}`, mine, text, at }],
  };
  all = [next, ...all.filter((one) => one.supportCase.id !== next.supportCase.id)];
  return next;
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerSupport(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const match = /^\/v1\/support-cases(?:\/([^/]+)(\/messages)?)?$/.exec(new URL(request.url).pathname);
  if (!match) return null;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');
  const [, id] = match;
  const found = all.find((one) => one.supportCase.id === id);
  if (id && !found) return problem(404, 'NOT_FOUND');
  if (request.method === 'GET') return json(found ?? all.map((one) => one.supportCase));

  const key = request.headers.get('Idempotency-Key') ?? '';
  const known = byKey.get(key);
  if (known) return json(known, 201);
  if (!found && scenario === 'full') return problem(409, 'INVALID_STATE', 'You have 5 open requests. Write in one of them instead.');
  const body = (await request.clone().json()) as { text: string } & NewSupportCase;
  const fresh: SupportConversation = { supportCase: { id: `c${++serial}`, code: 'SC-NEW23', topic: body.topic, status: 'OPEN', createdAt: iso(0), lastMessageAt: iso(0), canReply: true }, messages: [] };
  const conversation = write(found ?? fresh, found ? body.text : body.message, true);
  byKey.set(key, conversation);
  if (scenario === 'quick') setTimeout(() => write(all.find((one) => one.supportCase.id === conversation.supportCase.id) ?? conversation, 'Thank you. We look into it and answer you here.', false), 4_000);
  if (scenario === 'lost' && !lost) {
    lost = true;
    throw new TypeError('Network request failed');
  }
  return json(conversation, 201);
}

export function chooseSupport(name: string): boolean {
  if (name === 'off') scenario = null;
  else if ((SCENARIOS as readonly string[]).includes(name)) {
    scenario = name as Scenario;
    all = name === 'none' ? [] : samples();
    byKey = new Map();
    lost = false;
  } else return false;
  return true;
}
