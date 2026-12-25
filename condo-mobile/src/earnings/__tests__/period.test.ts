import { changePercent, earlier, isCurrent, later, oldestDate, rangeOf } from '../period';

const FRIDAY = '2026-12-25';

it('counts weeks from Monday and Gregorian months, also across a year', () => {
  expect(rangeOf('DAY', FRIDAY)).toEqual({ from: FRIDAY, to: FRIDAY });
  expect(rangeOf('WEEK', FRIDAY)).toEqual({ from: '2026-12-21', to: '2026-12-27' });
  expect(rangeOf('WEEK', '2026-12-21').from).toBe('2026-12-21');
  expect(rangeOf('WEEK', '2026-12-27').from).toBe('2026-12-21');
  expect(rangeOf('WEEK', '2027-01-01')).toEqual({ from: '2026-12-28', to: '2027-01-03' });
  expect(rangeOf('MONTH', FRIDAY)).toEqual({ from: '2026-12-01', to: '2026-12-31' });
  expect(rangeOf('MONTH', '2028-02-10').to).toBe('2028-02-29');
});

it('goes back by whole periods, and forward until the one of today', () => {
  expect(earlier('DAY', FRIDAY, FRIDAY)).toBe('2026-12-24');
  expect(earlier('WEEK', FRIDAY, FRIDAY)).toBe('2026-12-20');
  expect(earlier('MONTH', FRIDAY, FRIDAY)).toBe('2026-11-30');
  expect(later('WEEK', '2026-12-20', FRIDAY)).toBe('2026-12-21');
  expect(later('MONTH', '2026-11-30', FRIDAY)).toBe('2026-12-01');
  for (const period of ['DAY', 'WEEK', 'MONTH'] as const) expect(later(period, FRIDAY, FRIDAY)).toBeNull();
  expect(isCurrent('WEEK', '2026-12-21', FRIDAY)).toBe(true);
  expect(isCurrent('WEEK', '2026-12-20', FRIDAY)).toBe(false);
});

it('never asks for more than 13 months ago', () => {
  expect(oldestDate(FRIDAY)).toBe('2025-11-25');
  expect(oldestDate('2027-03-31')).toBe('2026-02-28');
  expect(oldestDate('2027-01-15')).toBe('2025-12-15');
  expect(earlier('DAY', '2025-11-26', FRIDAY)).toBe('2025-11-25');
  expect(earlier('DAY', '2025-11-25', FRIDAY)).toBeNull();
  // Every step back is a date the server answers for.
  for (const period of ['WEEK', 'MONTH'] as const) {
    let date: string | null = FRIDAY;
    for (let steps = 0; date; steps++) {
      expect(date >= oldestDate(FRIDAY)).toBe(true);
      expect(steps).toBeLessThan(60);
      date = earlier(period, date, FRIDAY);
    }
  }
});

it('compares only with a period that brought something', () => {
  expect(changePercent(112, 100)).toBe(12);
  expect(changePercent(50, 100)).toBe(-50);
  expect(changePercent(100, 100)).toBe(0);
  expect(changePercent(0, 100)).toBe(-100);
  expect(changePercent(500, 0)).toBeNull();
});
