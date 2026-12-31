/**
 * DEVELOPMENT ONLY. Answers the driver endpoints on this phone, to look at every state of the driver screens without
 * a verification officer and without tapping. Loaded only behind `if (__DEV__)`, so it is not in production bundles;
 * the interceptor it installs is also ignored there.
 *
 * `…/--/drive?fixture=<name>` with a name from SCENARIOS switches it on; `fixture=off` goes back to the server.
 * Uploads go to `uploadUrl`, by default http://localhost:18099 (any server that accepts a PUT).
 */
import { useEffect, useEffectEvent } from 'react';
import { File, Paths } from 'expo-file-system';
import { useGlobalSearchParams, useRouter } from 'expo-router';
import { Image } from 'react-native';

import { setDevInterceptor } from '@/api/client';
import type {
  ChecklistItem,
  DocumentStatus,
  DocumentType,
  DriverProfile,
  NewDocument,
  NewVehicle,
  OperatorType,
  Vehicle,
} from '@/api/driver-types';
import { queryClient } from '@/api/queries';
import { preparePhoto } from '@/driver/files';
import type { PreparedFile } from '@/driver/upload';
import { useI18n } from '@/i18n/i18n';
import { useSession, type Me } from '@/session/session';
import { tokenStore } from '@/session/token-store';

import { answerContacts } from './contact-answers';
import { answerEarnings } from './earnings-answers';
import { answerMessages } from './messages-answers';
import { answerRewards } from './reward-answers';
import { answerMyData } from './my-data-answers';
import { answerPolicies } from './policies-answers';
import { SAMPLE_PHOTO } from './sample-photos';
import { answerSafety } from './safety-answers';
import { answerSupport } from './support-answers';
import { answerTrips } from './trips-answers';

const DRIVER_DOCS: DocumentType[] = ['PHOTO', 'NATIONAL_ID', 'DRIVING_LICENCE', 'OPERATING_LICENCE'];
const VEHICLE_DOCS: DocumentType[] = ['LIBRE', 'BOLO_INSPECTION', 'THIRD_PARTY_INSURANCE', 'VEHICLE_PHOTO'];
const WITH_EXPIRY: DocumentType[] = ['DRIVING_LICENCE', 'OPERATING_LICENCE', 'BOLO_INSPECTION', 'THIRD_PARTY_INSURANCE', 'OWNER_AUTHORISATION'];
const WITH_NUMBER: DocumentType[] = ['NATIONAL_ID', 'DRIVING_LICENCE'];

const required = (type: DocumentType) => ({
  type,
  ownerType: DRIVER_DOCS.includes(type) ? ('DRIVER' as const) : ('VEHICLE' as const),
  expiryRequired: WITH_EXPIRY.includes(type),
  numberRequired: WITH_NUMBER.includes(type),
});
const ALL = [...DRIVER_DOCS, ...VEHICLE_DOCS, 'OWNER_AUTHORISATION' as const].map(required);

const OPERATORS: OperatorType[] = [
  {
    code: 'LICENSED_RIDE_HAILING_CAR',
    nameEn: 'Licensed ride-hailing car',
    nameAm: 'ፈቃድ ያለው የጥሪ ታክሲ',
    vehicleCategories: ['CAR', 'MINIVAN'],
    requiredDocuments: ALL,
  },
  { code: 'CONTRACT_MINIBUS', nameEn: 'Contract minibus', nameAm: 'የኮንትራት ሚኒባስ', vehicleCategories: ['MINIBUS'], requiredDocuments: ALL },
];

const VEHICLE: Vehicle = {
  id: '11111111-1111-4111-8111-111111111111',
  categoryCode: 'CAR',
  plateCode: '3',
  plateRegion: 'AA',
  plateNumber: 'B45123',
  make: 'Toyota',
  model: 'Vitz',
  colourEn: 'White',
  colourAm: 'ነጭ',
  modelYear: 2016,
  relation: 'OWNER',
  status: 'PENDING',
  registeredByMe: true,
};

function item(type: DocumentType, status?: DocumentStatus, extra: Partial<NonNullable<ChecklistItem['document']>> = {}): ChecklistItem {
  const vehicleOwned = !DRIVER_DOCS.includes(type);
  return {
    type,
    ownerType: vehicleOwned ? 'VEHICLE' : 'DRIVER',
    ...(vehicleOwned ? { vehicleId: VEHICLE.id } : {}),
    required: true,
    ...(status
      ? {
          document: {
            id: `doc-${type}`,
            status,
            uploadedAt: '2026-12-22T08:00:00Z',
            ...(WITH_EXPIRY.includes(type) ? { expiresOn: '2030-01-22' } : {}),
            ...extra,
          },
        }
      : {}),
  };
}

const docs = (status: DocumentStatus, changes: Partial<Record<DocumentType, ChecklistItem>> = {}) =>
  [...DRIVER_DOCS, ...VEHICLE_DOCS].map((type) => changes[type] ?? item(type, status));

const BASE: DriverProfile = {
  status: 'APPLICANT',
  operatorType: 'LICENSED_RIDE_HAILING_CAR',
  firstName: 'Abebe',
  lastName: 'Tesfaye',
  licenceGrade: 'Grade 2',
  canSubmit: false,
  missing: [],
  documents: [],
  vehicles: [VEHICLE],
  capabilities: [],
};
const APPROVED_VEHICLE: Vehicle = { ...VEHICLE, status: 'APPROVED', approvedPassengerSeats: 4 };

const SCENARIOS: Record<string, DriverProfile | null> = {
  new: null,
  started: { ...BASE, firstName: undefined, lastName: undefined, licenceGrade: undefined, vehicles: [], documents: DRIVER_DOCS.map((t) => item(t)) },
  documents: { ...BASE, documents: docs('PENDING', { DRIVING_LICENCE: item('DRIVING_LICENCE'), BOLO_INSPECTION: item('BOLO_INSPECTION') }) },
  ready: { ...BASE, canSubmit: true, documents: docs('PENDING') },
  review: { ...BASE, status: 'UNDER_REVIEW', submittedAt: '2026-12-23T08:00:00Z', documents: docs('APPROVED', { LIBRE: item('LIBRE', 'PENDING'), VEHICLE_PHOTO: item('VEHICLE_PHOTO', 'PENDING') }) },
  changes: {
    ...BASE,
    status: 'CHANGES_REQUESTED',
    reviewNote: 'Please send a sharper insurance photo, and check the plate number.',
    vehicles: [{ ...VEHICLE, status: 'REJECTED', reviewNote: 'Plate number does not match the libre' }],
    documents: docs('APPROVED', { THIRD_PARTY_INSURANCE: item('THIRD_PARTY_INSURANCE', 'REJECTED', { rejectionReason: 'Photo is blurry' }) }),
  },
  approved: { ...BASE, status: 'APPROVED', photoId: SAMPLE_PHOTO.abebe, vehicles: [APPROVED_VEHICLE], documents: docs('APPROVED'), capabilities: ['CAN_PUBLISH_RIDES'] },
  expired: {
    ...BASE,
    status: 'SUSPENDED',
    suspensionReason: 'DOCUMENT_EXPIRED: THIRD_PARTY_INSURANCE',
    vehicles: [APPROVED_VEHICLE],
    documents: docs('APPROVED', { THIRD_PARTY_INSURANCE: item('THIRD_PARTY_INSURANCE', 'EXPIRED', { expiresOn: '2026-12-01' }) }),
  },
  blocked: { ...BASE, status: 'APPROVED', vehicles: [{ ...VEHICLE, status: 'SUSPENDED' }], documents: docs('APPROVED') },
  shared: {
    ...BASE,
    status: 'APPROVED',
    vehicles: [{ ...APPROVED_VEHICLE, relation: 'AUTHORISED_DRIVER', registeredByMe: false }],
    documents: [...DRIVER_DOCS.map((type) => item(type, 'APPROVED')), item('OWNER_AUTHORISATION', 'APPROVED')],
  },
  rejected: { ...BASE, status: 'REJECTED', reviewNote: 'The operating licence belongs to another person.', documents: docs('APPROVED') },
};

let active = false;
let profile: DriverProfile | null = null;
let uploadUrl = 'http://localhost:18099';
let pending: NewDocument | null = null;

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

function recount(next: DriverProfile): DriverProfile {
  const missing = [
    ...(['firstName', 'lastName', 'licenceGrade'] as const).filter((key) => !next[key]),
    ...(next.vehicles.length === 0 ? ['vehicle'] : []),
    ...next.documents.filter((d) => !d.document || ['REJECTED', 'EXPIRED'].includes(d.document.status)).map((d) => d.type),
  ];
  return { ...next, missing, canSubmit: missing.length === 0 };
}

/** Also answers for the driver's trips and money (trips-fixture.ts) and messages (messages-fixture.ts) when a scenario for them is on. */
export async function answer(request: Request): Promise<Response | null> {
  const known = (await answerContacts(request)) ?? (await answerTrips(request)) ?? (await answerEarnings(request)) ?? (await answerMessages(request)) ?? (await answerSafety(request)) ?? (await answerSupport(request)) ?? (await answerRewards(request)) ?? (await answerMyData(request)) ?? (await answerPolicies(request));
  if (known) return known;
  if (!active) return null;
  const path = new URL(request.url).pathname;
  if (request.method === 'GET' && path === '/v1/me' && profile) {
    // The last profile seen, with the role and capabilities the scenario would give.
    const me = await tokenStore.getProfile<Me>();
    const driver = profile.status === 'APPROVED' || profile.status === 'SUSPENDED';
    return me && json({ ...me, roles: driver ? ['PASSENGER', 'DRIVER'] : ['PASSENGER'], capabilities: profile.capabilities });
  }
  if (!path.startsWith('/v1/driver/')) return null;
  const body = <T>() => request.clone().json() as Promise<T>;
  const route = `${request.method} ${path}`;

  if (route === 'GET /v1/driver/operator-types') return json(OPERATORS);
  if (route === 'POST /v1/driver/application') {
    profile = recount({ ...BASE, ...(await body<{ operatorType: string }>()), firstName: undefined, lastName: undefined, licenceGrade: undefined, vehicles: [], documents: DRIVER_DOCS.map((t) => item(t)) });
    return json(profile, 201);
  }
  if (!profile) return json({ status: 404, code: 'NOT_FOUND' }, 404);
  if (route === 'GET /v1/driver/profile') return json(profile);
  if (route === 'PATCH /v1/driver/profile') {
    profile = recount({ ...profile, ...(await body<Partial<DriverProfile>>()) });
    return json(profile);
  }
  if (route === 'POST /v1/driver/application/submit') {
    profile = { ...profile, status: 'SUBMITTED', canSubmit: false };
    return json(profile);
  }
  if (path.startsWith('/v1/driver/vehicles')) {
    const vehicle: Vehicle = { ...VEHICLE, ...(await body<NewVehicle>()), status: 'PENDING', reviewNote: undefined };
    const kept = profile.documents.filter((d) => d.ownerType === 'DRIVER' || d.document);
    const added = VEHICLE_DOCS.filter((type) => !kept.some((d) => d.type === type)).map((type) => item(type));
    profile = recount({ ...profile, vehicles: [vehicle], documents: [...kept, ...added] });
    return json(vehicle);
  }
  if (route === 'POST /v1/driver/documents') {
    pending = await body<NewDocument>();
    const upload = { method: 'PUT', url: `${uploadUrl}/${pending.type}`, headers: { 'Content-Type': pending.contentType }, expiresAt: '2099-01-01T00:00:00Z' };
    return json({ documentId: 'doc-new', upload }, 201);
  }
  if (pending && path.endsWith('/submit')) {
    const sent = pending;
    const next = item(sent.type, 'PENDING', { uploadedAt: new Date().toISOString(), ...(sent.expiresOn ? { expiresOn: sent.expiresOn } : {}) });
    profile = recount({ ...profile, documents: profile.documents.map((d) => (d.type === sent.type ? next : d)) });
    return json(next.document);
  }
  return null;
}

function install(name: string): void {
  if (!__DEV__) return;
  if (name === 'off') active = false;
  else if (name in SCENARIOS) {
    active = true;
    const scenario = SCENARIOS[name];
    profile = scenario && scenario.status === 'APPLICANT' ? recount(scenario) : scenario;
    setDevInterceptor(answer);
  }
  void queryClient.resetQueries({ queryKey: ['driver'] });
}

/** Follows the link parameters: `fixture`, `uploads`, `lang`, `calendar` and `then`. */
export function DriverFixture(): null {
  const { fixture, uploads, lang, calendar, then } = useGlobalSearchParams<Record<'fixture' | 'uploads' | 'lang' | 'calendar' | 'then', string | undefined>>();
  const { setLanguage, setCalendar } = useI18n();
  useEffect(() => {
    // On this phone only, not saved to the account.
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
  }, [lang, calendar, setLanguage, setCalendar]);
  useEffect(() => {
    if (uploads) uploadUrl = uploads;
    if (fixture) install(fixture);
  }, [fixture, uploads]);

  // What the buttons do, without tapping: `then=drive` (Start driving, once approved), `then=ride` (back to passenger) or `then=signout`.
  const router = useRouter();
  const { canDrive, switchMode, signOut } = useSession();
  const act = useEffectEvent((what: string) => {
    if (what === 'signout') void signOut();
    if (what === 'ride') {
      router.dismissTo('/');
      switchMode('passenger');
    }
    if (what === 'drive' && canDrive) {
      router.dismissTo('/');
      switchMode('driver');
    }
  });
  useEffect(() => {
    if (then) act(then);
  }, [then, canDrive]);
  return null;
}

/** The app icon as if it had been photographed. */
export async function samplePicture(): Promise<PreparedFile> {
  const source = Image.resolveAssetSource(require('@/assets/images/icon.png'));
  if (!source) throw new Error('icon missing');
  const file = await File.downloadFileAsync(source.uri, new File(Paths.cache, 'sample.png'), { idempotent: true });
  return preparePhoto({ uri: file.uri, width: source.width ?? 0, height: source.height ?? 0 });
}
