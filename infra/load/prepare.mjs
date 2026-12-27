// Tokens for the simulated phones and what they know (rides, places), from the seeded database. Writes data.json and
// pins.sql into the folder given as the first argument. The signing key and the encryption key come from run.sh; both
// are throwaway or public development values.
import crypto from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const [out, container] = process.argv.slice(2);
const jwk = JSON.parse(process.env.CONDO_JWT_SIGNING_JWK);
const signingKey = crypto.createPrivateKey({ key: jwk, format: 'jwk' });
const dataKey = Buffer.from(process.env.LOAD_DATA_KEY, 'base64');

const base64 = (value) => Buffer.from(typeof value === 'string' ? value : JSON.stringify(value)).toString('base64url');
const uid = (name) => crypto.createHash('md5').update(name).digest('hex').replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5');

function token(name, roles) {
  const now = Math.floor(Date.now() / 1000);
  const claims = { iss: process.env.LOAD_ISSUER, sub: uid(name), aud: ['condo-ride-app'], iat: now, exp: now + 3600, roles };
  const head = `${base64({ alg: 'ES256', kid: jwk.kid, typ: 'JWT' })}.${base64(claims)}`;
  return `${head}.${crypto.sign('sha256', Buffer.from(head), { key: signingKey, dsaEncoding: 'ieee-p1363' }).toString('base64url')}`;
}

/** Like the API's FieldCipher: version, nonce, ciphertext and tag, bound to the row. */
function sealed(text, context) {
  const nonce = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', dataKey, nonce);
  cipher.setAAD(Buffer.from(context));
  return Buffer.concat([Buffer.from([1]), nonce, cipher.update(text), cipher.final(), cipher.getAuthTag()]).toString('hex');
}

function query(sql) {
  const rows = execFileSync('docker', ['exec', '-i', container, 'psql', '-U', 'condoride', '-d', 'condoride', '-Atc',
    `SELECT coalesce(json_agg(t), '[]') FROM (${sql}) t`], { maxBuffer: 1 << 28 });
  return JSON.parse(rows.toString());
}

const pins = query("SELECT id FROM booking.bookings WHERE status IN ('CONFIRMED', 'BOARDED')");
writeFileSync(`${out}/pins.sql`, `BEGIN;\n${pins.map(({ id }) =>
  `UPDATE booking.bookings SET boarding_pin_enc = '\\x${sealed('1234', process.env.LOAD_PIN_CONTEXT + id)}' WHERE id = '${id}';`)
  .join('\n')}\nCOMMIT;\n`);

const passengers = Array.from({ length: 10000 }, (_, i) => token(`p${i + 1}`, ['PASSENGER']));
const numbers = new Map(passengers.map((_, i) => [uid(`p${i + 1}`), i]));
writeFileSync(`${out}/data.json`, JSON.stringify({
  passengers,
  drivers: Array.from({ length: 500 }, (_, i) => ({ token: token(`d${i + 1}`, ['PASSENGER', 'DRIVER']), ride: uid(`road${i + 1}`) })),
  // Where each vehicle is, and its way as [metres, longitude, latitude].
  ways: Object.fromEntries(query(`SELECT r.id, p.offset_m AS at, (SELECT json_agg(json_build_array(l.offset_m,
    ST_X(g.location::geometry), ST_Y(g.location::geometry)) ORDER BY l.seq) FROM geo.route_locations l JOIN geo.places g ON g.id = l.place_id
    WHERE l.route_version_id = r.route_version_id) AS way FROM ride.rides r JOIN ride.ride_positions p ON p.ride_id = r.id
    WHERE r.status = 'IN_PROGRESS'`).map(({ id, at, way }) => [id, { at, way }])),
  followers: query("SELECT booker_user_id AS person, ride_id AS ride FROM booking.bookings WHERE status = 'BOARDED'")
    .map(({ person, ride }) => ({ person: numbers.get(person), ride })),
  routes: query(`SELECT array_agg(place_id ORDER BY seq) AS places FROM geo.route_locations l JOIN geo.route_versions v
    ON v.id = l.route_version_id JOIN geo.routes r ON r.id = v.route_id WHERE r.code LIKE 'LOAD-%' GROUP BY r.id`).map((r) => r.places),
  // Bookable for a while; the first one is empty.
  rides: query(`SELECT r.id, (SELECT array_agg(place_id ORDER BY seq) FROM ride.ride_stops s WHERE s.ride_id = r.id) AS places
    FROM ride.rides r WHERE r.status = 'PUBLISHED' AND r.departure_at BETWEEN now() + interval '1 hour' AND now() + interval '30 hours'
    ORDER BY (SELECT max(seats_reserved) FROM ride.ride_segments s WHERE s.ride_id = r.id), r.id`),
}));
