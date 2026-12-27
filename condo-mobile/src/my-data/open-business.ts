/** What keeps an account from being deleted, and where each can be finished. */
import type { OpenBusiness } from '@/api/my-data';
import type { IconName } from '@/components/ui';
import type { Destination } from '@/messages/target';

interface Way {
  icon: IconName;
  to: Destination;
}

const WAYS: Record<OpenBusiness, Way> = {
  CALL_FOR_HELP: { icon: 'shield', to: { side: 'any', pathname: '/safety/emergency' } },
  BOOKED_RIDES: { icon: 'ticket', to: { side: 'passenger', pathname: '/rides' } },
  PLANNED_RIDES: { icon: 'car', to: { side: 'driver', pathname: '/trips' } },
  COMMISSION_OWED: { icon: 'wallet', to: { side: 'driver', pathname: '/driving/commission' } },
  MONEY_HELD: { icon: 'cash', to: { side: 'any', pathname: '/help/new', params: { topic: 'PAYMENT' } } },
};

const known = (code: string): code is OpenBusiness => Object.hasOwn(WAYS, code);

/** In the order of the server. A reason this version does not know is left out here; the server still refuses. */
export function waysToFinish(open: readonly string[]): (Way & { code: OpenBusiness })[] {
  return open.filter(known).map((code) => ({ code, ...WAYS[code] }));
}
