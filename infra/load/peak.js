// The morning peak for k6, at about five times what the pilot expects (technical design §23): 500 drivers who send their
// position every 15 seconds, the passengers who follow them, people who search and book, and 60 people who want the
// last seats of one ride at the same moment.
import http from 'k6/http';
import exec from 'k6/execution';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const API = __ENV.API;
const SCALE = Number(__ENV.SCALE || 1);
const WARM_UP = 20;
const SECONDS = Number(__ENV.SECONDS || 60);

const load = (name) => new SharedArray(name, () => JSON.parse(open('/data/data.json'))[name]);
const passengers = load('passengers');
const drivers = load('drivers');
const followers = load('followers');
const routes = load('routes');
const rides = load('rides');
const ways = new SharedArray('ways', () => {
  const data = JSON.parse(open('/data/data.json'));
  return data.drivers.map((driver) => data.ways[driver.ride]);
});

const burst = new Counter('burst_seats');
const booked = new Counter('booked');
const full = new Counter('seats_gone');

/** Requests in a second, all the time. The warm-up is a scenario of its own, so its slow start does not count. */
function steady(name, rate) {
  const phase = (seconds, startTime, tag) => ({ executor: 'constant-arrival-rate', exec: name, rate: Math.max(1, Math.round(rate * SCALE)),
    timeUnit: '1s', duration: `${seconds}s`, startTime: `${startTime}s`, preAllocatedVUs: 20, maxVUs: 200, tags: { phase: tag } });
  return { [`${name}_warm`]: phase(WARM_UP, 0, 'warm'), [name]: phase(SECONDS, WARM_UP, 'peak') };
}

const LIMITS = { search: 300, smart: 300, position: 300, live: 300, run: 300, ride: 300, quote: 500, book: 500, home: 300 };

export const options = {
  scenarios: {
    ...steady('position', 34),
    ...steady('run', 25),
    ...steady('live', 100),
    ...steady('search', 25),
    ...steady('smart', 10),
    ...steady('ride', 15),
    ...steady('book', 5),
    ...steady('home', 20),
    lastSeats: { executor: 'per-vu-iterations', exec: 'lastSeats', vus: 60, iterations: 1, startTime: `${WARM_UP + SECONDS / 2}s`,
      tags: { phase: 'burst' } },
  },
  thresholds: {
    ...Object.fromEntries(Object.entries(LIMITS).map(([name, limit]) => [`http_req_duration{phase:peak,name:${name}}`, [`p(95)<${limit}`]])),
    'http_req_duration{phase:burst}': ['p(95)<5000'],
    'checks{phase:peak}': ['rate>0.999'],
    'checks{phase:burst}': ['rate==1'],
    // Four seats, whoever comes.
    burst_seats: ['count==4'],
    dropped_iterations: ['count<50'],
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '10s',
};

const pick = (list) => list[Math.floor(Math.random() * list.length)];
const turn = () => exec.scenario.iterationInTest;

function call(method, path, bearer, body, name, expected = [200]) {
  const headers = { Authorization: `Bearer ${bearer}`, 'Content-Type': 'application/json' };
  if (name === 'book') headers['Idempotency-Key'] = `${exec.vu.idInTest}-${exec.vu.iterationInScenario}-${Date.now()}-load-test`;
  const response = http.request(method, API + path, body && JSON.stringify(body), { headers, tags: { name } });
  if (!check(response, { [name]: (answer) => expected.includes(answer.status) })) {
    console.error(`${name}: ${response.status} ${String(response.body).slice(0, 300)}`);
  }
  return response;
}

/** Every driver in turn, on their way at 6 metres a second. */
export function position() {
  const number = turn() % drivers.length;
  const { at, way } = ways[number];
  const metres = Math.min(at + (exec.instance.currentTestRunDuration / 1000) * 6, way[way.length - 1][0]);
  const next = Math.max(1, way.findIndex(([offset]) => offset >= metres));
  const [from, to] = [way[next - 1], way[next]];
  const share = Math.min(1, Math.max(0, (metres - from[0]) / Math.max(1, to[0] - from[0])));
  call('POST', '/v1/driver/locations', drivers[number].token, { rideId: drivers[number].ride, points: [{
    lng: from[1] + (to[1] - from[1]) * share, lat: from[2] + (to[2] - from[2]) * share,
    recordedAt: new Date().toISOString(), headingDeg: 90, speedMps: 6, accuracyM: 8 }] }, 'position', [202, 204]);
}

export function run() {
  const driver = drivers[turn() % drivers.length];
  call('GET', `/v1/driver/rides/${driver.ride}/manifest`, driver.token, null, 'run');
}

export function live() {
  const { person, ride } = followers[turn() % followers.length];
  call('GET', `/v1/rides/${ride}/live`, passengers[person], null, 'live');
}

function criteria() {
  const places = pick(routes);
  const from = Math.floor(Math.random() * (places.length - 1));
  const to = from + 1 + Math.floor(Math.random() * (places.length - 1 - from));
  return { criteria: { origin: { placeId: places[from] }, destination: { placeId: places[to] }, seats: 1 } };
}

export function search() {
  call('POST', '/v1/rides/search', pick(passengers), criteria(), 'search');
}

export function smart() {
  call('POST', '/v1/rides/smart-search', pick(passengers), criteria(), 'smart');
}

export function ride() {
  const { id, places } = pick(rides);
  call('GET', `/v1/rides/${id}?pickupPlaceId=${places[0]}&dropoffPlaceId=${places[places.length - 1]}`, pick(passengers), null, 'ride');
}

export function home() {
  const path = ['/v1/bookings', '/v1/me/messages', '/v1/me/usual-ride', '/v1/me'][turn() % 4];
  call('GET', path, pick(passengers), null, 'home', [200, 204]);
}

function buy(bearer, chosen, from, to) {
  const quote = call('POST', '/v1/fare-quotes', bearer, { rideId: chosen.id, pickupPlaceId: chosen.places[from],
    dropoffPlaceId: chosen.places[to], seats: 1 }, 'quote', [201, 409]);
  if (quote.status !== 201) return quote;
  return call('POST', '/v1/bookings', bearer, { fareQuoteId: quote.json('quoteId'), paymentMethod: 'CASH', source: 'BROWSE' }, 'book',
    [201, 409]);
}

/** Passengers 5,001 to 9,900 have no trip yet; each of them books once. The first 500 numbers are for the warm-up. */
export function book() {
  const number = 5000 + (exec.scenario.name === 'book' ? 500 : 0) + (turn() % 4400);
  const chosen = rides[1 + Math.floor(Math.random() * (rides.length - 1))];
  const answer = buy(passengers[number], chosen, 0, chosen.places.length - 1);
  (answer.status === 201 ? booked : full).add(1);
}

/** Everybody wants to go the whole way with rides[0], which has 4 free seats. */
export function lastSeats() {
  const chosen = rides[0];
  const answer = buy(passengers[9900 + turn()], chosen, 0, chosen.places.length - 1);
  if (answer.status === 201) burst.add(1);
}
