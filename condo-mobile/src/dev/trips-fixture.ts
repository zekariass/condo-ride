/**
 * DEVELOPMENT ONLY. Link parameters for the driver's trips, on any `…/--/driving/…` screen. First open
 * `…/--/drive?fixture=approved&then=drive` for an approved driver in driving mode, then for example:
 *
 * - `…/--/driving/publish?trips=<scenario>` with a name from SCENARIOS (trips-answers.ts); `trips=off` ends it.
 * - `lang=am|en`, `clock=ethiopian|international`, `calendar=ethiopian|gregorian`: on this phone only.
 * - `draft=<field:value,…>` prefills the form: route, days (12345), back (17:30), time, seats, skip, date; `draft=clear`
 *   forgets it, and what was used last time.
 * - `open=<sheet>` and `press=publish|twice` and `scroll=end` are read by the screens (src/trips/dev-params.ts). `n=<anything>` starts again.
 * - `tab=today|trips` goes to a tab. Trip ids of the busy scenario: next, past, cancelled; schedules: first, paused.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams, useRouter } from 'expo-router';
import Storage from 'expo-sqlite/kv-store';

import { setDevInterceptor } from '@/api/client';
import { queryClient } from '@/api/queries';
import { useI18n } from '@/i18n/i18n';
import { isoDateInAddis } from '@/lib/format';
import { useSession } from '@/session/session';
import { tripDraftStore } from '@/storage/trip-draft';
import { DEFAULT_TIME, nextDate, type TripDraft } from '@/trips/draft';

import { answer } from './driver-fixture';
import { chooseScenario } from './trips-answers';

function draftFrom(text: string): TripDraft {
  const values = Object.fromEntries(text.split(',').map((pair) => pair.split(/:(.*)/s)));
  const time = values.time ?? DEFAULT_TIME;
  return {
    routeId: values.route ?? null,
    vehicleId: null,
    date: values.date === 'today' ? isoDateInAddis(new Date()) : (values.date ?? nextDate(time, new Date())),
    time,
    days: [...(values.days ?? '')].map(Number),
    seats: values.seats ? Number(values.seats) : null,
    skipped: values.skip ? values.skip.split('+') : [],
    joinOnTheWay: true,
    returnTime: values.back ?? null,
  };
}

export function TripsFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock, setCalendar } = useI18n();
  const { session } = useSession();
  const router = useRouter();

  const apply = useEffectEvent(() => {
    const { trips, lang, clock, calendar, draft, tab } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (draft && session.status === 'signedIn') {
      tripDraftStore.clear();
      Storage.removeItemSync('trips.last.v1');
      if (draft !== 'clear') tripDraftStore.save(session.user.id, { draft: draftFrom(draft), attempt: null });
    }
    if (trips && chooseScenario(trips)) {
      setDevInterceptor(answer);
      void queryClient.resetQueries({ queryKey: ['driver'] });
    }
    if (tab) router.dismissTo(tab === 'trips' ? '/trips' : '/today');
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
