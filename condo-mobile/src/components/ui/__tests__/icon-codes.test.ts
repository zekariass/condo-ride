import { ICON_CODES } from '../icon-codes';

test('the codes are those of the font that expo-symbols brings', () => {
  const theirs = jest.requireActual<Record<string, number>>('../../../../node_modules/expo-symbols/build/android/symbols.json');
  for (const [name, code] of Object.entries(ICON_CODES)) expect([name, Number(theirs[name])]).toEqual([name, code]);
});
