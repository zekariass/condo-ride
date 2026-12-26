import type { Repeat, RepeatDay, RepeatPreview } from '@/api/repeat-types';

export const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
export const day = (date: string, state: RepeatDay['state'] = 'OPEN', more: Partial<RepeatDay> = {}): RepeatDay => ({ date, state, ...more });

const shared = {
  scheduleId: 's-1',
  scheduleDays: 31,
  daysOfWeek: 31,
  departureTime: '07:20',
  route: { id: 'r', code: 'R-12', nameEn: 'r', nameAm: 'r', directionType: 'OUTBOUND' as const },
  pickup: { placeId: 'p-1', nameEn: 'Ayat', nameAm: 'አያት', time: '07:30' },
  dropoff: { placeId: 'p-2', nameEn: 'Meskel Square', nameAm: 'መስቀል አደባባይ', time: '08:10' },
  vehicle: { categoryCode: 'MINIBUS', make: 'Toyota', model: 'HiAce' },
  driver: { firstName: 'Dawit' },
  seats: 1,
  days: [],
};

export const preview = (more: Partial<RepeatPreview> = {}) => ({ ...shared, payablePerDay: etb(4500), ...more }) as RepeatPreview;
export const repeat = (more: Partial<Repeat> = {}) =>
  ({ ...shared, id: 'one', status: 'ACTIVE', validFrom: '2026-12-26', paymentMethod: 'CASH', agreedPayable: etb(4500), createdAt: '2026-12-26T06:00:00Z', version: 3, ...more }) as Repeat;
