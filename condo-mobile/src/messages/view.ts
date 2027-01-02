/** What the lists of messages show: days, when each was sent and the sign in front. */
import type { Message } from '@/api/message-types';
import type { IconName } from '@/components/ui';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { addDays } from '@/lib/addis-time';
import { formatTime, isoDateInAddis, type DisplayPrefs } from '@/lib/format';
import { dayText } from '@/trips/texts';

export function groupMessages<T extends Pick<Message, 'createdAt'>>(messages: T[]): { day: string; items: T[] }[] {
  const groups: { day: string; items: T[] }[] = [];
  for (const message of messages) {
    const day = isoDateInAddis(message.createdAt);
    const last = groups[groups.length - 1];
    if (last?.day === day) last.items.push(message);
    else groups.push({ day, items: [message] });
  }
  return groups;
}

export function messageDay(day: string, now: Date, m: Messages, prefs: DisplayPrefs): string {
  return day === addDays(isoDateInAddis(now), -1) ? m.messages.yesterday : dayText(day, now, m, prefs);
}

/**
 * "2 min ago" while that says more than the time, then the time. `withDay`: the list does not say the day, so it is
 * said here once it is not today any more.
 */
export function sentText(createdAt: string, now: Date, m: Messages, prefs: DisplayPrefs, withDay = false): string {
  // The phone's clock may be behind the server's.
  const minutes = Math.max(0, Math.floor((now.getTime() - Date.parse(createdAt)) / 60_000));
  if (minutes < 1) return m.messages.now;
  if (minutes < 60) return interpolate(m.messages.minutesAgo, { count: minutes });
  const day = isoDateInAddis(createdAt);
  const time = formatTime(createdAt, prefs);
  return withDay && day < isoDateInAddis(now) ? `${messageDay(day, now, m, prefs)}, ${time}` : time;
}

/** Something was lost or has to be done. */
const ATTENTION = [
  'JOIN_DECLINED',
  'JOIN_EXPIRED',
  'JOIN_PAY_NOW',
  'SEAT_NOT_PAID',
  'RIDE_CANCELLED',
  'RIDE_NOT_OPERATED',
  'RIDE_NOT_OPERATED_DRIVER',
  'REPEAT_DAYS_MISSED',
  'REPEAT_PAUSED_NO_SHOWS',
  'REPEAT_PAUSED_CHANGED',
  'REPEAT_ENDED',
  'DRIVER_CHANGES_REQUESTED',
  'DRIVER_REJECTED',
  'DRIVER_SUSPENDED',
  'DOCUMENT_REJECTED',
  'DOCUMENT_EXPIRING',
  'DOCUMENT_EXPIRED',
  'CASH_PAUSED',
];
const ICONS: Record<string, IconName> = { BOOKING: 'ticket', DRIVING: 'people', ACCOUNT: 'person', ROUTE_ALERT: 'live', REMINDER: 'clock' };

export function signOf({ type, category }: Pick<Message, 'type' | 'category'>): { icon: IconName; attention: boolean } {
  return ATTENTION.includes(type) ? { icon: 'bolt', attention: true } : { icon: type.startsWith('REPEAT_') ? 'repeat' : type.startsWith('SUPPORT_') ? 'help' : type.startsWith('CHAT_') ? 'chat' : type.startsWith('REWARD_') || type.startsWith('CREDIT_') ? 'gift' : (ICONS[category] ?? 'bell'), attention: false };
}

/** Up to 99 fit on the bell and the tab. */
export function badgeText(unread: number): string | undefined {
  return unread > 0 ? (unread > 99 ? '99+' : String(unread)) : undefined;
}
