/** Names for the generated route alert and smart search schemas (API specification §3.3, §3.4; `npm run api:types`). */
import type { RideResult, SearchPage } from './booking-types';
import type { components } from './schema';

type Schemas = components['schemas'];

/** `day`: the next day of the alert that is not over (`YYYY-MM-DD`). */
export type NextRides = Schemas['SavedRouteNextRides'];
/** `daysOfWeek`: bit 0 = Monday. Times are `HH:mm` on the clock in Addis Ababa. `nextRides`: only from GET, and only while on. */
export type SavedRoute = Schemas['SavedRoute'];
/** The API reads `null` as absent; the app leaves such fields out. */
type Given<T> = { [K in keyof T]: NonNullable<T[K]> };
export type NewSavedRoute = Given<Schemas['NewSavedRoute']>;
export type SavedRoutePatch = Given<Schemas['SavedRoutePatch']>;

/** `score` only compares the results of one search and is never shown. It and `tradeOffs` are absent in Browse. */
export type SmartResult = RideResult;
export type SearchEmptyAction = Schemas['RideSearchEmptyState']['actions'][number];
export type FoundPage = SearchPage;
