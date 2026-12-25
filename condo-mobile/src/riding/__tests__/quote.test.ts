import { needsConsent, secondsLeft } from '../quote';

const etb = (amountMinor: number) => ({ amountMinor, currency: 'ETB' });
const at = Date.parse('2026-12-25T06:00:00Z');

describe('the countdown', () => {
  const quote = { expiresAt: '2026-12-25T06:05:00Z', offsetMs: 0 };

  it('counts whole seconds down to zero and stops there', () => {
    expect(secondsLeft(quote, at)).toBe(300);
    expect(secondsLeft(quote, at + 500)).toBe(299);
    expect(secondsLeft(quote, at + 299_000)).toBe(1);
    expect(secondsLeft(quote, at + 299_001)).toBe(0);
    expect(secondsLeft(quote, at + 3_600_000)).toBe(0);
  });

  it('follows the server clock on a phone that is ten minutes slow or fast', () => {
    const minutes = 10 * 60_000;
    expect(secondsLeft({ ...quote, offsetMs: minutes }, at - minutes)).toBe(300);
    expect(secondsLeft({ ...quote, offsetMs: -minutes }, at + minutes)).toBe(300);
  });
});

describe('consent', () => {
  it('is not asked for the same amount, nor before any amount was shown', () => {
    expect(needsConsent(etb(4500), { payable: etb(4500) })).toBe(false);
    expect(needsConsent(null, { payable: etb(4500) })).toBe(false);
  });

  it('is asked for a higher and for a lower amount, and for another currency', () => {
    expect(needsConsent(etb(4500), { payable: etb(5000) })).toBe(true);
    expect(needsConsent(etb(4500), { payable: etb(4000) })).toBe(true);
    expect(needsConsent(etb(4500), { payable: { amountMinor: 4500, currency: 'USD' } })).toBe(true);
  });
});
