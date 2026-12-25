/**
 * Checking a rider's code on the phone, with or without a network (API specification §3.5).
 *
 * Signatures use @noble/curves: small, no native code (so it also runs in Expo Go), only BigInt and Uint8Array, which
 * Hermes has, and audited several times, last in 2026. The server checks every code again.
 */
import { ed25519 } from '@noble/curves/ed25519.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { bytesToHex, utf8ToBytes } from '@noble/hashes/utils.js';

import type { Manifest, ManifestPassenger } from '@/api/run-types';

export const PIN_LENGTH = 4;

const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_';

/** Unpadded base64url; null for anything else, also for leftover bits, so that one payload has one spelling. */
export function fromBase64Url(text: string): Uint8Array | null {
  if (text.length % 4 === 1) return null;
  const out = new Uint8Array(Math.floor((text.length * 3) / 4));
  let bits = 0;
  let value = 0;
  let at = 0;
  for (const char of text) {
    const digit = ALPHABET.indexOf(char);
    if (digit < 0) return null;
    value = (value << 6) | digit;
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      out[at++] = value >> bits;
      value &= (1 << bits) - 1;
    }
  }
  return value === 0 ? out : null;
}

interface Pass {
  bookingId: string;
  rideId: string;
  seats: number;
  expiresAt: number;
}

/** The content of a payload the server signed; null when the signature or the form is wrong. */
export function readPass(payload: string, publicKey: string): Pass | null {
  const parts = payload.trim().split('.');
  if (parts.length !== 3 || parts[0] !== 'v1') return null;
  const body = fromBase64Url(parts[1]);
  const signature = fromBase64Url(parts[2]);
  const key = fromBase64Url(publicKey);
  if (!body || signature?.length !== 64 || key?.length !== 32) return null;
  try {
    // zip215 off: the strict rules of RFC 8032, as the server's library has them.
    if (!ed25519.verify(signature, utf8ToBytes(`v1.${parts[1]}`), key, { zip215: false })) return null;
    const json = JSON.parse(String.fromCharCode(...body)) as Record<string, unknown>;
    const { b, r, s, exp } = json;
    if (typeof b !== 'string' || typeof r !== 'string' || typeof s !== 'number' || typeof exp !== 'number') return null;
    return { bookingId: b, rideId: r, seats: s, expiresAt: exp * 1000 };
  } catch {
    return null;
  }
}

/** `wrongStop`: the rider gets on later. `unknown`: a genuine pass for this trip, but the list on the phone is older. */
export type CodeCheck =
  | { result: 'ok'; passenger: ManifestPassenger }
  | { result: 'several'; passengers: ManifestPassenger[] }
  | { result: 'wrongStop'; passenger: ManifestPassenger }
  | { result: 'alreadyDone'; passenger: ManifestPassenger }
  | { result: 'invalid' | 'expired' | 'otherTrip' | 'unknown' };

const boardsHere = (passenger: ManifestPassenger, stopSeq: number) => passenger.pickupSeq <= stopSeq;

export function checkQr(payload: string, manifest: Manifest, stopSeq: number, now: number): CodeCheck {
  const pass = readPass(payload, manifest.publicKey);
  if (!pass) return { result: 'invalid' };
  if (pass.rideId !== manifest.rideId) return { result: 'otherTrip' };
  if (pass.expiresAt <= now) return { result: 'expired' };
  const passenger = manifest.passengers.find((p) => p.bookingId === pass.bookingId);
  if (!passenger) return { result: 'unknown' };
  if (passenger.seats !== pass.seats) return { result: 'invalid' };
  if (passenger.status !== 'CONFIRMED') return { result: 'alreadyDone', passenger };
  return boardsHere(passenger, stopSeq) ? { result: 'ok', passenger } : { result: 'wrongStop', passenger };
}

export function pinCheckOf(bookingId: string, pin: string): string {
  return bytesToHex(sha256(utf8ToBytes(`${bookingId}:${pin}`)));
}

/** The PIN alone says who it is. Two riders can have the same one; then the driver chooses. */
export function checkPin(pin: string, manifest: Manifest, stopSeq: number): CodeCheck {
  const matches = manifest.passengers.filter((p) => p.pinCheck === pinCheckOf(p.bookingId, pin));
  const waiting = matches.filter((p) => p.status === 'CONFIRMED');
  const here = waiting.filter((p) => boardsHere(p, stopSeq));
  if (here.length > 1) return { result: 'several', passengers: here };
  if (here.length === 1) return { result: 'ok', passenger: here[0] };
  if (waiting.length > 0) return { result: 'wrongStop', passenger: waiting[0] };
  const done = matches.find((p) => p.status === 'BOARDED');
  return done ? { result: 'alreadyDone', passenger: done } : { result: 'invalid' };
}
