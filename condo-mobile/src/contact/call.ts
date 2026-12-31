/** When the two of a booking can call each other (technical design §15.3). */
import type { Contact } from '@/api/contacts';

export type Call =
  | { phone: string }
  /** Not yet. */
  | { from: string };

/** The server sends no time of the end while the ride is ahead or under way; the number is kept this long at most. */
const KEPT_MS = 12 * 3_600_000;

export const keptUntil = ({ openUntil, callFrom }: Pick<Contact, 'openUntil' | 'callFrom'>) => (openUntil ? Date.parse(openUntil) : Date.parse(callFrom) + KEPT_MS);

/** Null: there is nothing to offer. `saved`: from this phone, for when the server cannot be asked. */
export function callOf(contact: Contact | undefined, saved: string | null, now: number): Call | null {
  if (!contact) return saved ? { phone: saved } : null;
  if (contact.phone) return now < keptUntil(contact) ? { phone: contact.phone } : null;
  return contact.canWrite && now < Date.parse(contact.callFrom) ? { from: contact.callFrom } : null;
}
