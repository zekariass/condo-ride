/** Names for the generated driver schemas (`npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

export type DriverProfile = Schemas['DriverProfile'];
export type DriverProfilePatch = Schemas['DriverProfilePatch'];
export type DriverStatus = DriverProfile['status'];
export type OperatorType = Schemas['OperatorType'];
export type RequiredDocument = Schemas['RequiredDocument'];

export type ChecklistItem = Schemas['DriverChecklistItem'];
/** Never carries the document number. */
export type DriverDocument = Schemas['DriverDocument'];
export type DocumentType = ChecklistItem['type'];
export type DocumentOwner = ChecklistItem['ownerType'];
export type DocumentStatus = DriverDocument['status'];
export type NewDocument = Schemas['DriverDocumentRequest'];
export type DocumentContentType = NewDocument['contentType'];
export type UploadTicket = Schemas['DocumentUpload'];

/** `registeredByMe` is false for another driver's vehicle: read-only here, and only OWNER_AUTHORISATION can be uploaded. */
export type Vehicle = Schemas['Vehicle'];
export type NewVehicle = Schemas['NewVehicle'];
export type VehiclePatch = Schemas['VehiclePatch'];
export type VehicleStatus = Vehicle['status'];
export type VehicleRelation = Vehicle['relation'];
