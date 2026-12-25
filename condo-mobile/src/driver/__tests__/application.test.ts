import type { ChecklistItem, DocumentStatus, DocumentType, DriverProfile, RequiredDocument, Vehicle } from '@/api/driver-types';

import { applicationSteps, byUrgency, canUpload, countSteps, firstMissing, isOpen, needsAction, routeOf } from '../application';

const TODAY = '2026-12-25';

const vehicle: Vehicle = {
  id: 'v-1',
  categoryCode: 'CAR',
  plateCode: '3',
  plateRegion: 'AA',
  plateNumber: 'B1',
  make: 'Toyota',
  model: 'Vitz',
  colourEn: 'White',
  modelYear: 2016,
  relation: 'OWNER',
  status: 'PENDING',
  registeredByMe: true,
};

function doc(type: DocumentType, status?: DocumentStatus, extra: object = {}, vehicleId?: string): ChecklistItem {
  return {
    type,
    ownerType: vehicleId ? 'VEHICLE' : 'DRIVER',
    vehicleId,
    required: true,
    document: status ? { id: type, status, ...extra } : undefined,
  };
}

function profile(changes: Partial<DriverProfile> = {}): DriverProfile {
  return {
    status: 'APPLICANT',
    operatorType: 'LICENSED_RIDE_HAILING_CAR',
    firstName: 'Abebe',
    lastName: 'Tesfaye',
    licenceGrade: '2',
    canSubmit: false,
    missing: [],
    documents: [doc('NATIONAL_ID', 'PENDING'), doc('LIBRE', 'PENDING', {}, 'v-1')],
    vehicles: [vehicle],
    capabilities: [],
    ...changes,
  };
}

const next = (p: DriverProfile) => routeOf(firstMissing(p, TODAY));

describe('resuming an application', () => {
  it('starts with the details, then the vehicle, then the documents in the order of the checklist', () => {
    expect(next(profile({ licenceGrade: undefined, vehicles: [] }))).toEqual({ pathname: '/drive/details' });
    expect(next(profile({ vehicles: [], documents: [doc('NATIONAL_ID')] }))).toEqual({ pathname: '/drive/vehicle' });
    expect(next(profile({ documents: [doc('PHOTO', 'PENDING'), doc('NATIONAL_ID'), doc('DRIVING_LICENCE')] }))).toEqual({
      pathname: '/drive/document',
      params: { type: 'NATIONAL_ID' },
    });
  });

  it('asks again for a document whose upload never finished', () => {
    expect(next(profile({ documents: [doc('LIBRE', 'AWAITING_UPLOAD', {}, 'v-1')] }))).toEqual({
      pathname: '/drive/document',
      params: { type: 'LIBRE', vehicleId: 'v-1' },
    });
  });

  it('goes to the review when nothing is missing', () => {
    expect(next(profile())).toEqual({ pathname: '/drive/review' });
  });

  it('gives a vehicle document without a vehicle id the only vehicle', () => {
    const item = { ...doc('LIBRE'), ownerType: 'VEHICLE' as const };
    expect(next(profile({ documents: [item] }))).toEqual({ pathname: '/drive/document', params: { type: 'LIBRE', vehicleId: 'v-1' } });
  });

  it('does not stop at an optional document, and leaves out one that was never given', () => {
    const optional = { ...doc('OPERATING_LICENCE'), required: false };
    expect(next(profile({ documents: [optional] }))).toEqual({ pathname: '/drive/review' });
    expect(applicationSteps(profile({ documents: [optional] }), TODAY).map((s) => s.kind)).toEqual(['details', 'vehicle']);
  });

  it('ignores retired vehicles and their documents', () => {
    const p = profile({ vehicles: [{ ...vehicle, status: 'RETIRED' }] });
    expect(applicationSteps(p, TODAY).map((s) => s.kind)).toEqual(['details', 'vehicle', 'document']);
    expect(next(p)).toEqual({ pathname: '/drive/vehicle' });
  });
});

describe('after changes were requested', () => {
  const p = profile({
    status: 'CHANGES_REQUESTED',
    vehicles: [{ ...vehicle, status: 'REJECTED' }],
    documents: [doc('NATIONAL_ID', 'APPROVED'), doc('DRIVING_LICENCE', 'REJECTED')],
  });

  it('asks only for what was refused, and lists it first', () => {
    const steps = byUrgency(applicationSteps(p, TODAY));
    expect(steps.filter(needsAction).map((s) => (s.kind === 'document' ? s.type : s.kind))).toEqual(['vehicle', 'DRIVING_LICENCE']);
    expect(steps.slice(0, 2).every(needsAction)).toBe(true);
    expect(next(p)).toEqual({ pathname: '/drive/vehicle', params: { id: 'v-1' } });
  });

  it('keeps an approved document closed', () => {
    const approved = applicationSteps(p, TODAY).find((s) => s.state === 'approved')!;
    expect(isOpen(approved, p)).toBe(false);
  });
});

describe('uploads by status', () => {
  it.each([
    ['APPLICANT', true],
    ['SUBMITTED', false],
    ['UNDER_REVIEW', false],
    ['CHANGES_REQUESTED', true],
    ['APPROVED', true],
    ['REJECTED', false],
    ['SUSPENDED', true],
    ['DEACTIVATED', false],
  ] as const)('%s: %s', (status, allowed) => {
    const p = profile({ status, documents: [doc('NATIONAL_ID', 'REJECTED')] });
    expect(canUpload(p)).toBe(allowed);
    expect(firstMissing(p, TODAY) !== null).toBe(allowed);
  });
});

describe('expiry', () => {
  const state = (expiresOn: string) =>
    applicationSteps(profile({ status: 'APPROVED', documents: [doc('DRIVING_LICENCE', 'APPROVED', { expiresOn })] }), TODAY).at(-1)!.state;

  it('is still good on its last day, then expired', () => {
    expect(state('2026-12-24')).toBe('expired');
    expect(state('2026-12-25')).toBe('expiring');
    expect(state('2027-01-24')).toBe('expiring');
    expect(state('2027-01-25')).toBe('approved');
  });
});

describe('a vehicle registered by another driver', () => {
  const shared = { ...vehicle, registeredByMe: false };
  const p = profile({
    vehicles: [shared],
    documents: [doc('OWNER_AUTHORISATION', undefined, {}, 'v-1')],
  });

  it('is read-only and asks only for the driver’s own authorisation', () => {
    const steps = applicationSteps(p, TODAY);
    expect(steps.filter((s) => s.kind !== 'details').map((s) => isOpen(s, p))).toEqual([false, true]);
    expect(next(p)).toEqual({ pathname: '/drive/document', params: { type: 'OWNER_AUTHORISATION', vehicleId: 'v-1' } });
  });
});

describe('the number of steps', () => {
  const asks = (type: DocumentType, ownerType: 'DRIVER' | 'VEHICLE'): RequiredDocument => ({
    type,
    ownerType,
    expiryRequired: false,
    numberRequired: false,
  });
  const required = [
    asks('NATIONAL_ID', 'DRIVER'),
    asks('LIBRE', 'VEHICLE'),
    asks('BOLO_INSPECTION', 'VEHICLE'),
    asks('OWNER_AUTHORISATION', 'VEHICLE'),
  ];
  const before = applicationSteps(profile({ vehicles: [], documents: [doc('NATIONAL_ID')] }), TODAY);
  const after = (relation: Vehicle['relation'], ...types: DocumentType[]) =>
    applicationSteps(
      profile({ vehicles: [{ ...vehicle, relation }], documents: [doc('NATIONAL_ID'), ...types.map((t) => doc(t, undefined, {}, 'v-1'))] }),
      TODAY,
    );

  it('is the same before and after an own vehicle is added', () => {
    expect(countSteps(before, required)).toBe(5);
    expect(countSteps(after('OWNER', 'LIBRE', 'BOLO_INSPECTION'), required)).toBe(5);
  });

  it('includes the owner’s authorisation once the vehicle is someone else’s', () => {
    expect(countSteps(before, required, 'OWNER')).toBe(5);
    expect(countSteps(before, required, 'AUTHORISED_DRIVER')).toBe(6);
    expect(countSteps(after('AUTHORISED_DRIVER', 'LIBRE', 'BOLO_INSPECTION', 'OWNER_AUTHORISATION'), required)).toBe(6);
  });

  it('does not count a vehicle document twice when the checklist already lists it', () => {
    const steps = applicationSteps(profile({ vehicles: [], documents: [{ ...doc('LIBRE'), ownerType: 'VEHICLE' }] }), TODAY);
    expect(countSteps(steps, required)).toBe(4);
  });

  it('is unknown until the operator type is loaded, but only while there is no vehicle', () => {
    expect(countSteps(before, undefined)).toBeNull();
    expect(countSteps(after('OWNER', 'LIBRE'), undefined)).toBe(4);
  });
});
