import { destinationOf, isTab, nextStep, pushedDestination } from '../target';

it.each([
  [{ kind: 'BOOKING', id: 'b' }, undefined, { side: 'passenger', pathname: '/riding/booking/[id]', params: { id: 'b' } }],
  [
    { kind: 'RIDE', id: 'r', query: { pickup: 'p', dropoff: 'd', seats: '2' } },
    undefined,
    { side: 'passenger', pathname: '/riding/ride/[id]', params: { id: 'r', pickup: 'p', dropoff: 'd', seats: '2' } },
  ],
  [{ kind: 'RIDE', id: 'r', query: null }, undefined, { side: 'passenger', pathname: '/riding/ride/[id]', params: { id: 'r' } }],
  [{ kind: 'SAVED_ROUTE', id: 's', query: { day: '2026-12-28' } }, undefined, { side: 'passenger', pathname: '/riding/alert-rides', params: { id: 's', day: '2026-12-28' } }],
  [{ kind: 'DRIVER_RIDE', id: 'r' }, 'SEAT_BOOKED', { side: 'driver', pathname: '/driving/trip/[id]', params: { id: 'r' } }],
  // Where the request can be answered.
  [{ kind: 'DRIVER_RIDE', id: 'r' }, 'JOIN_REQUESTED', { side: 'driver', pathname: '/driving/run/[id]', params: { id: 'r' } }],
  [{ kind: 'DRIVER_APPLICATION', id: 'a' }, undefined, { side: 'any', pathname: '/drive' }],
  [{ kind: 'RECURRING_BOOKING', id: 'n' }, 'REPEAT_STARTED', { side: 'passenger', pathname: '/riding/repeat/[id]', params: { id: 'n' } }],
  [{ kind: 'BOOKING', id: 'b' }, 'RIDES_TOMORROW', { side: 'passenger', pathname: '/riding/booking/[id]', params: { id: 'b' } }],
  // Several at once: the list.
  [null, 'RIDES_TOMORROW', { side: 'passenger', pathname: '/rides' }],
  [null, 'TRIPS_TOMORROW', { side: 'driver', pathname: '/trips' }],
  [{ kind: 'DRIVER_REWARDS', id: 'u' }, 'REWARD_MONEY', { side: 'driver', pathname: '/driving/rewards' }],
  [{ kind: 'RIDE_CREDIT', id: 'u' }, 'CREDIT_FOR_RIDE', { side: 'passenger', pathname: '/riding/credit' }],
  [{ kind: 'SUPPORT_CASE', id: 'c' }, 'SUPPORT_ANSWERED', { side: 'any', pathname: '/help/[id]', params: { id: 'c' } }],
  [{ kind: 'CHAT', id: 'b' }, 'CHAT_FROM_DRIVER', { side: 'any', pathname: '/chat/[id]', params: { id: 'b' } }],
  [{ kind: 'DRIVER_WALLET', id: 'w' }, undefined, { side: 'driver', pathname: '/driving/commission' }],
])('%j opens its screen', (target, type, to) => {
  expect(destinationOf(target, type)).toEqual(to);
});

it('leads nowhere without a target or with one of a later version', () => {
  expect(destinationOf(null)).toBeNull();
  expect(destinationOf(null, 'REPEAT_ENDED')).toBeNull();
  expect(destinationOf({ kind: 'SOMETHING_NEW', id: 'c' })).toBeNull();
});

describe('on the way there', () => {
  const booking = destinationOf({ kind: 'BOOKING', id: 'b' })!;
  const trip = destinationOf({ kind: 'DRIVER_RIDE', id: 'r' })!;
  const application = destinationOf({ kind: 'DRIVER_APPLICATION', id: 'a' })!;
  it('goes straight to what is on this side', () => {
    expect(nextStep(booking, 'passenger', false)).toEqual({ do: 'go', to: booking });
    expect(nextStep(trip, 'driver', true)).toEqual({ do: 'go', to: trip });
    expect(nextStep(application, 'driver', true)).toEqual({ do: 'go', to: application });
  });
  it('changes sides first', () => {
    expect(nextStep(booking, 'driver', true)).toEqual({ do: 'switch', mode: 'passenger' });
    expect(nextStep(trip, 'passenger', true)).toEqual({ do: 'switch', mode: 'driver' });
  });
  it('shows the message itself to somebody who cannot drive', () => {
    expect(nextStep(trip, 'passenger', false)).toMatchObject({ do: 'go', to: { pathname: '/messages' } });
  });
});

describe('the data of a push', () => {
  it('leads where its message does', () => {
    expect(pushedDestination({ type: 'JOIN_REQUESTED', messageId: 'm', target: { kind: 'DRIVER_RIDE', id: 'r' } })).toMatchObject({ messageId: 'm', to: { pathname: '/driving/run/[id]' } });
  });
  it('opens the list for several rides at once', () => {
    const pushed = pushedDestination({ type: 'RIDES_TOMORROW', messageId: 'm' });
    expect(pushed).toMatchObject({ messageId: 'm', to: { pathname: '/rides' } });
    expect(isTab(pushed!.to)).toBe(true);
  });
  it.each([[{ type: 'NEWS_ITEM' }], [{ type: 'NEW', target: { kind: 'LATER', id: 'x' } }], [{ type: 'X', target: { kind: 'RIDE', id: 5 } }], [{ type: 'X', target: { kind: 'RIDE', id: 'r', query: { seats: 2 } } }]])(
    '%j opens the messages',
    (data) => expect(pushedDestination(data)).toEqual({ to: { side: 'any', pathname: '/messages' } }),
  );
  it.each([[undefined], [null], ['text'], [{}]])('%j is not ours', (data) => expect(pushedDestination(data)).toBeNull());
});
