/** Names for the generated schemas of a running ride (`npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

/** Times of arrival and departure are on its stops. */
export type RunRide = Schemas['DriverRide'];

export type Manifest = Schemas['RideManifest'];
/** `pinCheck`: lower-case hex SHA-256 of `<bookingId>:<pin>`. */
export type ManifestPassenger = Schemas['RideManifestPassenger'];
/** Of these only CONFIRMED, BOARDED, COMPLETED and NO_SHOW are on a manifest. */
export type PassengerStatus = ManifestPassenger['status'];
export type CashStatus = ManifestPassenger['cashCollectionStatus'];

export type LiveStop = Schemas['LiveStop'];
export type LivePosition = Schemas['LivePosition'];
/** An ended ride has no stops and no position. */
export type RideLive = Schemas['RideLive'];

/** The schema has one flat event; which members belong to which type is said here. */
export type RunEventDetail =
  | { type: 'ARRIVED_AT_STOP'; stopSeq: number }
  | { type: 'DEPARTED_STOP'; stopSeq: number }
  | { type: 'BOARDED'; bookingId: string; method: 'PIN' | 'QR' | 'MANUAL'; code?: string }
  | { type: 'NO_SHOW'; bookingId: string }
  | { type: 'CASH_COLLECTED'; bookingId: string; amountMinor: number }
  | { type: 'CASH_NOT_COLLECTED'; bookingId: string }
  | { type: 'DROPPED_OFF'; bookingId: string };
export type RunEvent = Pick<Schemas['RideEvent'], 'eventId' | 'deviceRecordedAt' | 'offline' | 'location'> & RunEventDetail;
export type EventResult = Schemas['RideEventResult'];

/** `passengers` and `noShows` count seats. Earnings are estimates: nothing is posted before M4. */
export type Completion = Schemas['RideCompletion'];

export type LocationPoint = Schemas['LocationPoint'];

export type JoinRequest = Schemas['JoinRequest'];
export type JoinDecision = Schemas['JoinDecision'];
