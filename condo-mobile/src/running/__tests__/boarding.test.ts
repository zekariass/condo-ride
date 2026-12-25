import type { Manifest } from '@/api/run-types';

import { checkPin, checkQr, fromBase64Url, pinCheckOf, readPass } from '../boarding';
import { RIDE, rider, snapshot } from './support';

/** Key pair of RFC 8032 §7.1 test 1; payload, signature and hash made with Node's OpenSSL, not with our library. */
const PUBLIC_KEY = '11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo';
const BOOKING = '0193b7a2-5f10-7c3e-9b1d-3a54c2e8f001';
const PAYLOAD =
  'v1.eyJiIjoiMDE5M2I3YTItNWYxMC03YzNlLTliMWQtM2E1NGMyZThmMDAxIiwiciI6InJpZGUtMSIsInMiOjIsImV4cCI6MTc5ODQzNDYwMH0.cztMCEjCSxI6JDc_qY0VMZSgRDCXABwFGqIPMUP4wCzFv2pvH_y3GFNvzS0Mea0hyWWjNW4X8rVX2LIlBSJmBA';
const PIN_CHECK = '3a00317878729f6e12294ab50a9408ae9fd8f0ddb2b45cf3b2c7186f7134c427';
const EXPIRES = 1_798_434_600_000;
const BEFORE = EXPIRES - 60_000;

const manifestOf = (...passengers: Manifest['passengers']): Manifest => ({ ...snapshot(passengers).manifest, publicKey: PUBLIC_KEY });
const hana = rider(BOOKING, 2, 4, { seats: 2, pinCheck: PIN_CHECK });
const [, body, signature] = PAYLOAD.split('.');

describe('QR', () => {
  it('reads what the server signed', () => {
    expect(readPass(PAYLOAD, PUBLIC_KEY)).toEqual({ bookingId: BOOKING, rideId: RIDE, seats: 2, expiresAt: EXPIRES });
    expect(checkQr(PAYLOAD, manifestOf(hana), 2, BEFORE)).toEqual({ result: 'ok', passenger: hana });
  });

  it('refuses a changed payload, signature, version or key', () => {
    const other = btoa(JSON.stringify({ b: BOOKING, r: RIDE, s: 4, exp: 1_798_434_600 })).replace(/=+$/, '');
    const flipped = signature.startsWith('c') ? `d${signature.slice(1)}` : `c${signature.slice(1)}`;
    const otherKey = `21${PUBLIC_KEY.slice(2)}`;
    for (const bad of [`v1.${other}.${signature}`, `v1.${body}.${flipped}`, `v2.${body}.${signature}`, `v1.${body}`, `${PAYLOAD}.x`, `v1.${body}.`, 'https://example.com', '']) {
      expect(readPass(bad, PUBLIC_KEY)).toBeNull();
      expect(checkQr(bad, manifestOf(hana), 2, BEFORE)).toEqual({ result: 'invalid' });
    }
    expect(readPass(PAYLOAD, otherKey)).toBeNull();
    expect(readPass(PAYLOAD, '')).toBeNull();
  });

  it('refuses a second spelling of the same signature', () => {
    // The last character carries 4 unused bits.
    expect(fromBase64Url(signature)).not.toBeNull();
    expect(fromBase64Url(`${signature.slice(0, -1)}B`)).toBeNull();
    expect(fromBase64Url('a+b/')).toBeNull();
    expect(fromBase64Url('YQ==')).toBeNull();
  });

  it('says why a genuine pass does not work here', () => {
    expect(checkQr(PAYLOAD, manifestOf(hana), 2, EXPIRES)).toEqual({ result: 'expired' });
    expect(checkQr(PAYLOAD, { ...manifestOf(hana), rideId: 'ride-2' }, 2, BEFORE)).toEqual({ result: 'otherTrip' });
    expect(checkQr(PAYLOAD, manifestOf(), 2, BEFORE)).toEqual({ result: 'unknown' });
    expect(checkQr(PAYLOAD, manifestOf(hana), 1, BEFORE)).toMatchObject({ result: 'wrongStop' });
    expect(checkQr(PAYLOAD, manifestOf({ ...hana, status: 'BOARDED' }), 2, BEFORE)).toMatchObject({ result: 'alreadyDone' });
    expect(checkQr(PAYLOAD, manifestOf({ ...hana, seats: 1 }), 2, BEFORE)).toEqual({ result: 'invalid' });
  });
});

describe('PIN', () => {
  it('is hashed as the server does', () => {
    expect(pinCheckOf(BOOKING, '4821')).toBe(PIN_CHECK);
  });

  it('finds the rider, also one who missed an earlier stop', () => {
    expect(checkPin('4821', manifestOf(rider('x', 1, 3), hana), 2)).toEqual({ result: 'ok', passenger: hana });
    expect(checkPin('4821', manifestOf(hana), 3)).toMatchObject({ result: 'ok' });
    expect(checkPin('4822', manifestOf(hana), 2)).toEqual({ result: 'invalid' });
  });

  it('names the stop of a rider who gets on later, and one who is already in', () => {
    expect(checkPin('4821', manifestOf(hana), 1)).toMatchObject({ result: 'wrongStop', passenger: { bookingId: BOOKING } });
    expect(checkPin('4821', manifestOf({ ...hana, status: 'BOARDED' }), 2)).toMatchObject({ result: 'alreadyDone' });
    expect(checkPin('4821', manifestOf({ ...hana, status: 'NO_SHOW' }), 2)).toEqual({ result: 'invalid' });
  });

  it('lets the driver choose when two riders have the same one', () => {
    const twin = rider('twin', 1, 4, { pinCheck: pinCheckOf('twin', '4821') });
    expect(checkPin('4821', manifestOf(hana, twin), 2)).toMatchObject({ result: 'several', passengers: [{ bookingId: BOOKING }, { bookingId: 'twin' }] });
  });
});
