/** What the application's status means to the driver (D01) and why publishing is not available. */
import type { DocumentType, DriverProfile } from '@/api/driver-types';

import { applicationSteps, isProblem } from './application';

export type StatusView =
  | 'applying'
  | 'inReview'
  | 'changesRequested'
  | 'approved'
  /** Approved, but the server does not allow publishing yet or any more. */
  | 'approvedBlocked'
  | 'suspendedExpired'
  | 'suspended'
  | 'rejected'
  | 'deactivated';

const EXPIRED_PREFIX = 'DOCUMENT_EXPIRED:';

/** The document types of an expiry suspension; null when staff suspended the driver with their own words. */
export function expiredDocuments(suspensionReason: string | null | undefined): DocumentType[] | null {
  if (!suspensionReason?.startsWith(EXPIRED_PREFIX)) return null;
  return suspensionReason
    .slice(EXPIRED_PREFIX.length)
    .split(',')
    .map((type) => type.trim())
    .filter(Boolean) as DocumentType[];
}

export function canPublish(capabilities: readonly string[]): boolean {
  return capabilities.includes('CAN_PUBLISH_RIDES');
}

export function statusView(profile: DriverProfile): StatusView {
  switch (profile.status) {
    case 'APPLICANT':
      return 'applying';
    case 'SUBMITTED':
    case 'UNDER_REVIEW':
      return 'inReview';
    case 'CHANGES_REQUESTED':
      return 'changesRequested';
    case 'APPROVED':
      return canPublish(profile.capabilities) ? 'approved' : 'approvedBlocked';
    case 'SUSPENDED':
      return expiredDocuments(profile.suspensionReason) ? 'suspendedExpired' : 'suspended';
    case 'REJECTED':
      return 'rejected';
    case 'DEACTIVATED':
      return 'deactivated';
  }
}

export type PublishBlock =
  | { reason: 'notApproved' }
  | { reason: 'suspended' }
  | { reason: 'documents'; types: DocumentType[] }
  | { reason: 'inReview' }
  | { reason: 'vehicle' }
  /** The papers of a vehicle another driver registered have lapsed; the checklist does not show them. */
  | { reason: 'sharedPapers' }
  | { reason: 'unknown' };

/** Why CAN_PUBLISH_RIDES is missing, most useful reason first; null when the driver can publish. */
export function publishBlock(profile: DriverProfile, today: string): PublishBlock | null {
  if (canPublish(profile.capabilities)) return null;
  const expired = expiredDocuments(profile.suspensionReason);
  if (profile.status === 'SUSPENDED' && !expired) return { reason: 'suspended' };
  if (profile.status !== 'APPROVED' && profile.status !== 'SUSPENDED') return { reason: 'notApproved' };

  const steps = applicationSteps(profile, today);
  const types = steps.flatMap((step) => (step.kind === 'document' && isProblem(step) ? [step.type] : []));
  if (types.length > 0) return { reason: 'documents', types };
  if (steps.some((step) => step.kind === 'document' && step.required && step.state === 'submitted')) return { reason: 'inReview' };
  if (!profile.vehicles.some((vehicle) => vehicle.status === 'APPROVED')) return { reason: 'vehicle' };
  if (!expired && profile.vehicles.every((vehicle) => vehicle.status !== 'APPROVED' || !vehicle.registeredByMe)) {
    return { reason: 'sharedPapers' };
  }
  return expired ? { reason: 'documents', types: expired } : { reason: 'unknown' };
}
