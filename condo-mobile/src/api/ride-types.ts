/** Names for the generated ride schemas (`npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

export type Route = Schemas['RouteDetail'];
export type RouteLocation = Schemas['RouteLocation'];

export type RideDraft = Schemas['RideDraft'];
export type ServiceLocation = Schemas['RideServiceLocation'];
/** `fullOccupancy` is for every seat, for the whole route. */
export type EarningsEstimate = Schemas['RideEstimate'];

export type NewRide = Schemas['NewRide'];
/** `seatsBooked` is the highest seatsReserved over the segments. */
export type DriverRide = Schemas['DriverRide'];
export type RideStatus = DriverRide['status'];
/** The driver's switch: offline, nobody new can ask to join a trip on its way. */
export type DriverAvailability = Schemas['DriverAvailability'];

/** What the platform has switched on; cash also needs the driver's agreement, trip by trip. */
export type PaymentWays = Schemas['PaymentWays'];

/** ISO weekdays (Monday = 1); `departureTime` is `HH:mm`, Addis Ababa wall clock. */
export type NewSchedule = Schemas['NewRecurringSchedule'];
export type Schedule = Schemas['RecurringSchedule'];
export type ScheduleStatus = Schedule['status'];
export type SchedulePatch = Schemas['RecurringSchedulePatch'];
