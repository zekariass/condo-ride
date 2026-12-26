/**
 * DEVELOPMENT ONLY. Link parameters for the emergency screens and trusted contacts, signed in, in both modes:
 *
 * - `safety=<scenario>` with a name from SCENARIOS (safety-answers.ts); `safety=off` goes back to the server.
 * - `lang=am|en`, `clock=ethiopian|international`: on this phone only. `n=<anything>` starts again.
 * - `…/--/safety/emergency?ride=aboard&safety=some`, with `press=sos` or `press=safe`.
 * - `…/--/safety/contacts?safety=some`, with `open=add|remove`.
 *
 * Then the ride of the call and its links: `…/--/riding/booking/aboard?rides=road`, with `open=share&press=share|stop`.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams } from 'expo-router';

import { setDevInterceptor } from '@/api/client';
import { queryClient } from '@/api/queries';
import { safetyKeys } from '@/api/safety';
import { useI18n } from '@/i18n/i18n';
import { sosKeeper } from '@/safety/keeper';

import { answer } from './driver-fixture';
import { answerPassenger } from './repeat-answers';
import { answerRun } from './run-answers';
import { chooseSafety } from './safety-answers';

/** Whatever has been chosen on any of the fixtures' screens stays. */
const answerAll = async (request: Request) => (await answerPassenger(request)) ?? (await answerRun(request)) ?? answer(request);

export function SafetyFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setClock } = useI18n();
  const apply = useEffectEvent(() => {
    const { safety, lang, clock } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (clock === 'ethiopian' || clock === 'international') setClock(clock);
    if (safety && chooseSafety(safety)) {
      setDevInterceptor(answerAll);
      sosKeeper.clear();
      void queryClient.resetQueries({ queryKey: safetyKeys.all });
    }
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
