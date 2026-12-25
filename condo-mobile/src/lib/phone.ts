/**
 * Ethiopian mobile numbers, the same rules as the backend's PhoneNumbers: Ethio Telecom 9x and Safaricom 7x.
 * The server stays the authority; this only lets the screen say "not a number" before a request is spent.
 */

const E164 = /^\+251[79]\d{8}$/;

/** What people type or paste (`0911 234 567`, `911234567`, `+251 91 123 4567`) → `+251911234567`, or null. */
export function normalisePhone(input: string): string | null {
  const digits = input.replace(/[\s().-]/g, '');
  let national: string;
  if (digits.startsWith('+251')) national = digits.slice(4);
  else if (digits.startsWith('00251')) national = digits.slice(5);
  else if (digits.startsWith('251') && digits.length === 12) national = digits.slice(3);
  else if (digits.startsWith('0') && digits.length === 10) national = digits.slice(1);
  else national = digits;
  const e164 = `+251${national}`;
  return E164.test(e164) ? e164 : null;
}

/**
 * Keeps what can still become a valid number while typing in the field after the fixed +251 prefix: digits only,
 * a pasted country code dropped, at most 10 digits (a leading 0 plus nine).
 */
export function cleanPhoneInput(input: string): string {
  let digits = input.replace(/\D/g, '');
  if (digits.startsWith('00251')) digits = digits.slice(5);
  else if (digits.startsWith('251') && digits.length > 10) digits = digits.slice(3);
  return digits.slice(0, digits.startsWith('0') ? 10 : 9);
}

/** National digits grouped as people read them: `91 234 5678`. */
export function formatNational(digits: string): string {
  const d = digits.startsWith('0') ? digits.slice(1) : digits;
  return [d.slice(0, 2), d.slice(2, 5), d.slice(5, 9)].filter(Boolean).join(' ');
}

/** `+251911234567` → `+251 91 123 4567`. */
export function formatE164(e164: string): string {
  return e164.startsWith('+251') ? `+251 ${formatNational(e164.slice(4))}` : e164;
}
