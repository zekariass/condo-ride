import { walkChoices } from '../walk-minutes';

it('offers the minutes that are set too', () => {
  expect(walkChoices(10)).toEqual([5, 10, 15, 20, 30]);
  expect(walkChoices(12)).toEqual([5, 10, 12, 15, 20, 30]);
  expect(walkChoices(0)[0]).toBe(0);
});
