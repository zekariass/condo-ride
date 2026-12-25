import { cleanPhoneInput, formatE164, formatNational, normalisePhone } from '../phone';

describe('normalisePhone', () => {
  it.each([
    ['0911 234 567', '+251911234567'],
    ['911234567', '+251911234567'],
    ['+251 91 123 4567', '+251911234567'],
    ['251911234567', '+251911234567'],
    ['00251911234567', '+251911234567'],
    ['0711-234-567', '+251711234567'],
    ['(091) 123 4567', '+251911234567'],
  ])('accepts %s', (input, expected) => {
    expect(normalisePhone(input)).toBe(expected);
  });

  it.each([['0111234567'], ['91123456'], ['0911 234 5678'], ['+254711234567'], [''], ['abc']])(
    'rejects %s',
    (input) => {
      expect(normalisePhone(input)).toBeNull();
    },
  );
});

describe('cleanPhoneInput', () => {
  it('keeps digits and caps the length', () => {
    expect(cleanPhoneInput('91 234-56789')).toBe('912345678');
    expect(cleanPhoneInput('09112345678')).toBe('0911234567');
  });

  it('drops a pasted country code', () => {
    expect(cleanPhoneInput('+251 91 123 4567')).toBe('911234567');
    expect(cleanPhoneInput('00251911234567')).toBe('911234567');
  });
});

describe('formatting', () => {
  it('groups national digits', () => {
    expect(formatNational('911234567')).toBe('91 123 4567');
    expect(formatNational('0911')).toBe('91 1');
    expect(formatE164('+251911234567')).toBe('+251 91 123 4567');
  });
});
