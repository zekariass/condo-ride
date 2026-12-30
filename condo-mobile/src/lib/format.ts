/**
 * The single formatting utility for money, times and dates (technical design §17).
 * Screens never format these values themselves.
 */
import { addisParts, gregorianToEthiopian, toEthiopianClock, type DayPeriod, type GregorianDate } from './ethiopian';

export type Language = 'am' | 'en';
export type ClockStyle = 'ethiopian' | 'international';
export type CalendarStyle = 'ethiopian' | 'gregorian';

export interface DisplayPrefs {
  language: Language;
  clock: ClockStyle;
  calendar: CalendarStyle;
}

/** The API money object (API specification §1.2). */
export interface Money {
  amountMinor: number;
  currency: string;
}

/** ETB 120 / ETB 120.50 in English; 120 ብር / 120.50 ብር in Amharic. Santim are shown only when non-zero. */
export function formatMoney(money: Money, language: Language): string {
  if (!Number.isSafeInteger(money.amountMinor)) throw new RangeError('amountMinor must be a safe integer');
  const negative = money.amountMinor < 0;
  const abs = Math.abs(money.amountMinor);
  const major = Math.floor(abs / 100);
  const minor = abs % 100;
  const number = `${groupThousands(major)}${minor === 0 ? '' : `.${String(minor).padStart(2, '0')}`}`;
  const sign = negative ? '−' : '';
  if (money.currency === 'ETB') {
    return language === 'am' ? `${sign}${number} ብር` : `${sign}ETB ${number}`;
  }
  return `${sign}${money.currency} ${number}`;
}

const PERIOD_AM: Record<DayPeriod, string> = { morning: 'ጠዋት', afternoon: 'ከሰዓት', evening: 'ማታ', night: 'ሌሊት' };
const PERIOD_EN: Record<DayPeriod, string> = { morning: 'morning', afternoon: 'afternoon', evening: 'evening', night: 'night' };

/**
 * Time of an instant in Addis Ababa.
 * international: "07:30" · ethiopian (am): "ጠዋት 1:30" · ethiopian (en): "1:30 morning"
 */
export function formatTime(instant: Date | string, prefs: Pick<DisplayPrefs, 'clock' | 'language'>): string {
  const { hour, minute } = addisParts(toDate(instant));
  return formatClock(hour, minute, prefs);
}

/** A wall-clock time in Addis Ababa, hour 0–23, written like formatTime. */
export function formatClock(hour: number, minute: number, prefs: Pick<DisplayPrefs, 'clock' | 'language'>): string {
  const { time, period } = clockParts(hour, minute, prefs);
  if (!period) return time;
  return prefs.language === 'am' ? `${period} ${time}` : `${time} ${period}`;
}

/** The same in two pieces, for the time tiles; international time has no period. */
export function clockParts(hour: number, minute: number, prefs: Pick<DisplayPrefs, 'clock' | 'language'>): { time: string; period?: string } {
  const mm = String(minute).padStart(2, '0');
  if (prefs.clock === 'international') return { time: `${String(hour).padStart(2, '0')}:${mm}` };
  const eth = toEthiopianClock(hour, minute);
  return { time: `${eth.hour}:${mm}`, period: (prefs.language === 'am' ? PERIOD_AM : PERIOD_EN)[eth.period] };
}

const ETH_MONTHS_AM = ['መስከረም', 'ጥቅምት', 'ኅዳር', 'ታኅሣሥ', 'ጥር', 'የካቲት', 'መጋቢት', 'ሚያዝያ', 'ግንቦት', 'ሰኔ', 'ሐምሌ', 'ነሐሴ', 'ጳጉሜን'];
const ETH_MONTHS_EN = ['Meskerem', 'Tikimt', 'Hidar', 'Tahsas', 'Tir', 'Yekatit', 'Megabit', 'Miyazya', 'Ginbot', 'Sene', 'Hamle', 'Nehase', 'Pagume'];
const GREG_MONTHS_EN = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const GREG_MONTHS_AM = ['ጃንዩወሪ', 'ፌብሩወሪ', 'ማርች', 'ኤፕሪል', 'ሜይ', 'ጁን', 'ጁላይ', 'ኦገስት', 'ሴፕቴምበር', 'ኦክቶበር', 'ኖቬምበር', 'ዲሴምበር'];
const WEEKDAYS_AM = ['እሑድ', 'ሰኞ', 'ማክሰኞ', 'ረቡዕ', 'ሐሙስ', 'ዓርብ', 'ቅዳሜ'];
const WEEKDAYS_EN = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

/**
 * Date of an instant in Addis Ababa, with weekday.
 * ethiopian (am): "ረቡዕ ታኅሣሥ 15 2019" · ethiopian (en): "Wed 15 Tahsas 2019" · gregorian (en): "Wed 24 Dec 2026"
 */
export function formatDate(instant: Date | string, prefs: Pick<DisplayPrefs, 'calendar' | 'language'>, withYear = true): string {
  const { date, weekday } = addisParts(toDate(instant));
  const am = prefs.language === 'am';
  const wd = am ? WEEKDAYS_AM[weekday] : WEEKDAYS_EN[weekday];
  if (prefs.calendar === 'ethiopian') {
    const eth = gregorianToEthiopian(date);
    const month = (am ? ETH_MONTHS_AM : ETH_MONTHS_EN)[eth.month - 1];
    const ethDay = am ? `${wd} ${month} ${eth.day}` : `${wd} ${eth.day} ${month}`;
    return withYear ? `${ethDay} ${eth.year}` : ethDay;
  }
  const month = (am ? GREG_MONTHS_AM : GREG_MONTHS_EN)[date.month - 1];
  const day = am ? `${wd} ${month} ${date.day}` : `${wd} ${date.day} ${month}`;
  return withYear ? `${day} ${date.year}` : day;
}

const WEEKDAY_LETTERS_AM = ['እ', 'ሰ', 'ማ', 'ረ', 'ሐ', 'ዓ', 'ቅ'];
const WEEKDAY_LETTERS_EN = ['S', 'M', 'T', 'W', 'T', 'F', 'S'];

/** Name or one-letter form of an ISO weekday (Monday = 1 … Sunday = 7). */
export function weekdayName(iso: number, language: Language, style: 'short' | 'letter' = 'short'): string {
  const letters = language === 'am' ? WEEKDAY_LETTERS_AM : WEEKDAY_LETTERS_EN;
  const names = language === 'am' ? WEEKDAYS_AM : WEEKDAYS_EN;
  return (style === 'letter' ? letters : names)[iso % 7];
}

export function monthNames(prefs: Pick<DisplayPrefs, 'calendar' | 'language'>): readonly string[] {
  if (prefs.calendar === 'ethiopian') return prefs.language === 'am' ? ETH_MONTHS_AM : ETH_MONTHS_EN;
  return prefs.language === 'am' ? GREG_MONTHS_AM : GREG_MONTHS_EN;
}

/**
 * A calendar date with no time, such as a document's expiry (`YYYY-MM-DD`, always Gregorian in the API).
 * ethiopian (am): "ጥር 14 2022" · ethiopian (en): "14 Tir 2022" · gregorian (en): "22 Jan 2030"
 */
export function formatDay(isoDate: string, prefs: Pick<DisplayPrefs, 'calendar' | 'language'>): string {
  const gregorian = parseIsoDate(isoDate);
  const { year, month, day } = prefs.calendar === 'ethiopian' ? gregorianToEthiopian(gregorian) : gregorian;
  const name = monthNames(prefs)[month - 1];
  return prefs.language === 'am' ? `${name} ${day} ${year}` : `${day} ${name} ${year}`;
}

/**
 * From one calendar date to another, saying month and year once when they are the same.
 * gregorian (en): "21 – 27 Dec 2026", "28 Dec 2026 – 3 Jan 2027" · ethiopian (am): "ታኅሣሥ 12 – 18 2019"
 */
export function formatDayRange(from: string, to: string, prefs: Pick<DisplayPrefs, 'calendar' | 'language'>): string {
  if (from === to) return formatDay(from, prefs);
  const [a, b] = [from, to].map((isoDate) => {
    const gregorian = parseIsoDate(isoDate);
    const { year, month, day } = prefs.calendar === 'ethiopian' ? gregorianToEthiopian(gregorian) : gregorian;
    return { year, month, day, name: monthNames(prefs)[month - 1] };
  });
  const am = prefs.language === 'am';
  if (a.year !== b.year) return `${formatDay(from, prefs)} – ${formatDay(to, prefs)}`;
  if (a.month !== b.month) return am ? `${a.name} ${a.day} – ${b.name} ${b.day} ${b.year}` : `${a.day} ${a.name} – ${b.day} ${b.name} ${b.year}`;
  return am ? `${a.name} ${a.day} – ${b.day} ${b.year}` : `${a.day} – ${b.day} ${b.name} ${b.year}`;
}

/** Day of the month alone, for the axis of a chart. */
export function dayNumber(isoDate: string, calendar: CalendarStyle): number {
  const gregorian = parseIsoDate(isoDate);
  return (calendar === 'ethiopian' ? gregorianToEthiopian(gregorian) : gregorian).day;
}

export function parseIsoDate(isoDate: string): GregorianDate {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate);
  if (!match) throw new RangeError('invalid date');
  return { year: Number(match[1]), month: Number(match[2]), day: Number(match[3]) };
}

export function toIsoDate({ year, month, day }: GregorianDate): string {
  return `${String(year).padStart(4, '0')}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
}

/** The calendar date of an instant in Addis Ababa, as `YYYY-MM-DD`. */
export function isoDateInAddis(instant: Date | string): string {
  return toIsoDate(addisParts(toDate(instant)).date);
}

/** Morning / afternoon / evening greeting key by Addis local hour. */
export function greetingPeriod(instant: Date): 'morning' | 'afternoon' | 'evening' {
  const { hour } = addisParts(instant);
  if (hour >= 4 && hour < 12) return 'morning';
  if (hour >= 12 && hour < 17) return 'afternoon';
  return 'evening';
}

function toDate(instant: Date | string): Date {
  const d = typeof instant === 'string' ? new Date(instant) : instant;
  if (Number.isNaN(d.getTime())) throw new RangeError('invalid instant');
  return d;
}

function groupThousands(n: number): string {
  return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ',');
}
