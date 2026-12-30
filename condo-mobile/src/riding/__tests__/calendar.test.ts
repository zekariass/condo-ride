import { calendarEntry } from '@/riding/calendar';

jest.mock('expo-file-system', () => ({}));
jest.mock('expo-sharing', () => ({}));

const stop = (at: string, lat: number, lng: number) => ({ placeId: 'p', nameEn: 'A', nameAm: 'አ', at, location: { lat, lng } }) as never;
const booking = { id: 'b-1', pickup: stop('2026-12-24T04:30:00Z', 9.02, 38.87), dropoff: stop('2026-12-24T05:05:00.000Z', 9.01, 38.76) };
const entry = (notes = 'Abebe') => calendarEntry(booking, { title: 'Ride: Ayat → Meskel', place: 'Ayat, Gate 2; left', notes }, new Date('2026-12-23T10:00:00Z'));

test('says when and where in UTC, with the signs of the format escaped', () => {
  const lines = entry('Abebe\nCR-4821').split('\r\n');
  expect(lines).toEqual(expect.arrayContaining(['DTSTART:20261224T043000Z', 'DTEND:20261224T050500Z', 'DTSTAMP:20261223T100000Z', 'LOCATION:Ayat\\, Gate 2\\; left', 'GEO:9.02;38.87', 'DESCRIPTION:Abebe\\nCR-4821']));
  expect(lines[0]).toBe('BEGIN:VCALENDAR');
  expect(lines.slice(-2)).toEqual(['END:VCALENDAR', '']);
});

test('no line is longer than 75 bytes, also in Amharic, and nothing is lost', () => {
  const text = 'አያት አደባባይ ከፋርማሲው አጠገብ ከበሩ ፊት ለፊት ይጠብቁ። '.repeat(5);
  const file = entry(text);
  for (const line of file.split('\r\n')) expect(new TextEncoder().encode(line).length).toBeLessThanOrEqual(75);
  expect(file.replaceAll('\r\n ', '')).toContain(text);
});
