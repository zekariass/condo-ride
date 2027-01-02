/** Names for the generated search and booking schemas (`npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

export type Place = Schemas['PlaceMatch'];
export type Money = Schemas['Money'];

/** The window is at most 7 days long and starts at most 30 days ahead. For ARRIVE_BY it applies to the drop-off time. */
export type SearchCriteria = Schemas['RideSearchCriteria'];
export type SearchWindow = Schemas['RideSearchWindow'];
export type WindowSemantics = NonNullable<SearchWindow['semantics']>;
export type SearchPoint = Schemas['RideSearchSpot'];
export type SearchTab = Schemas['RideSearchTab'];
export type SearchSort = Schemas['RideSearchSort'];
/** A cursor goes only with the criteria, tab and sort of the page it came from. */
export type SearchRequest = Schemas['RideSearchRequest'];
/** `rideCount`: of the whole search. `emptyState` is also on a later page that turns out empty. */
export type SearchPage = Schemas['RideSearchPage'];
export type EmptyAction = Schemas['RideSearchEmptyState']['actions'][number];

/**
 * `seatsAvailable` is on the requested section; walking distances are approximate. EN_ROUTE_RIDE: already on its way,
 * with `enRoute` and roughly its `position`; `pickup.at` and `dropoff.at` are estimates then.
 */
export type RideResult = Schemas['RideResult'];
/** Estimates of now, for the passenger's own pickup stop. */
export type EnRoute = Schemas['BookingEnRoute'];
export type SectionEnd = Schemas['RideResultStop'];
export type ConditionalDeparture = Schemas['RideConditionalDeparture'];
/** `seatsFreeFromHere`: from this stop to the next one; absent at the last stop. */
export type PassengerRideStop = Schemas['PassengerRideStop'];
/** `needsDriverApproval`, with `enRoute`: the ride can be joined on its way. */
export type RideDetails = Schemas['RideDetails'];
export type NotBookableReason = NonNullable<RideDetails['notBookableReason']>;
/** Seats, fare and times are from `pickup` to `dropoff`. `onTheWay`: it has left and can still be joined, at `pickup`. */
export type TimelineRide = Schemas['RouteDeparture'];

export type QuoteRequest = Schemas['NewFareQuote'];
/** Where the driver collects somebody instead of at the stop. `label`: the block, never a house number. */
export type BlockPickup = Schemas['BlockPickup'];
/** On a ride whose driver does that and can still take one more. `surcharge`: once per booking. */
export type BlockPickupOffer = Schemas['BlockPickupOffer'];
/** `lines` are per seat; `pickupAt` is at the block for a pickup from there. */
export type FareQuote = Schemas['FareQuote'];

export type NewBooking = Schemas['NewBooking'];
/** `canRate`: completed, within 7 days and not rated yet. `recurringBookingId`: one day of a repeating booking. */
export type Booking = Schemas['Booking'];
export type BookingStatus = Booking['status'];
/** `checkoutUrl`: the provider's page, while it can still be paid there. */
export type OnlinePayment = Schemas['OnlinePayment'];
export type BookingEnd = Schemas['BookingStop'];
/** Only while CONFIRMED. Never logged, never in plain storage (src/riding/saved-bookings.ts). */
export type Boarding = Schemas['BoardingCode'];
export type CancellationPreview = Schemas['CancellationPreview'];

/** At most 4 tags and 500 characters. */
export type NewRating = Schemas['NewRating'];
export type RatingTag = NonNullable<NewRating['tags']>[number];

/** `peopleLooking`: others without a ride at that time; absent while they are few. */
export type PeakWindow = Schemas['PeakWindow'];
export type UsualRideOffer = Schemas['UsualRideOffer'];
