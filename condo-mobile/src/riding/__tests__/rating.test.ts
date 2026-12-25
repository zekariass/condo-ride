import { ApiError, NETWORK_ERROR } from '@/api/client';

import { rateRide, ratingOf, tagsFor, toggleTag, type RatingAttempt } from '../rating';

const failing = (code: string, status = 409) => async () => Promise.reject(new ApiError({ status, code }));
let keys = 0;
const newKey = () => `key-${++keys}`;

it('sends only what is on the screen', () => {
  expect(ratingOf(5, ['ON_TIME', 'LATE'], '  ')).toEqual({ stars: 5, tags: ['ON_TIME'] });
  expect(ratingOf(2, ['ON_TIME'], ' Too fast ')).toEqual({ stars: 2, comment: 'Too fast' });
  expect(ratingOf(4, [], 'x'.repeat(600)).comment).toHaveLength(500);
  expect(tagsFor(3)).toHaveLength(8);
});

it('takes four tags at most', () => {
  const four = [...tagsFor(5)];
  expect(toggleTag(four, 'LATE')).toEqual(four);
  expect(toggleTag(four, 'ON_TIME')).toHaveLength(3);
});

it('repeats the same rating with the same key after a lost answer, and an edited one with a new key', async () => {
  const lost = await rateRide({ stars: 5 }, null, { newKey, send: failing(NETWORK_ERROR, 0) });
  const attempt = (lost as { attempt: RatingAttempt }).attempt;
  const sent: string[] = [];
  const send = async ({ key }: RatingAttempt) => void sent.push(key);
  expect(await rateRide({ stars: 5 }, attempt, { newKey, send })).toEqual({ result: 'rated', stars: 5 });
  await rateRide({ stars: 4 }, attempt, { newKey, send });
  expect(sent[0]).toBe(attempt.key);
  expect(sent[1]).not.toBe(attempt.key);
});

it('knows when there is a rating already', async () => {
  expect(await rateRide({ stars: 5 }, null, { newKey, send: failing('INVALID_STATE') })).toEqual({ result: 'closed' });
  expect(await rateRide({ stars: 5 }, null, { newKey, send: failing('VALIDATION_FAILED', 400) })).toMatchObject({ result: 'failed', attempt: null });
});
