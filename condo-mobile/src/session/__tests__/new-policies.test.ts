import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { fromText, policiesTitle, policiesToTell, putAway, type NewPolicy } from '../new-policies';

const terms: NewPolicy = { document: 'TERMS', version: '2', from: '2027-03-01' };
const privacy: NewPolicy = { document: 'PRIVACY', version: '2' };

it('tells what is new until it is put away, for each person and version', () => {
  expect(policiesToTell({ id: 'u-1', newPolicies: [terms, privacy] })).toEqual([terms, privacy]);
  putAway('u-1', [terms]);
  expect(policiesToTell({ id: 'u-1', newPolicies: [terms, privacy] })).toEqual([privacy]);
  expect(policiesToTell({ id: 'u-2', newPolicies: [terms] })).toEqual([terms]);
  expect(policiesToTell({ id: 'u-1', newPolicies: [{ ...terms, version: '3' }] })).toHaveLength(1);
});

it('has nothing to tell from a profile that an earlier app has kept', () => {
  expect(policiesToTell({ id: 'u-1' })).toEqual([]);
});

it('names what is new', () => {
  expect(policiesTitle([terms], en)).toBe('New terms of use');
  expect(policiesTitle([privacy], en)).toBe('New privacy policy');
  expect(policiesTitle([terms, privacy], en)).toBe('New terms and privacy policy');
});

it('says from when it applies, in the calendar of the person', () => {
  expect(fromText(terms, en, { language: 'en', clock: 'international', calendar: 'gregorian' })).toMatch(/^From Mon 1 Mar\w* 2027$/);
  expect(fromText(terms, am, { language: 'am', clock: 'ethiopian', calendar: 'ethiopian' })).toMatch(/22 2019/);
  expect(fromText(privacy, en, { language: 'en', clock: 'international', calendar: 'gregorian' })).toBeNull();
});
