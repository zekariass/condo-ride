/** What `GET /public/v1/trip-shares/{token}` answers (API specification §2.7, schema `SharedTrip`). */

export interface Point {
  lat: number;
  lng: number;
}

export interface SharedStop {
  nameEn: string;
  nameAm: string;
  location: Point;
  /** Planned. */
  at: string;
  /** When the vehicle gets there, or did. */
  expectedAt?: string | null;
}

export interface SharedTrip {
  state: "WAITING" | "ON_BOARD" | "ARRIVED" | "ENDED";
  name: string;
  driverSharing: boolean;
  endedAt?: string | null;
  details?: {
    driverFirstName: string;
    vehicle: { make?: string | null; model?: string | null; colourEn?: string | null; colourAm?: string | null; plate: string };
    routeNameEn: string;
    routeNameAm: string;
    from: SharedStop;
    to: SharedStop;
    position?: (Point & { recordedAt: string; stale: boolean }) | null;
  } | null;
  help?: { calledAt: string; safeAt?: string | null; location?: Point | null; locationAt?: string | null } | null;
  serverTime: string;
}

/** `gone`: the link has ended or never was. `failed`: ask again later. */
export type Answer = { trip: SharedTrip } | "gone" | "failed";

const API_URL = (process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8095").replace(/\/+$/, "");

export async function readTrip(token: string, signal: AbortSignal): Promise<Answer> {
  try {
    const response = await fetch(`${API_URL}/public/v1/trip-shares/${encodeURIComponent(token)}`, {
      signal,
      cache: "no-store",
      credentials: "omit",
      referrerPolicy: "no-referrer",
    });
    if (response.status === 404) return "gone";
    return response.ok ? { trip: (await response.json()) as SharedTrip } : "failed";
  } catch {
    return "failed";
  }
}

export const mapLink = (point: Point) => `https://www.google.com/maps/search/?api=1&query=${point.lat},${point.lng}`;

const ADDIS_MS = 3 * 3_600_000;
const PERIODS = ["ሌሊት", "ጠዋት", "ከሰዓት", "ማታ"];

/** "08:05"; in Amharic the Ethiopian clock with the international time behind it: "ጠዋት 2:05 (08:05)". */
export function clock(instant: string, language: Language): string {
  const local = new Date(Date.parse(instant) + ADDIS_MS);
  const hour = local.getUTCHours();
  const minute = String(local.getUTCMinutes()).padStart(2, "0");
  const international = `${String(hour).padStart(2, "0")}:${minute}`;
  if (language === "en") return international;
  return `${PERIODS[Math.floor(hour / 6)]} ${(hour + 6) % 12 || 12}:${minute} (${international})`;
}

export type Language = "en" | "am";

const DAYS: Record<Language, Intl.DateTimeFormat> = {
  en: new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", weekday: "short", day: "numeric", month: "short" }),
  am: new Intl.DateTimeFormat("am", { timeZone: "UTC", weekday: "long", day: "numeric", month: "long" }),
};

const LONG_DAYS: Record<Language, Intl.DateTimeFormat> = {
  en: new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", day: "numeric", month: "long", year: "numeric" }),
  am: new Intl.DateTimeFormat("am", { timeZone: "UTC", day: "numeric", month: "long", year: "numeric" }),
};

/** "1 March 2027" for "2027-03-01". */
export const longDay = (isoDate: string, language: Language) => LONG_DAYS[language].format(new Date(isoDate));

/** Like {@link clock}, with the day in front unless it is the day of `now` in Addis Ababa. */
export function moment(instant: string, now: string, language: Language): string {
  const day = (one: string) => Math.floor((Date.parse(one) + ADDIS_MS) / 86_400_000);
  const time = clock(instant, language);
  return day(instant) === day(now) ? time : `${DAYS[language].format(Date.parse(instant) + ADDIS_MS)}, ${time}`;
}

export const TEXTS = {
  en: {
    other: "አማርኛ",
    loading: "Looking for the trip…",
    waiting: "{name} is waiting for the car",
    waitingDriver: "{name} has not left yet",
    waitingBody: "Gets on at about {time}",
    waitingDriverBody: "Leaves at about {time}",
    onBoard: "{name} is on the way",
    onBoardBody: "Arrives at about {time}",
    arrived: "{name} has arrived",
    arrivedAt: "Got off at {time}",
    over: "The trip is over, so this page no longer shows where the car is.",
    ended: "This trip did not take place",
    endedBody: "It was cancelled, or {name} did not travel.",
    help: "{name} called for help",
    helpBody: "At {time}. Try to call them. If they are in danger, call the police: {police}.",
    safe: "{name} says they are safe",
    safeBody: "They called for help at {called} and said at {time} that they are safe.",
    phone: "See where their phone is",
    phoneAt: "Position of the phone from {time}",
    callPolice: "Call the police: {police}",
    getOn: "Gets on",
    gotOn: "Got on",
    start: "Start",
    arrival: "Expected arrival",
    driver: "Driver: {name}",
    car: "See the car on the map",
    carAt: "Position of the car from {time}.",
    carNone: "The position of the car is shown once it is under way.",
    updates: "This page updates by itself.",
    offline: "No connection. This is from {time}; we keep trying.",
    failed: "We cannot show the trip at the moment. We keep trying.",
    gone: "This link no longer works",
    goneBody: "The trip is over, or the person has stopped sharing it. Ask them for a new link.",
    somebody: "Somebody",
  },
  am: {
    other: "English",
    loading: "ጉዞውን እየፈለግን ነው…",
    waiting: "{name} መኪናውን እየጠበቁ ነው",
    waitingDriver: "{name} ገና አልተነሱም",
    waitingBody: "የሚሳፈሩበት ሰዓት፦ {time} ገደማ",
    waitingDriverBody: "የሚነሱበት ሰዓት፦ {time} ገደማ",
    onBoard: "{name} በጉዞ ላይ ናቸው",
    onBoardBody: "የሚደርሱበት ሰዓት፦ {time} ገደማ",
    arrived: "{name} ደርሰዋል",
    arrivedAt: "የወረዱበት ሰዓት፦ {time}",
    over: "ጉዞው አብቅቷል፤ ስለዚህ ይህ ገጽ መኪናው ያለበትን ቦታ ከእንግዲህ አያሳይም።",
    ended: "ይህ ጉዞ አልተካሄደም",
    endedBody: "ተሰርዟል፣ ወይም {name} አልተጓዙም።",
    help: "{name} የአደጋ ጥሪ አድርገዋል",
    helpBody: "ሰዓት፦ {time}። ደውለው ያግኟቸው። አደጋ ላይ ከሆኑ ለፖሊስ ይደውሉ፦ {police}።",
    safe: "{name} ደህና መሆናቸውን አሳውቀዋል",
    safeBody: "የአደጋ ጥሪ ያደረጉት {called} ሲሆን ደህና መሆናቸውን ያሳወቁት {time} ነው።",
    phone: "ስልካቸው ያለበትን ቦታ ይመልከቱ",
    phoneAt: "ስልኩ የነበረበት ቦታ፣ ሰዓት፦ {time}",
    callPolice: "ለፖሊስ ይደውሉ፦ {police}",
    getOn: "የሚሳፈሩበት",
    gotOn: "የተሳፈሩበት",
    start: "መነሻ",
    arrival: "የሚደርሱበት ሰዓት",
    driver: "ሹፌር፦ {name}",
    car: "መኪናውን በካርታ ላይ ይመልከቱ",
    carAt: "መኪናው የነበረበት ቦታ፣ ሰዓት፦ {time}።",
    carNone: "መኪናው ሲነሳ ያለበት ቦታ ይታያል።",
    updates: "ይህ ገጽ በራሱ ይታደሳል።",
    offline: "ግንኙነት የለም። ይህ የ{time} መረጃ ነው፤ መሞከራችንን እንቀጥላለን።",
    failed: "ጉዞውን አሁን ማሳየት አልቻልንም። መሞከራችንን እንቀጥላለን።",
    gone: "ይህ ሊንክ ከእንግዲህ አይሠራም",
    goneBody: "ጉዞው አብቅቷል፣ ወይም ሰውየው ማጋራቱን አቁመዋል። አዲስ ሊንክ ይጠይቋቸው።",
    somebody: "አንድ ሰው",
  },
} as const satisfies Record<Language, Record<string, string>>;

export function fill(text: string, values: Record<string, string>): string {
  return text.replace(/\{(\w+)\}/g, (whole, key: string) => values[key] ?? whole);
}
