/**
 * DEVELOPMENT ONLY. A small stand-in for route alerts, messages and their settings, to look at every state. Reached only
 * through src/dev, so it is not in production bundles.
 */
import type { NewSavedRoute, SavedRoute, SavedRoutePatch } from '@/api/alert-types';
import type { Message, MessageSettings } from '@/api/message-types';
import { nextDayOf } from '@/alerts/days';
import { sameAlert } from '@/alerts/draft';
import type { Language } from '@/lib/format';

import { ROUTES } from './trips-answers';

const SCENARIOS = [
  /** Three alerts, one of them off, and messages of every kind. */
  'some',
  /** The same, but every change is refused: switches go back. */
  'failed',
  /** The first change arrives, but its answer is lost. */
  'lost',
  /** Changed on another phone meanwhile: the first save of an alert is refused. */
  'changed',
  /** No alerts and no messages. */
  'none',
  /** Nothing can be read; keeps what is on the screen already. */
  'down',
] as const;
type Scenario = (typeof SCENARIOS)[number];

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;

let scenario: Scenario | null = null;
let alerts: SavedRoute[] = [];
let messages: Message[] = [];
let settings: MessageSettings = { routeAlerts: true, reminders: true, news: false };
let once = false;
let serial = 0;

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
const problem = (status: number, code: string, detail?: string) => json({ status, code, detail }, status);

const PLACES = new Map(ROUTES.flatMap((route) => route.locations.map((stop) => [stop.placeId, stop.place] as const)));
const place = (placeId: string) => ({ placeId, nameEn: PLACES.get(placeId)?.nameEn ?? placeId, nameAm: PLACES.get(placeId)?.nameAm ?? placeId });

function alertOf(body: NewSavedRoute, id = `alert-${++serial}`): SavedRoute {
  const { originPlaceId, destinationPlaceId, daysOfWeek, windowStart, windowEnd, seats = 1, maxWalkMeters = 500, alertsEnabled = true } = body;
  return {
    id,
    origin: place(originPlaceId),
    destination: place(destinationPlaceId),
    daysOfWeek,
    windowStart,
    windowEnd,
    seats,
    maxWalkMeters,
    alertsEnabled,
    createdAt: new Date().toISOString(),
    version: 0,
  };
}

/** As the server: only in answers to GET, and only while the alert is on. */
function withRides(alert: SavedRoute): SavedRoute {
  // From tomorrow, when riding-answers.ts has rides at these times.
  const day = nextDayOf(alert.daysOfWeek, '00:00', new Date());
  return alert.alertsEnabled && day ? { ...alert, nextRides: { count: alert.id === 'work' ? 3 : 0, day } } : alert;
}

type Text = [title: string, body: string];
type Sample = [type: string, category: string, ageMs: number, target: Message['target'], en: Text, am: Text];
const DAY = 24 * HOUR;
const SAMPLES: Sample[] = [
  ['ROUTE_ALERT_MATCHED', 'ROUTE_ALERT', 2 * MINUTE, { kind: 'RIDE', id: 'tomorrow', query: { pickup: 'p-ayat', dropoff: 'p-meskel', seats: '1' } },
    ['A ride for your alert', 'Tomorrow 07:00 · Ayat Gate 2 → Meskel Square'], ['ለማሳወቂያዎ የሚሆን ጉዞ', 'ነገ ጠዋት 1:00 · አያት በር 2 → መስቀል አደባባይ']],
  ['JOIN_REQUESTED', 'DRIVING', 5 * MINUTE, { kind: 'DRIVER_RIDE', id: 'run' },
    ['Someone wants to join', '1 seat from CMC to Meskel Square. Answer within 2 minutes.'], ['መቀላቀል የሚፈልግ ተሳፋሪ አለ', '1 ወንበር ከሲኤምሲ እስከ መስቀል አደባባይ። በ2 ደቂቃ ውስጥ ይመልሱ።']],
  ['SEAT_BOOKED', 'DRIVING', 20 * MINUTE, { kind: 'DRIVER_RIDE', id: 'next' },
    ['New rider on your trip', 'Tomorrow 07:00 · 2 seats from Ayat Gate 2'], ['በጉዞዎ ላይ አዲስ ተሳፋሪ', 'ነገ ጠዋት 1:00 · ከአያት በር 2 2 ወንበሮች']],
  ['ROUTE_ALERT_MATCHED', 'ROUTE_ALERT', 50 * MINUTE, { kind: 'SAVED_ROUTE', id: 'work', query: { day: nextDayOf(127, '00:00', new Date()) ?? '' } },
    ['4 rides for your alert', 'From tomorrow 07:00 · Ayat Gate 2 → Meskel Square'], ['ለማሳወቂያዎ 4 ጉዞዎች', 'ከነገ ጠዋት 1:00 ጀምሮ · አያት በር 2 → መስቀል አደባባይ']],
  ['JOIN_ACCEPTED', 'BOOKING', DAY, { kind: 'BOOKING', id: 'next' },
    ['The driver accepted', 'You join at CMC, at about 08:12.'], ['አሽከርካሪው ተቀብለዋል', 'በሲኤምሲ ይቀላቀላሉ፤ በግምት ጠዋት 2:12።']],
  ['CASH_RESTORED', 'ACCOUNT', DAY + HOUR, { kind: 'DRIVER_WALLET', id: 'wallet' },
    ['Cash bookings are back on', 'Your commission payment was approved.'], ['የጥሬ ገንዘብ ማስያዣ እንደገና ተከፍቷል', 'የኮሚሽን ክፍያዎ ጸድቋል።']],
  ['RIDE_CANCELLED', 'BOOKING', 3 * DAY, { kind: 'BOOKING', id: 'cancelled' },
    ['Your driver cancelled', 'Fri 07:00, Ayat Gate 2 → Bole. Nothing to pay. See other rides.'], ['አሽከርካሪዎ ጉዞውን ሰርዟል', 'ዓርብ ጠዋት 1:00፣ አያት በር 2 → ቦሌ። ምንም አይከፍሉም። ሌሎች ጉዞዎችን ይመልከቱ።']],
  ['DOCUMENT_EXPIRING', 'ACCOUNT', 3 * DAY + HOUR, { kind: 'DRIVER_APPLICATION', id: 'application' },
    ['Your insurance ends in 14 days', 'Send the new one so you can keep publishing trips.'], ['ኢንሹራንስዎ ከ14 ቀናት በኋላ ያበቃል', 'ጉዞ ማተም እንዲቀጥሉ አዲሱን ይላኩ።']],
  ['BOOKING_CONFIRMED', 'BOOKING', 4 * DAY, { kind: 'BOOKING', id: 'gone' },
    ['Your seat is booked', 'Fri 07:00, Ayat Gate 2 → Bole · CR-7KQ2M'], ['ወንበርዎ ተይዟል', 'ዓርብ ጠዋት 1:00፣ አያት በር 2 → ቦሌ · CR-7KQ2M']],
  ['SOMETHING_NEW', 'LATER', 5 * DAY, { kind: 'SOMEWHERE_NEW', id: 'x' },
    ['A message of a later version', 'It has a type and a target this app does not know.'], ['የወደፊት ስሪት መልዕክት', 'ይህ መተግበሪያ የማያውቀው ዓይነት ነው።']],
  ['REPEAT_STARTED', 'BOOKING', 5 * DAY + HOUR, { kind: 'RECURRING_BOOKING', id: 'work' },
    ['Your ride repeats', 'Mon–Fri 07:30 · 8 days are booked'], ['ጉዞዎ ይደጋገማል', 'ሰኞ–ዓርብ ጠዋት 1:30 · 8 ቀናት ተይዘዋል']],
  ['REPEAT_PAUSED_CHANGED', 'BOOKING', 5 * DAY + 2 * HOUR, { kind: 'RECURRING_BOOKING', id: 'time' },
    ['The driver changed the time', 'Look at the new time to go on.'], ['አሽከርካሪው ሰዓቱን ቀይሯል', 'ለመቀጠል አዲሱን ሰዓት ይመልከቱ።']],
  ['RIDES_TOMORROW', 'REMINDER', 5 * DAY + 3 * HOUR, { kind: 'BOOKING', id: 'next' },
    ['Your ride tomorrow', '17:45 · Megenagna → Ayat Gate 2'], ['የነገ ጉዞዎ', 'ከሰዓት 11:45 · መገናኛ → አያት በር 2']],
  ['RIDES_TOMORROW', 'REMINDER', 5 * DAY + 4 * HOUR, null,
    ['You have 2 rides tomorrow', 'The first is at 07:30.'], ['ነገ 2 ጉዞዎች አሉዎት', 'የመጀመሪያው ጠዋት 1:30 ነው።']],
  ['TRIPS_TOMORROW', 'REMINDER', 5 * DAY + 5 * HOUR, null,
    ['You drive 2 trips tomorrow', 'The first leaves at 07:30.'], ['ነገ 2 ጉዞዎችን ያሽከረክራሉ', 'የመጀመሪያው ጠዋት 1:30 ይነሳል።']],
];
const UNREAD = 4;
/** More than one page. */
const OLDER = 16;
/** New messages have new ids, also when the same scenario starts again. */
let started = 0;

function messagesIn(language: Language): Message[] {
  started += 1;
  const older = Array.from({ length: OLDER }, (_, i): Sample => {
    const [type, category, , target, en, am] = SAMPLES[8];
    return [type, category, (6 + i) * DAY, target, en, am];
  });
  return [...SAMPLES, ...older].map(([type, category, age, target, en, am], i) => {
    const [title, body] = language === 'am' ? am : en;
    return { id: `message-${started}-${i}`, type, category, title, body, target, createdAt: new Date(Date.now() - age).toISOString(), read: i >= UNREAD };
  });
}

function change(): Response | null {
  if (scenario === 'failed') return problem(500, 'INTERNAL_ERROR');
  return null;
}

/** The change has been made, but nobody hears of it. */
function losesAnswer(): boolean {
  if (scenario !== 'lost' || once) return false;
  once = true;
  return true;
}

function patched(alert: SavedRoute, body: SavedRoutePatch): SavedRoute {
  const { originPlaceId, destinationPlaceId, ...rest } = body;
  return {
    ...alert,
    ...(originPlaceId ? { origin: place(originPlaceId) } : {}),
    ...(destinationPlaceId ? { destination: place(destinationPlaceId) } : {}),
    ...rest,
    version: alert.version + 1,
  };
}

async function answerAlerts(request: Request, id: string | undefined): Promise<Response> {
  const body = <T>() => request.clone().json() as Promise<T>;
  if (!id) {
    if (request.method === 'GET') return json(alerts.map(withRides));
    const sent = await body<NewSavedRoute>();
    const refused = change();
    if (refused) return refused;
    if (alerts.some((alert) => sameAlert(alert, sent))) return problem(409, 'INVALID_STATE', 'You already have this alert.');
    const made = alertOf(sent);
    alerts = [made, ...alerts];
    if (losesAnswer()) throw new TypeError('Network request failed');
    return json(made, 201);
  }
  const alert = alerts.find((one) => one.id === id);
  if (request.method === 'DELETE') {
    const refused = change();
    if (refused) return refused;
    alerts = alerts.filter((one) => one.id !== id);
    return new Response(null, { status: 204 });
  }
  if (!alert) return problem(404, 'NOT_FOUND');
  if (request.method === 'GET') return json(withRides(alert));
  const refused = change();
  if (refused) return refused;
  if (scenario === 'changed' && !once) {
    once = true;
    alert.version += 1;
  }
  if (request.headers.get('If-Match') !== `"${alert.version}"`) return problem(412, 'PRECONDITION_FAILED');
  const next = patched(alert, await body<SavedRoutePatch>());
  alerts = alerts.map((one) => (one.id === id ? next : one));
  if (losesAnswer()) throw new TypeError('Network request failed');
  return json(next);
}

/** Null: not one of these requests, or no scenario chosen. */
export async function answerMessages(request: Request): Promise<Response | null> {
  if (!scenario) return null;
  const { pathname, searchParams } = new URL(request.url);
  const [, alertId] = /^\/v1\/me\/saved-routes(?:\/([^/]+))?$/.exec(pathname) ?? [];
  const isAlerts = pathname.startsWith('/v1/me/saved-routes');
  if (!isAlerts && !['/v1/me/messages', '/v1/me/messages/read', '/v1/me/message-settings'].includes(pathname)) return null;
  await new Promise((resolve) => setTimeout(resolve, 400));
  if (scenario === 'down') throw new TypeError('Network request failed');
  if (isAlerts) return answerAlerts(request, alertId);

  if (pathname === '/v1/me/messages/read') {
    const { upTo } = (await request.clone().json()) as { upTo: string };
    const at = messages.findIndex((message) => message.id === upTo);
    messages = messages.map((message, i) => (at >= 0 && i >= at ? { ...message, read: true } : message));
    return new Response(null, { status: 204 });
  }
  if (pathname === '/v1/me/messages') {
    const start = Number(searchParams.get('cursor') ?? 0);
    const end = start + Number(searchParams.get('limit') ?? 20);
    return json({ items: messages.slice(start, end), unread: messages.filter((message) => !message.read).length, ...(end < messages.length ? { nextCursor: String(end) } : {}) });
  }
  if (request.method === 'PATCH') {
    const refused = change();
    if (refused) return refused;
    settings = { ...settings, ...((await request.clone().json()) as Partial<MessageSettings>) };
  }
  return json(settings);
}

export function chooseMessages(name: string, language: Language): boolean {
  if (name === 'off') scenario = null;
  // Offline keeps what was there, to see what the phone still shows.
  else if (name === 'down') scenario = 'down';
  else if ((SCENARIOS as readonly string[]).includes(name)) {
    scenario = name as Scenario;
    once = false;
    settings = { routeAlerts: true, reminders: true, news: false };
    const some = name !== 'none';
    messages = some ? messagesIn(language) : [];
    alerts = some
      ? [
          alertOf({ originPlaceId: 'p-ayat', destinationPlaceId: 'p-meskel', daysOfWeek: 127, windowStart: '07:00', windowEnd: '08:30' }, 'work'),
          alertOf({ originPlaceId: 'p-meskel', destinationPlaceId: 'p-ayat', daysOfWeek: 31, windowStart: '17:30', windowEnd: '19:00', seats: 2 }, 'home'),
          alertOf({ originPlaceId: 'p-summit', destinationPlaceId: 'p-bole', daysOfWeek: 32, windowStart: '09:00', windowEnd: '11:00', alertsEnabled: false }, 'weekend'),
        ]
      : [];
  } else return false;
  return true;
}
