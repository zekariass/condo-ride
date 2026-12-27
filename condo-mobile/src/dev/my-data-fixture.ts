/**
 * DEVELOPMENT ONLY. Link parameters for "Your data", signed in, in both modes:
 *
 * - `data=<scenario>` with a name from SCENARIOS (my-data-answers.ts); `data=off` goes back to the server.
 * - `lang=am|en`, `calendar=ethiopian|gregorian`: on this phone only. `n=<anything>` starts again.
 * - `…/--/my-data?data=free`, with `press=copy` to get the copy.
 * - `…/--/my-data/delete?data=<free|credit|open|late>`, with `press=delete`: signs out, and the welcome screen has the date.
 */
import { useEffect, useEffectEvent } from 'react';
import { useGlobalSearchParams } from 'expo-router';

import { setDevInterceptor } from '@/api/client';
import { readDeletionAgain } from '@/api/my-data';
import { useI18n } from '@/i18n/i18n';

import { answer } from './driver-fixture';
import { chooseMyData } from './my-data-answers';
import { answerPassenger } from './repeat-answers';
import { answerRun } from './run-answers';

/** Whatever has been chosen on any of the fixtures' screens stays. */
const answerAll = async (request: Request) => (await answerPassenger(request)) ?? (await answerRun(request)) ?? answer(request);

export function MyDataFixture(): null {
  const params = useGlobalSearchParams<Record<string, string | undefined>>();
  const { setLanguage, setCalendar } = useI18n();
  const apply = useEffectEvent(() => {
    const { data, lang, calendar } = params;
    if (lang === 'am' || lang === 'en') setLanguage(lang);
    if (calendar === 'ethiopian' || calendar === 'gregorian') setCalendar(calendar);
    if (data && chooseMyData(data)) {
      setDevInterceptor(answerAll);
      void readDeletionAgain();
    }
  });
  const link = JSON.stringify(params);
  useEffect(() => {
    apply();
  }, [link]);
  return null;
}
