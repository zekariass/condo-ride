/**
 * DEVELOPMENT ONLY. Link parameters for the passenger's screens, on any `…/--/riding/…` screen, signed in and in
 * passenger mode:
 *
 * - `rides=<scenario>` with a name from SCENARIOS (riding-answers.ts); `rides=off` goes back to the server.
 * - `lang=am|en`, `clock=ethiopian|international`, `calendar=ethiopian|gregorian`: on this phone only.
 * - `tab=home|rides` goes to a tab. `keep=clear` forgets recent searches and an unanswered booking.
 * - `open`, `press`, `scroll` are read by the screens (src/trips/dev-params.ts): search `open=from|to|date|time&q=ayat`,
 *   results `open=DEPARTING_SOON|SCHEDULED|NEW`, ride `open=stops`, confirm `press=book|twice`, booking
 *   `open=cancel&press=cancel`, My rides `open=past`. `n=<anything>` starts again.
 *
 * Rides: soon, conditional, revenue, car, tomorrow, back, full, closed, own, gone, nofare. Bookings: next, late, terms, fee,
 * past, cancelled, noshow, mine, rideoff. For example `…/--/riding/ride/conditional?rides=busy&lang=en`.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useRouter } from 'expo-router';

import { bookingKeys } from '@/api/bookings';
import { setDevInterceptor } from '@/api/client';
import { queryClient } from '@/api/queries';
import { useI18n } from '@/i18n/i18n';
import { rideSearchStore } from '@/storage/ride-search';

import { answer } from './driver-fixture';
import { answerRiding, chooseRiding } from './riding-answers';

export function RidingFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock, setCalendar } = useI18n();
  const router = useRouter();

  const apply = useEffectEvent(() => {
    const { rides, lang, clock, calendar, tab, keep, open } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (keep === 'clear') rideSearchStore.clear();
    if (rides && chooseRiding(rides)) {
      setDevInterceptor(async (request) => (await answerRiding(request)) ?? answer(request));
      void queryClient.resetQueries({ queryKey: bookingKeys.all });
      void queryClient.resetQueries({ queryKey: ['driver', 'routes'] });
    }
    if (tab === 'home') router.dismissTo('/');
    if (tab === 'rides') router.dismissTo({ pathname: '/rides', params: open ? { open } : {} });
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
