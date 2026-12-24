import {
  addisParts,
  ethiopianToGregorian,
  ethiopianToJdn,
  gregorianToEthiopian,
  gregorianToJdn,
  isEthiopianLeapYear,
  jdnToEthiopian,
  toEthiopianClock,
} from '../ethiopian';

describe('Ethiopian clock', () => {
  it.each([
    [6, 0, 12, 'morning'],
    [7, 30, 1, 'morning'],
    [11, 59, 5, 'morning'],
    [12, 0, 6, 'afternoon'],
    [17, 45, 11, 'afternoon'],
    [18, 0, 12, 'evening'],
    [21, 15, 3, 'evening'],
    [0, 0, 6, 'night'],
    [5, 59, 11, 'night'],
  ])('%i:%i is %i o’clock in the %s', (hour24, minute, hour, period) => {
    expect(toEthiopianClock(hour24, minute)).toEqual({ hour, minute, period });
  });

  it('rejects impossible times', () => {
    expect(() => toEthiopianClock(24, 0)).toThrow(RangeError);
    expect(() => toEthiopianClock(7, 60)).toThrow(RangeError);
  });

  it('converts UTC instants to Addis Ababa wall time (UTC+3, no DST)', () => {
    // 04:30Z is 07:30 in Addis: "1:30 in the morning" on the Ethiopian clock.
    const parts = addisParts(new Date('2026-12-08T04:30:00Z'));
    expect(parts).toMatchObject({ hour: 7, minute: 30, date: { year: 2026, month: 12, day: 8 } });
    // 22:00Z on 31 Dec is already 1 Jan in Addis.
    expect(addisParts(new Date('2026-12-31T22:00:00Z')).date).toEqual({ year: 2027, month: 1, day: 1 });
    // Same offset in July: no daylight saving.
    expect(addisParts(new Date('2026-07-01T04:30:00Z')).hour).toBe(7);
  });
});

type Ymd = [year: number, month: number, day: number];

describe('Ethiopian calendar', () => {
  it.each<[Ymd, Ymd, string]>([
    // Gregorian           Ethiopian          what
    [[2023, 9, 11], [2015, 13, 6], 'Pagume 6 of the leap year 2015'],
    [[2023, 9, 12], [2016, 1, 1], 'Enkutatash 2016 on 12 September (2024 is a leap year)'],
    [[2024, 9, 11], [2017, 1, 1], 'Enkutatash 2017 on 11 September'],
    [[2025, 1, 7], [2017, 4, 29], 'Genna (Ethiopian Christmas), Tahsas 29'],
    [[2025, 1, 19], [2017, 5, 11], 'Timket (Epiphany), Tir 11'],
    [[2025, 3, 2], [2017, 6, 23], 'Adwa Victory Day, Yekatit 23'],
    [[2025, 9, 10], [2017, 13, 5], 'Pagume 5, last day of 2017'],
    [[2025, 9, 11], [2018, 1, 1], 'Enkutatash 2018'],
    [[2026, 12, 24], [2019, 4, 15], 'today in this plan'],
    [[2000, 1, 1], [1992, 4, 22], 'Gregorian millennium'],
    [[2007, 9, 12], [2000, 1, 1], 'Ethiopian millennium on 12 September 2007'],
  ])('%j is %j (%s)', (g, e) => {
    const gregorian = { year: g[0], month: g[1], day: g[2] };
    const ethiopian = { year: e[0], month: e[1], day: e[2] };
    expect(gregorianToEthiopian(gregorian)).toEqual(ethiopian);
    expect(ethiopianToGregorian(ethiopian)).toEqual(gregorian);
  });

  it('round-trips every day for 60 years', () => {
    const start = gregorianToJdn({ year: 1990, month: 1, day: 1 });
    let previous = jdnToEthiopian(start - 1);
    for (let jdn = start; jdn < start + 60 * 366; jdn++) {
      const date = jdnToEthiopian(jdn);
      expect(ethiopianToJdn(date)).toBe(jdn);
      // Days are consecutive: either the next day of the month or day 1 of the next month/year.
      const sameMonth = date.year === previous.year && date.month === previous.month && date.day === previous.day + 1;
      const nextMonth = date.day === 1 && (date.month === previous.month + 1 || (date.month === 1 && date.year === previous.year + 1));
      if (!sameMonth && !nextMonth) throw new Error(`gap at JDN ${jdn}`);
      previous = date;
    }
  });

  it('has a six-day Pagume only in leap years', () => {
    expect(isEthiopianLeapYear(2015)).toBe(true);
    expect(isEthiopianLeapYear(2016)).toBe(false);
    expect(() => ethiopianToJdn({ year: 2016, month: 13, day: 6 })).toThrow(RangeError);
    expect(() => ethiopianToJdn({ year: 2015, month: 13, day: 6 })).not.toThrow();
    expect(() => ethiopianToJdn({ year: 2016, month: 2, day: 31 })).toThrow(RangeError);
  });

  it('rejects impossible Gregorian dates', () => {
    expect(() => gregorianToJdn({ year: 2025, month: 2, day: 29 })).toThrow(RangeError);
  });
});
