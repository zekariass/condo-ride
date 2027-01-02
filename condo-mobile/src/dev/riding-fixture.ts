/**
 * DEVELOPMENT ONLY. Link parameters for the passenger's screens, on any `…/--/riding/…` screen, signed in and in
 * passenger mode:
 *
 * - `rides=<scenario>` with a name from SCENARIOS (riding-answers.ts); `rides=off` goes back to the server.
 * - `lang=am|en`, `clock=ethiopian|international`, `calendar=ethiopian|gregorian`: on this phone only.
 * - `less=on|off`: "Use less data", on this phone.
 * - `tab=home|rides|account` goes to a tab. `keep=clear` forgets recent searches and an unanswered booking.
 * - `open`, `press`, `scroll` are read by the screens (src/trips/dev-params.ts): search `open=from|to|date|time&q=ayat`,
 *   results `open=which`, `open=ON_THE_WAY|DEPARTING_SOON|SCHEDULED|NEW` or `open=CHEAPEST|TOP_RATED|MOST_SEATS|BEST_MATCH`, ride `open=stops|block`, confirm `press=book|twice`, booking
 *   `open=cancel&press=cancel`, My rides `open=past`. `n=<anything>` starts again.
 * - `repeats=<scenario>` for repeating bookings: repeat-answers.ts, where its links are. It chooses `rides=busy` when nothing is
 *   chosen.
 * - `credit=<some|new|entered|cashback|none|down|off>` for ride credit (reward-answers.ts): `…/--/riding/credit` (`press=send`) and
 *   `…/--/riding/code?credit=new&press=use&open=CONDO-22222`; `tab=account` shows the way in.
 * - `policies=<terms|both|bare|down|off>`, with `tab=home` (and `press=ok`): a new version of the terms or the privacy policy (policies-answers.ts).
 * - Route alerts and messages have their own: messages-fixture.ts.
 *
 * Riding (M3c): the rides `joinable` and `joinlate` are on their way; ask from `ride/joinable?pickup=p-cmc&dropoff=p-meskel`
 * with `press=book`, in the scenarios `accept`, `decline`, `silent`, `lost`, `offline`, `asked` and `toolate`. `rides=road`
 * has a booking for every state of a running ride, named in follow-answers.ts, and `request` for an open request:
 * `booking/<name>?rides=road`, with `open=pass|cancel`, and for `arrived` `open=<stars>&press=rate` (`tag=UNSAFE_DRIVING`). `rides=elsewhere`:
 * the first route has no departures.
 *
 * Pickup from the block: the cars `soon`, `car` and `tomorrow-car` offer it; `rides=noblock` refuses it when the fare is read.
 * On the way: `booking/<blockahead|block|blocklost|blockhere>?rides=road`.
 *
 * Paying online: `riding/confirm?rideId=tomorrow-car&pickup=p-ayat&dropoff=p-meskel&seats=1&rides=pay` (`open=cash` chooses cash, `press=book`
 * books, and the payment page is example.com), in the scenarios `pay`, `payonly`, `payfails`, `paynever`, `paylate` and `paydown`; the states
 * by themselves: `booking/<held|accepted|unpaid|toolate|back|sentback>?rides=pay`, with `open=cancel`.
 *
 * Rides: soon, conditional, revenue, car, tomorrow, back, full, closed, own, gone, nofare, nocash, nocashjoin (its driver takes no
 * cash; `rides=paused` refuses the booking itself). Bookings: next, late, terms, fee, block (from the passenger's block),
 * past, cancelled, noshow, mine, rideoff. For example `…/--/riding/ride/conditional?rides=busy&lang=en`.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useRouter } from 'expo-router';

import { bookingKeys } from '@/api/bookings';
import { setDevInterceptor } from '@/api/client';
import { queryClient } from '@/api/queries';
import { rewardKeys } from '@/api/rewards';
import { useI18n } from '@/i18n/i18n';
import { useSession } from '@/session/session';
import { lowData } from '@/storage/low-data';
import { rideSearchStore } from '@/storage/ride-search';

import { answer } from './driver-fixture';
import { answerPassenger, chooseRepeats } from './repeat-answers';
import { choosePolicies } from './policies-answers';
import { chooseRideCredit } from './reward-answers';
import { chooseRiding } from './riding-answers';

export function RidingFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock, setCalendar } = useI18n();
  const router = useRouter();
  const { refreshUser } = useSession();

  const apply = useEffectEvent(() => {
    const { rides, repeats, lang, clock, calendar, tab, keep, open, credit, less, policies } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (less === 'on' || less === 'off') lowData.set(less === 'on');
    if (keep === 'clear') rideSearchStore.clear();
    const chosen = !!rides && chooseRiding(rides);
    const repeated = !!repeats && chooseRepeats(repeats);
    if (chosen || repeated) {
      setDevInterceptor(async (request) => (await answerPassenger(request)) ?? answer(request));
      // Without a network the screens keep what they have.
      const read = repeats === 'down' ? queryClient.invalidateQueries.bind(queryClient) : queryClient.resetQueries.bind(queryClient);
      void read({ queryKey: bookingKeys.all });
      void queryClient.resetQueries({ queryKey: ['driver', 'routes'] });
    }
    if (credit && chooseRideCredit(credit)) {
      setDevInterceptor(async (request) => (await answerPassenger(request)) ?? answer(request));
      void queryClient.resetQueries({ queryKey: rewardKeys.credit });
    }
    if (policies && choosePolicies(policies)) {
      setDevInterceptor(async (request) => (await answerPassenger(request)) ?? answer(request));
      void refreshUser();
    }
    if (tab === 'account') router.dismissTo('/account');
    if (tab === 'home') router.dismissTo(params.press ? { pathname: '/', params: { press: params.press } } : '/');
    if (tab === 'rides') router.dismissTo({ pathname: '/rides', params: open ? { open } : {} });
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
