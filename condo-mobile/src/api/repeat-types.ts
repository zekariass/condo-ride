/** Names for the generated schemas of repeating seat bookings (API specification §3.14; `npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

/** With BOOKED only: `freeToCancel`, pausing or ending would cancel it now; `byHand`, the passenger booked it themselves. */
export type RepeatDay = Schemas['RecurringSeatBookingDay'];
/** OTHER_TIME: a ride published before the driver changed the time of the schedule. */
export type MissedReason = NonNullable<RepeatDay['reason']>;
/** `time`: `HH:mm`, Addis Ababa; absent when no coming ride tells it. */
export type RepeatStop = Schemas['RecurringSeatBookingStop'];

export type NewRepeatPreview = Schemas['RecurringSeatBookingPreviewRequest'];
/**
 * `validUntil`: the last day of the schedule. `days`: every day of the schedule, also those not chosen. `payablePerDay`: the
 * highest price of one of the days chosen, for all seats. `departureTime` is that of the route's first stop: it is what the
 * passenger agrees to; what they are shown is `pickup.time`.
 */
export type RepeatPreview = Schemas['RecurringSeatBookingPreview'];
export type NewRepeat = Schemas['NewRecurringSeatBooking'];

/** Times and `agreedPayable` are the agreed ones, also while paused; only BOOKED days come with one that is not active. */
export type Repeat = Schemas['RecurringSeatBooking'];
export type PauseReason = NonNullable<Repeat['pauseReason']>;
export type EndReason = NonNullable<Repeat['endReason']>;
/** What it would be now, while going on needs a new agreement. */
export type RepeatProposal = Schemas['RecurringSeatBookingProposal'];
/** `validUntil: null` removes the end. */
export type RepeatPatch = Schemas['RecurringSeatBookingPatch'];
