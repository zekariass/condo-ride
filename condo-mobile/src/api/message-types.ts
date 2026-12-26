/** Names for the generated message schemas (API specification §2.1, §3.13; `npm run api:types`). */
import type { components } from './schema';

type Schemas = components['schemas'];

export type MessageCategory = Schemas['Message']['category'];
/** What a tap opens. `query`: RIDE has pickup, dropoff and seats; SAVED_ROUTE has day. */
export type MessageTarget = Omit<Schemas['MessageTarget'], 'kind'> & { kind: string };
/**
 * `title` and `body` are in the person's language. The API can be newer than the app: a type, category or target that
 * this version does not know must still be shown, so these are plain strings here.
 */
export type Message = Omit<Schemas['Message'], 'type' | 'category' | 'target'> & {
  type: string;
  category: string;
  target?: MessageTarget | null;
};
/** Newest first. `unread` counts all of them, not only this page. */
export type MessagePage = Omit<Schemas['MessagePage'], 'items'> & { items: Message[] };
export type MessageSettings = Schemas['MessageSettings'];
