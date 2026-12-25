/**
 * The driver application as a list of steps, worked out from the server's profile alone. Nothing about progress is
 * stored on the phone, so closing the app and coming back (or changing phones) resumes at the first missing step.
 */
import type { DocumentType, DriverProfile, DriverStatus, RequiredDocument, Vehicle, VehicleRelation } from '@/api/driver-types';

export type StepState =
  /** Not given yet. */
  | 'todo'
  /** Given; waiting for the person to submit or for an officer to decide. */
  | 'submitted'
  | 'approved'
  | 'rejected'
  | 'expired'
  /** Approved, and expires within EXPIRING_DAYS. */
  | 'expiring'
  /** Suspended by staff; the driver cannot change it here. */
  | 'blocked';

export type Step =
  | { kind: 'details'; state: StepState }
  /** `shared`: the vehicle was registered by another driver, who looks after it and its papers. */
  | { kind: 'vehicle'; state: StepState; shared: boolean; vehicle?: Vehicle }
  | {
      kind: 'document';
      state: StepState;
      type: DocumentType;
      vehicleId?: string;
      required: boolean;
      shared: boolean;
      expiresOn?: string;
      uploadedAt?: string;
      rejectionReason?: string;
    };

export const EXPIRING_DAYS = 30;

const CAN_EDIT: readonly DriverStatus[] = ['APPLICANT', 'CHANGES_REQUESTED'];
const CAN_UPLOAD: readonly DriverStatus[] = ['APPLICANT', 'CHANGES_REQUESTED', 'APPROVED', 'SUSPENDED'];

/** Personal details and submitting: before the review, or when changes were asked for. */
export function canEdit(profile: DriverProfile): boolean {
  return CAN_EDIT.includes(profile.status);
}

/** Documents can also be renewed once approved or while suspended, but not while an officer is reviewing. */
export function canUpload(profile: DriverProfile): boolean {
  return CAN_UPLOAD.includes(profile.status);
}

function daysBetween(fromIso: string, toIso: string): number {
  return Math.round((Date.parse(toIso) - Date.parse(fromIso)) / 86_400_000);
}

/** `today` is the date in Addis Ababa, `YYYY-MM-DD`. */
export function applicationSteps(profile: DriverProfile, today: string): Step[] {
  const steps: Step[] = [{ kind: 'details', state: detailsState(profile) }];

  const vehicles = profile.vehicles.filter((vehicle) => vehicle.status !== 'RETIRED');
  if (vehicles.length === 0) steps.push({ kind: 'vehicle', state: 'todo', shared: false });
  const isShared = (vehicle: Vehicle | undefined) => vehicle?.registeredByMe === false;
  for (const vehicle of vehicles) steps.push({ kind: 'vehicle', state: vehicleState(vehicle), shared: isShared(vehicle), vehicle });

  for (const item of profile.documents) {
    if (!item.required && !item.document) continue;
    if (item.vehicleId && !vehicles.some((vehicle) => vehicle.id === item.vehicleId)) continue;
    const document = item.document;
    // A vehicle document listed before its vehicle was known belongs to the only vehicle there is.
    const vehicleId = item.ownerType === 'VEHICLE' ? (item.vehicleId ?? vehicles[0]?.id) : undefined;
    steps.push({
      kind: 'document',
      type: item.type,
      vehicleId,
      required: item.required,
      // The owner's authorisation is personal; the other papers come from whoever registered the vehicle.
      shared: item.type !== 'OWNER_AUTHORISATION' && isShared(vehicles.find((vehicle) => vehicle.id === vehicleId)),
      state: documentState(document, today),
      expiresOn: document?.expiresOn ?? undefined,
      uploadedAt: document?.uploadedAt ?? undefined,
      rejectionReason: document?.rejectionReason ?? undefined,
    });
  }
  return steps;
}

/**
 * How many steps the application will have. The checklist only lists a vehicle's documents once there is a vehicle, so
 * until then they are counted from the operator type; the owner's authorisation only for someone else's vehicle.
 * Null while the operator type's documents are needed but not loaded.
 */
export function countSteps(
  steps: Step[],
  required: readonly RequiredDocument[] | undefined,
  relation: VehicleRelation | null = null,
): number | null {
  if (steps.some((step) => step.kind === 'vehicle' && step.vehicle)) return steps.length;
  if (!required) return null;
  const listed = new Set(steps.map((step) => (step.kind === 'document' ? step.type : null)));
  const coming = required.filter(
    (item) =>
      item.ownerType === 'VEHICLE' &&
      !listed.has(item.type) &&
      (item.type !== 'OWNER_AUTHORISATION' || relation === 'AUTHORISED_DRIVER'),
  );
  return steps.length + coming.length;
}

function detailsState(profile: DriverProfile): StepState {
  if (!profile.firstName || !profile.lastName || !profile.licenceGrade) return 'todo';
  return profile.status === 'APPROVED' || profile.status === 'SUSPENDED' ? 'approved' : 'submitted';
}

function vehicleState(vehicle: Vehicle): StepState {
  switch (vehicle.status) {
    case 'APPROVED':
      return 'approved';
    case 'REJECTED':
      return 'rejected';
    case 'SUSPENDED':
      return 'blocked';
    default:
      return 'submitted';
  }
}

function documentState(document: DriverProfile['documents'][number]['document'], today: string): StepState {
  switch (document?.status) {
    case 'PENDING':
      return 'submitted';
    case 'REJECTED':
      return 'rejected';
    case 'EXPIRED':
      return 'expired';
    case 'APPROVED': {
      if (!document.expiresOn) return 'approved';
      const left = daysBetween(today, document.expiresOn);
      return left < 0 ? 'expired' : left <= EXPIRING_DAYS ? 'expiring' : 'approved';
    }
    default:
      return 'todo';
  }
}

/** Something this driver has to put right. */
export function needsAction(step: Step): boolean {
  return isProblem(step) && (step.kind === 'details' || !step.shared);
}

/** Missing, refused or expired, whoever has to put it right. */
export function isProblem(step: Step): boolean {
  if (step.kind === 'document' && !step.required) return step.state === 'rejected' || step.state === 'expired';
  return step.state === 'todo' || step.state === 'rejected' || step.state === 'expired';
}

/** Whether the step can be opened to change it in the profile's current status. */
export function isOpen(step: Step, profile: DriverProfile): boolean {
  switch (step.kind) {
    case 'details':
      return canEdit(profile);
    case 'vehicle':
      return canEdit(profile) && !step.shared && (!step.vehicle || step.vehicle.status === 'PENDING' || step.vehicle.status === 'REJECTED');
    case 'document':
      // An approved document stays as it is until it runs out; everything else can be replaced.
      return canUpload(profile) && !step.shared && step.state !== 'approved';
  }
}

/** The first step that needs the driver, or null when there is only the review left. */
export function firstMissing(profile: DriverProfile, today: string): Step | null {
  return applicationSteps(profile, today).find((step) => needsAction(step) && isOpen(step, profile)) ?? null;
}

/** What needs the driver comes first; the order is otherwise kept. */
export function byUrgency(steps: Step[]): Step[] {
  return [...steps.filter(needsAction), ...steps.filter((step) => !needsAction(step))];
}

export type StepRoute =
  | { pathname: '/drive/details' }
  | { pathname: '/drive/vehicle'; params?: { id: string } }
  | { pathname: '/drive/document'; params: { type: DocumentType; vehicleId?: string } }
  | { pathname: '/drive/review' };

export function routeOf(step: Step | null): StepRoute {
  switch (step?.kind) {
    case 'details':
      return { pathname: '/drive/details' };
    case 'vehicle':
      return step.vehicle ? { pathname: '/drive/vehicle', params: { id: step.vehicle.id } } : { pathname: '/drive/vehicle' };
    case 'document':
      return {
        pathname: '/drive/document',
        params: step.vehicleId ? { type: step.type, vehicleId: step.vehicleId } : { type: step.type },
      };
    default:
      return { pathname: '/drive/review' };
  }
}
