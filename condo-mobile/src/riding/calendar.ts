/** A booking for the phone's own calendar, as an iCalendar file (RFC 5545). Never with the PIN: calendars are shared. */
import { Directory, File, Paths } from 'expo-file-system';
import { shareAsync } from 'expo-sharing';

import type { Booking } from '@/api/booking-types';

const stamp = (at: Date) => `${at.toISOString().slice(0, 19).replace(/[-:]/g, '')}Z`;
const escaped = (text: string) => text.replace(/[\\;,]/g, '\\$&').replace(/\r?\n/g, '\\n');
const bytesOf = (letter: string) => {
  const code = letter.codePointAt(0) ?? 0;
  return code < 0x80 ? 1 : code < 0x800 ? 2 : code < 0x10000 ? 3 : 4;
};

/** No line is longer than 75 bytes; the next one goes on after a space. */
function folded(line: string): string {
  let [out, used] = ['', 0];
  for (const letter of line) {
    const bytes = bytesOf(letter);
    if (used + bytes > 74) [out, used] = [`${out}\r\n `, 1];
    out += letter;
    used += bytes;
  }
  return out;
}

export function calendarEntry({ id, pickup, dropoff }: Pick<Booking, 'id' | 'pickup' | 'dropoff'>, { title, place, notes }: { title: string; place: string; notes: string }, now: Date): string {
  const lines = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//Condo Ride//App//EN',
    'BEGIN:VEVENT',
    `UID:${id}@condo-ride`,
    `DTSTAMP:${stamp(now)}`,
    `DTSTART:${stamp(new Date(pickup.at))}`,
    `DTEND:${stamp(new Date(dropoff.at))}`,
    `SUMMARY:${escaped(title)}`,
    `LOCATION:${escaped(place)}`,
    `GEO:${pickup.location.lat};${pickup.location.lng}`,
    `DESCRIPTION:${escaped(notes)}`,
    'END:VEVENT',
    'END:VCALENDAR',
  ];
  return `${lines.map(folded).join('\r\n')}\r\n`;
}

/** Opens it in the phone's share sheet, where the calendar is one of the choices. Throws when that is not possible. */
export async function addToCalendar(entry: string, title: string): Promise<void> {
  const folder = new Directory(Paths.cache, 'calendar');
  folder.create({ intermediates: true, idempotent: true });
  const file = new File(folder, 'condo-ride.ics');
  file.create({ overwrite: true });
  file.write(entry);
  await shareAsync(file.uri, { mimeType: 'text/calendar', UTI: 'com.apple.ical.ics', dialogTitle: title });
}
