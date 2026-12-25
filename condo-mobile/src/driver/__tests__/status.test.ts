import type { ChecklistItem, DocumentStatus, DriverProfile, DriverStatus, Vehicle } from '@/api/driver-types';
import { am } from '@/i18n/am';
import { en } from '@/i18n/en';

import { expiredDocuments, publishBlock, statusView } from '../status';
import { missingName, publishBlockText } from '../texts';

const TODAY = '2026-12-25';
const vehicle = { id: 'v-1', status: 'APPROVED', registeredByMe: true } as Vehicle;
const insurance = (status: DocumentStatus): ChecklistItem => ({
  type: 'THIRD_PARTY_INSURANCE',
  ownerType: 'VEHICLE',
  vehicleId: 'v-1',
  required: true,
  document: { id: 'd-1', status },
});

function profile(status: DriverStatus, changes: Partial<DriverProfile> = {}): DriverProfile {
  return { status, operatorType: 'X', canSubmit: false, missing: [], documents: [], vehicles: [vehicle], capabilities: [], ...changes };
}

it.each([
  ['APPLICANT', {}, 'applying'],
  ['SUBMITTED', {}, 'inReview'],
  ['UNDER_REVIEW', {}, 'inReview'],
  ['CHANGES_REQUESTED', {}, 'changesRequested'],
  ['APPROVED', { capabilities: ['CAN_PUBLISH_RIDES'] }, 'approved'],
  ['APPROVED', {}, 'approvedBlocked'],
  ['SUSPENDED', { suspensionReason: 'DOCUMENT_EXPIRED: DRIVING_LICENCE' }, 'suspendedExpired'],
  ['SUSPENDED', { suspensionReason: 'Complaint under investigation' }, 'suspended'],
  ['REJECTED', {}, 'rejected'],
  ['DEACTIVATED', {}, 'deactivated'],
] as const)('%s %j is shown as %s', (status, changes, view) => {
  expect(statusView(profile(status, changes as Partial<DriverProfile>))).toBe(view);
});

it('reads the document types of an expiry suspension', () => {
  expect(expiredDocuments('DOCUMENT_EXPIRED: DRIVING_LICENCE, BOLO_INSPECTION')).toEqual(['DRIVING_LICENCE', 'BOLO_INSPECTION']);
  expect(expiredDocuments('Late DOCUMENT_EXPIRED:')).toBeNull();
  expect(expiredDocuments(undefined)).toBeNull();
});

describe('why publishing is not possible', () => {
  it.each([
    ['allowed', profile('APPROVED', { capabilities: ['CAN_PUBLISH_RIDES'] }), null],
    ['not approved', profile('UNDER_REVIEW'), { reason: 'notApproved' }],
    ['suspended by staff', profile('SUSPENDED', { suspensionReason: 'Complaint' }), { reason: 'suspended' }],
    ['document expired', profile('SUSPENDED', { suspensionReason: 'DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE', documents: [insurance('EXPIRED')] }), { reason: 'documents', types: ['THIRD_PARTY_INSURANCE'] }],
    ['renewal being checked', profile('SUSPENDED', { suspensionReason: 'DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE', documents: [insurance('PENDING')] }), { reason: 'inReview' }],
    ['no approved vehicle', profile('APPROVED', { vehicles: [{ ...vehicle, status: 'SUSPENDED' }] }), { reason: 'vehicle' }],
    ['papers of a shared vehicle lapsed', profile('APPROVED', { vehicles: [{ ...vehicle, registeredByMe: false }] }), { reason: 'sharedPapers' }],
    ['no visible reason', profile('APPROVED'), { reason: 'unknown' }],
  ] as const)('%s', (_name, p, block) => {
    expect(publishBlock(p, TODAY)).toEqual(block);
  });

  it('names the documents in both languages', () => {
    const block = { reason: 'documents', types: ['LIBRE'] } as const;
    expect(publishBlockText({ ...block, types: [...block.types] }, en, 'en')).toContain('Libre');
    expect(publishBlockText({ ...block, types: [...block.types] }, am, 'am')).toContain('ሊብሬ');
  });
});

it('translates every code of `missing`', () => {
  for (const code of ['firstName', 'lastName', 'licenceGrade', 'vehicle', ...Object.keys(en.documents)]) {
    expect(missingName(code, en)).not.toBe(code);
    expect(missingName(code, am)).not.toBe(code);
  }
});
