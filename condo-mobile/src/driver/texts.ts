/** Codes from the driver endpoints as words (contract: `missing`, document types, problem codes). */
import { ApiError, NETWORK_ERROR } from '@/api/client';
import type { DocumentType, NewVehicle } from '@/api/driver-types';
import { interpolate } from '@/i18n/i18n';
import type { Messages } from '@/i18n/en';
import { formatCountdown } from '@/session/sign-in-flow';
import { formatDay, isoDateInAddis, type DisplayPrefs } from '@/lib/format';

import type { Step } from './application';
import type { PublishBlock } from './status';

export function documentName(type: string, m: Messages): string {
  return m.documents[type as DocumentType] ?? type;
}

export function missingName(code: string, m: Messages): string {
  switch (code) {
    case 'firstName':
      return m.drive.firstName;
    case 'lastName':
      return m.drive.lastName;
    case 'licenceGrade':
      return m.drive.licenceGrade;
    case 'vehicle':
      return m.drive.vehicleTitle;
    default:
      return documentName(code, m);
  }
}

export function listOf(names: string[], language: DisplayPrefs['language']): string {
  return names.join(language === 'am' ? '፣ ' : ', ');
}

export function plateText(vehicle: Pick<NewVehicle, 'plateCode' | 'plateRegion' | 'plateNumber'>): string {
  return `${vehicle.plateCode} ${vehicle.plateRegion} ${vehicle.plateNumber}`;
}

export function stepTitle(step: Step, m: Messages): string {
  if (step.kind === 'details') return m.drive.detailsTitle;
  if (step.kind === 'vehicle') return m.drive.vehicleTitle;
  return documentName(step.type, m);
}

/** The line under a document: the reason it was refused, else its expiry, else when it was sent. */
export function documentDetail(step: Extract<Step, { kind: 'document' }>, m: Messages, prefs: DisplayPrefs): string {
  if (step.state === 'todo') return m.drive.notUploaded;
  if (step.state === 'rejected') return step.rejectionReason ?? m.drive.stateRejected;
  if (step.expiresOn) {
    return interpolate(step.state === 'expired' ? m.drive.expiredOn : m.drive.expires, { date: formatDay(step.expiresOn, prefs) });
  }
  return step.uploadedAt
    ? interpolate(m.drive.uploadedOn, { date: formatDay(isoDateInAddis(step.uploadedAt), prefs) })
    : m.drive.uploaded;
}

export function publishBlockText(block: PublishBlock, m: Messages, language: DisplayPrefs['language']): string {
  switch (block.reason) {
    case 'notApproved':
      return m.drive.blockNotApproved;
    case 'suspended':
      return m.drive.blockSuspended;
    case 'documents':
      return interpolate(m.drive.blockDocuments, { items: listOf(block.types.map((type) => documentName(type, m)), language) });
    case 'inReview':
      return m.drive.blockInReview;
    case 'vehicle':
      return m.drive.blockVehicle;
    case 'sharedPapers':
      return m.drive.blockSharedPapers;
    case 'unknown':
      return m.drive.blockUnknown;
  }
}

/** Server messages follow Accept-Language, so a `detail` on a state conflict can be shown as it is. */
export function driverErrorMessage(error: unknown, m: Messages): string {
  if (!(error instanceof ApiError)) return m.drive.errorGeneric;
  if (error.code === NETWORK_ERROR) return m.drive.errorOffline;
  if (error.code === 'VALIDATION_FAILED') return m.drive.errorCheckFields;
  if (error.code === 'RATE_LIMITED') {
    return interpolate(m.signIn.rateLimited, { time: formatCountdown(error.problem.retryAfterSeconds ?? 60) });
  }
  if (error.code === 'INVALID_STATE' && error.problem.detail) return error.problem.detail;
  return m.drive.errorGeneric;
}

export function fieldErrors(error: unknown): Record<string, string> {
  if (!(error instanceof ApiError)) return {};
  return Object.fromEntries((error.problem.errors ?? []).map(({ field, message }) => [field, message]));
}
